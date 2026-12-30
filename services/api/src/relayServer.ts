import crypto from 'crypto';
import http from 'http';
import cors from 'cors';
import express, { NextFunction, Request, Response } from 'express';
import rateLimit from 'express-rate-limit';
import helmet from 'helmet';
import { RawData, WebSocket, WebSocketServer } from 'ws';
import { z } from 'zod';

/**
 * CIRCLE Zero-Cost In-Memory Ephemeral Message Relay
 *
 * IMPORTANT FREE-TIER LIMITATION:
 * - This server holds zero permanent database state and writes nothing to disk.
 * - Undelivered encrypted envelopes live exclusively in volatile memory with a
 *   maximum 7-day TTL and are deleted immediately after recipient persistence ACK.
 * - On a Render Free Web Service, server restarts or idle spin-downs clear
 *   in-memory state, so pending undelivered messages and active relay sessions
 *   may be lost. Encrypted conversation history remains exclusively on mobile devices.
 */

const PORT = Number(process.env.PORT ?? 10000);
const HARD_MAX_TTL_SECONDS = 7 * 24 * 60 * 60; // 7 days hard cap
const CONFIGURED_TTL = Number(process.env.RELAY_MAX_TTL_SECONDS ?? HARD_MAX_TTL_SECONDS);
const MAX_TTL_SECONDS = Number.isFinite(CONFIGURED_TTL)
  ? Math.min(Math.max(CONFIGURED_TTL, 60), HARD_MAX_TTL_SECONDS)
  : HARD_MAX_TTL_SECONDS;
const MAX_QUEUE_SIZE = 10_000;
const MAX_SEEN_IDS = 50_000;
const MAX_AUDIT_EVENTS = 500;
const ALLOWED_ORIGINS = (process.env.ALLOWED_ORIGINS ?? '')
  .split(',')
  .map((o) => o.trim())
  .filter(Boolean);
const OWNER_BOOTSTRAP_TOKEN = (process.env.OWNER_BOOTSTRAP_TOKEN ?? '').trim();
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 days
const CLEANUP_INTERVAL_MS = 5 * 60 * 1000; // 5 minutes

type Role = 'OWNER' | 'MEMBER';

interface UserRecord {
  userId: string;
  username: string;
  role: Role;
  createdAtMs: number;
}

interface DeviceRecord {
  deviceId: string;
  userId: string;
  deviceLabel: string;
  platform: string;
  publicKeyB64: string;
  agreementPublicKeyB64: string;
  fingerprint: string;
  revoked: boolean;
  lastActiveMs: number;
}

interface SessionRecord {
  sessionId: string;
  userId: string;
  deviceId: string;
  tokenHashHex: string;
  expiresAtMs: number;
  revoked: boolean;
}

interface InviteRecord {
  inviteId: string;
  tokenHashHex: string;
  createdByUserId: string;
  expiresAtMs: number;
  usedByUserId: string | null;
  revoked: boolean;
  createdAtMs: number;
}

interface ConversationRecord {
  conversationId: string;
  title: string;
  isGroup: boolean;
  memberUserIds: Set<string>;
  mlsEpoch: number;
  createdAtMs: number;
}

interface RelayEnvelope {
  messageId: string;
  conversationId: string;
  senderUserId: string;
  senderDeviceId: string;
  recipientUserIds: Set<string>;
  ackedByUserIds: Set<string>;
  ciphertextB64: string;
  ivB64: string;
  aad: string;
  signatureB64: string;
  messageType: 'TEXT' | 'PHOTO_FILE' | 'VOICE_NOTE' | 'VIDEO';
  mediaId: string | null;
  deliveryAttempts: number;
  lastAttemptMs: number | null;
  createdAtMs: number;
  expiresAtMs: number;
}

interface AuditEvent {
  eventType: string;
  actorHashPrefix: string;
  targetId: string;
  payloadBytes: number;
  outcome: string;
  timestampMs: number;
}

// Volatile in-memory stores (never persisted to disk or PostgreSQL)
const users = new Map<string, UserRecord>();
const usernames = new Map<string, string>(); // lowercase username -> userId
const devices = new Map<string, DeviceRecord>();
const sessionsByHash = new Map<string, SessionRecord>();
const invitationsByHash = new Map<string, InviteRecord>();
const conversations = new Map<string, ConversationRecord>();
const relayQueue = new Map<string, RelayEnvelope>();
const seenMessageIds = new Map<string, number>(); // messageId -> expiresAtMs
const auditEvents: AuditEvent[] = [];
const socketsByUser = new Map<string, Set<WebSocket>>();
let ownerClaimed = false;

function sha256Hex(input: string): string {
  return crypto.createHash('sha256').update(input).digest('hex');
}

function safeEqualString(a: string, b: string): boolean {
  const bufA = Buffer.from(a);
  const bufB = Buffer.from(b);
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function sanitizeToken(raw: string): string {
  return raw.replace(/[^a-zA-Z0-9_.:-]/g, '').slice(0, 48);
}

function logAudit(
  eventType: string,
  actorId: string,
  targetId: string,
  payloadBytes: number,
  outcome: string,
  nowMs: number = Date.now(),
): void {
  auditEvents.push({
    eventType: sanitizeToken(eventType),
    actorHashPrefix: sha256Hex(actorId).slice(0, 10),
    targetId: sanitizeToken(targetId),
    payloadBytes: Math.max(0, Math.floor(payloadBytes)),
    outcome: sanitizeToken(outcome),
    timestampMs: nowMs,
  });
  if (auditEvents.length > MAX_AUDIT_EVENTS) {
    auditEvents.shift();
  }
}

function purgeExpiredState(nowMs: number = Date.now()): number {
  let purged = 0;
  for (const [id, env] of relayQueue.entries()) {
    if (env.expiresAtMs <= nowMs) {
      relayQueue.delete(id);
      purged += 1;
      logAudit('RELAY_EXPIRED_PURGE', 'system_cron', id, 0, 'PURGED', nowMs);
    }
  }
  for (const [msgId, exp] of seenMessageIds.entries()) {
    if (exp <= nowMs) {
      seenMessageIds.delete(msgId);
    }
  }
  if (seenMessageIds.size > MAX_SEEN_IDS) {
    const excess = seenMessageIds.size - MAX_SEEN_IDS;
    let removed = 0;
    for (const key of seenMessageIds.keys()) {
      seenMessageIds.delete(key);
      removed += 1;
      if (removed >= excess) break;
    }
  }
  for (const [hash, session] of sessionsByHash.entries()) {
    if (session.revoked || session.expiresAtMs <= nowMs) {
      sessionsByHash.delete(hash);
    }
  }
  return purged;
}

function notifyUserWakeup(userId: string): void {
  const userSockets = socketsByUser.get(userId);
  if (!userSockets) return;
  const payload = JSON.stringify({
    type: 'new_private_message',
    message: 'You have a new private message.',
  });
  for (const ws of userSockets) {
    if (ws.readyState === WebSocket.OPEN) {
      ws.send(payload);
    }
  }
}

function notifyAllMembersUpdated(): void {
  const payload = JSON.stringify({ type: 'members_updated' });
  for (const userSockets of socketsByUser.values()) {
    for (const ws of userSockets) {
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(payload);
      }
    }
  }
}

function notifyUsersConversationsUpdated(userIds: Iterable<string>): void {
  const payload = JSON.stringify({ type: 'conversations_updated' });
  for (const userId of userIds) {
    const userSockets = socketsByUser.get(userId);
    if (!userSockets) continue;
    for (const ws of userSockets) {
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(payload);
      }
    }
  }
}

function resolveSessionToken(rawToken: string): SessionRecord | null {
  const now = Date.now();
  const tokenHash = sha256Hex(rawToken);
  const session = sessionsByHash.get(tokenHash);
  if (!session || session.revoked || session.expiresAtMs <= now) return null;
  const device = devices.get(session.deviceId);
  if (!device || device.revoked) return null;
  const user = users.get(session.userId);
  if (!user) return null;
  device.lastActiveMs = now;
  return session;
}

function createSession(userId: string, deviceId: string, nowMs: number = Date.now()): string {
  const rawToken = crypto.randomBytes(32).toString('base64url');
  const tokenHashHex = sha256Hex(rawToken);
  const sessionId = `ses_${crypto.randomBytes(8).toString('hex')}`;
  sessionsByHash.set(tokenHashHex, {
    sessionId,
    userId,
    deviceId,
    tokenHashHex,
    expiresAtMs: nowMs + SESSION_TTL_MS,
    revoked: false,
  });
  return rawToken;
}

const app = express();
app.disable('x-powered-by');
app.use(helmet());
app.use(
  cors({
    origin: (origin: string | undefined, cb: (err: Error | null, allow?: boolean) => void) => {
      if (!origin || ALLOWED_ORIGINS.includes(origin)) return cb(null, true);
      return cb(new Error('Origin not allowed'));
    },
    credentials: false,
  }),
);
app.use(express.json({ limit: '512kb' }));
app.use(
  rateLimit({
    windowMs: 60_000,
    limit: 120,
    standardHeaders: true,
    legacyHeaders: false,
  }),
);

interface AuthedRequest extends Request {
  userId?: string;
  deviceId?: string;
  role?: Role;
}

function requireAuth(req: AuthedRequest, res: Response, next: NextFunction): void {
  const header = req.headers.authorization;
  if (!header?.startsWith('Bearer ')) {
    res.status(401).json({ error: 'Authentication required' });
    return;
  }
  const session = resolveSessionToken(header.slice('Bearer '.length).trim());
  if (!session) {
    res.status(401).json({ error: 'Invalid, expired, or revoked session' });
    return;
  }
  const user = users.get(session.userId);
  if (!user) {
    res.status(401).json({ error: 'Account not found' });
    return;
  }
  req.userId = user.userId;
  req.deviceId = session.deviceId;
  req.role = user.role;
  next();
}

const UsernameSchema = z
  .string()
  .trim()
  .toLowerCase()
  .regex(/^[a-z0-9_.]{3,24}$/);

const BootstrapOwnerSchema = z.object({
  username: UsernameSchema,
  deviceLabel: z.string().trim().min(1).max(40).default('Android Device'),
  platform: z.string().trim().min(1).max(32).default('android'),
  publicKeyB64: z.string().min(16).max(2048),
  agreementPublicKeyB64: z.string().max(2048).optional().default(''),
  bootstrapToken: z.string().max(256).optional(),
});

const RedeemInviteSchema = z.object({
  username: UsernameSchema,
  inviteToken: z.string().trim().min(10).max(64),
  deviceLabel: z.string().trim().min(1).max(40).default('Mobile Device'),
  platform: z.string().trim().min(1).max(32).default('android'),
  publicKeyB64: z.string().min(16).max(2048),
  agreementPublicKeyB64: z.string().max(2048).optional().default(''),
});

const CreateInviteSchema = z.object({
  ttlHours: z.number().int().min(1).max(168).default(24),
});

const RevokeInviteSchema = z.object({
  tokenHashHex: z.string().trim().regex(/^[a-fA-F0-9]{64}$/),
});

const CreateConversationSchema = z.object({
  conversationId: z.string().trim().min(4).max(96).optional(),
  title: z.string().trim().max(80).optional().default(''),
  isGroup: z.boolean(),
  memberUserIds: z.array(z.string().min(4).max(64)).min(1).max(64),
});

const EnqueueSchema = z.object({
  messageId: z.string().min(8).max(64),
  conversationId: z.string().min(4).max(64),
  recipientUserIds: z.array(z.string().min(4).max(64)).min(1).max(64),
  ciphertextB64: z.string().min(16).max(200_000),
  ivB64: z.string().min(12).max(64),
  aad: z.string().min(4).max(256),
  signatureB64: z.string().min(16).max(512),
  messageType: z.enum(['TEXT', 'PHOTO_FILE', 'VOICE_NOTE', 'VIDEO']),
  mediaId: z.string().max(64).optional(),
  ttlSeconds: z.number().int().min(60).max(HARD_MAX_TTL_SECONDS).default(MAX_TTL_SECONDS),
});

const AckSchema = z.object({
  messageId: z.string().min(8).max(64),
  localPersistenceConfirmed: z.literal(true),
});

app.get('/', (_req: Request, res: Response) => {
  res.json({
    service: 'circle-ephemeral-relay',
    status: 'online',
    mode: 'in_memory_ephemeral',
    health: '/health',
    websocket: '/ws',
  });
});

app.get('/health', (_req: Request, res: Response) => {
  purgeExpiredState();
  res.json({
    status: 'ok',
    storageMode: 'in_memory_ephemeral',
    databaseRequired: false,
    maxTtlSeconds: MAX_TTL_SECONDS,
    queuedEnvelopes: relayQueue.size,
    permanentMessageHistory: false,
    volatilityNotice: 'Pending undelivered messages may be lost if the Render free instance restarts.',
  });
});

// One-time owner bootstrap (locks immediately once claimed)
app.post('/v1/auth/bootstrap-owner', (req: Request, res: Response) => {
  if (ownerClaimed) {
    res.status(409).json({ error: 'Circle owner is already initialized' });
    return;
  }
  const parsed = BootstrapOwnerSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid owner setup payload' });
    return;
  }
  if (OWNER_BOOTSTRAP_TOKEN.length > 0) {
    const provided = parsed.data.bootstrapToken ?? '';
    if (!safeEqualString(provided, OWNER_BOOTSTRAP_TOKEN)) {
      logAudit('OWNER_BOOTSTRAP', 'anonymous', 'root', 0, 'FORBIDDEN_TOKEN');
      res.status(403).json({ error: 'Invalid bootstrap token' });
      return;
    }
  }

  const now = Date.now();
  const userId = `usr_owner_${crypto.randomBytes(6).toString('hex')}`;
  const deviceId = `dev_${crypto.randomBytes(6).toString('hex')}`;
  const fingerprint = sha256Hex(parsed.data.publicKeyB64).toUpperCase().slice(0, 24);

  users.set(userId, { userId, username: parsed.data.username, role: 'OWNER', createdAtMs: now });
  usernames.set(parsed.data.username, userId);
  devices.set(deviceId, {
    deviceId,
    userId,
    deviceLabel: parsed.data.deviceLabel,
    platform: parsed.data.platform,
    publicKeyB64: parsed.data.publicKeyB64,
    agreementPublicKeyB64: parsed.data.agreementPublicKeyB64,
    fingerprint,
    revoked: false,
    lastActiveMs: now,
  });
  ownerClaimed = true;

  const sessionToken = createSession(userId, deviceId, now);
  notifyAllMembersUpdated();
  logAudit('OWNER_BOOTSTRAP', userId, deviceId, 0, 'OK', now);
  res.status(201).json({ userId, deviceId, role: 'OWNER', username: parsed.data.username, fingerprint, sessionToken });
});

// Owner-only single-use expiring invitation token generation
app.post('/v1/invitations', requireAuth, (req: AuthedRequest, res: Response) => {
  if (req.role !== 'OWNER') {
    logAudit('INVITE_CREATE', req.userId!, 'denied', 0, 'FORBIDDEN_NOT_OWNER');
    res.status(403).json({ error: 'Only the circle owner can generate invitations' });
    return;
  }
  const parsed = CreateInviteSchema.safeParse(req.body ?? {});
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid TTL' });
    return;
  }
  const now = Date.now();
  const rawToken = `CRC-${crypto.randomBytes(8).toString('hex').toUpperCase().match(/.{4}/g)!.join('-')}`;
  const inviteId = `inv_${crypto.randomBytes(6).toString('hex')}`;
  invitationsByHash.set(sha256Hex(rawToken), {
    inviteId,
    tokenHashHex: sha256Hex(rawToken),
    createdByUserId: req.userId!,
    expiresAtMs: now + parsed.data.ttlHours * 60 * 60 * 1000,
    usedByUserId: null,
    revoked: false,
    createdAtMs: now,
  });
  logAudit('INVITE_CREATED', req.userId!, inviteId, 0, `TTL_${parsed.data.ttlHours}H`, now);
  res.status(201).json({ inviteId, token: rawToken, ttlHours: parsed.data.ttlHours });
});

// Redeem single-use invite token
app.post('/v1/auth/redeem-invite', (req: Request, res: Response) => {
  const parsed = RedeemInviteSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid registration payload' });
    return;
  }
  const now = Date.now();
  const normalizedToken = parsed.data.inviteToken.toUpperCase();
  const invite = invitationsByHash.get(sha256Hex(normalizedToken));
  if (!invite) {
    res.status(404).json({ error: 'Invitation token not found' });
    return;
  }
  if (invite.revoked) {
    res.status(403).json({ error: 'Invitation token was revoked' });
    return;
  }
  if (invite.usedByUserId !== null) {
    res.status(409).json({ error: 'Invitation token has already been used' });
    return;
  }
  if (invite.expiresAtMs <= now) {
    res.status(410).json({ error: 'Invitation token has expired' });
    return;
  }
  if (usernames.has(parsed.data.username)) {
    res.status(409).json({ error: 'Username is already taken' });
    return;
  }

  const userId = `usr_mem_${crypto.randomBytes(6).toString('hex')}`;
  const deviceId = `dev_${crypto.randomBytes(6).toString('hex')}`;
  const fingerprint = sha256Hex(parsed.data.publicKeyB64).toUpperCase().slice(0, 24);

  users.set(userId, { userId, username: parsed.data.username, role: 'MEMBER', createdAtMs: now });
  usernames.set(parsed.data.username, userId);
  devices.set(deviceId, {
    deviceId,
    userId,
    deviceLabel: parsed.data.deviceLabel,
    platform: parsed.data.platform,
    publicKeyB64: parsed.data.publicKeyB64,
    agreementPublicKeyB64: parsed.data.agreementPublicKeyB64,
    fingerprint,
    revoked: false,
    lastActiveMs: now,
  });
  invite.usedByUserId = userId;

  const sessionToken = createSession(userId, deviceId, now);
  notifyAllMembersUpdated();
  logAudit('INVITE_REDEEMED', userId, invite.inviteId, 0, 'SINGLE_USE_LOCKED', now);
  res.status(201).json({ userId, deviceId, role: 'MEMBER', username: parsed.data.username, fingerprint, sessionToken });
});

// Owner-only invite revocation by SHA-256 token hash (token never resent after creation)
app.post('/v1/invitations/revoke', requireAuth, (req: AuthedRequest, res: Response) => {
  if (req.role !== 'OWNER') {
    res.status(403).json({ error: 'Only the circle owner can revoke invitations' });
    return;
  }
  const parsed = RevokeInviteSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid invitation hash' });
    return;
  }
  const hash = parsed.data.tokenHashHex.toLowerCase();
  const invite = invitationsByHash.get(hash);
  if (!invite) {
    res.status(200).json({ revoked: false });
    return;
  }
  invite.revoked = true;
  logAudit('INVITE_REVOKED', req.userId!, invite.inviteId, 0, 'REVOKED');
  res.json({ revoked: true, inviteId: invite.inviteId });
});

// Authenticated member directory (public identity & ECDH agreement metadata only — never private keys)
app.get('/v1/members', requireAuth, (_req: AuthedRequest, res: Response) => {
  const list = [];
  for (const user of users.values()) {
    let activeDevice: DeviceRecord | null = null;
    for (const dev of devices.values()) {
      if (dev.userId === user.userId && !dev.revoked) {
        activeDevice = dev;
        break;
      }
    }
    list.push({
      userId: user.userId,
      username: user.username,
      role: user.role,
      fingerprint: activeDevice?.fingerprint ?? '',
      publicKeyB64: activeDevice?.publicKeyB64 ?? '',
      agreementPublicKeyB64: activeDevice?.agreementPublicKeyB64 ?? '',
      joinedAtMs: user.createdAtMs,
    });
  }
  res.json({ members: list });
});

// Authenticated device listing (self devices, or all devices for OWNER)
app.get('/v1/devices', requireAuth, (req: AuthedRequest, res: Response) => {
  const list = [];
  for (const dev of devices.values()) {
    if (req.role === 'OWNER' || dev.userId === req.userId) {
      list.push({
        deviceId: dev.deviceId,
        userId: dev.userId,
        deviceLabel: dev.deviceLabel,
        platform: dev.platform,
        fingerprint: dev.fingerprint,
        revoked: dev.revoked,
        lastActiveMs: dev.lastActiveMs,
      });
    }
  }
  res.json({ devices: list });
});

// Authenticated conversation listing (groups & DMs containing req.userId)
app.get('/v1/conversations', requireAuth, (req: AuthedRequest, res: Response) => {
  const list = [];
  for (const conv of conversations.values()) {
    if (conv.memberUserIds.has(req.userId!)) {
      list.push({
        conversationId: conv.conversationId,
        title: conv.title,
        isGroup: conv.isGroup,
        memberUserIds: Array.from(conv.memberUserIds),
        mlsEpoch: conv.mlsEpoch,
        createdAtMs: conv.createdAtMs,
      });
    }
  }
  res.json({ conversations: list });
});

// Create private conversation / group membership entry (idempotent for existing members)
app.post('/v1/conversations', requireAuth, (req: AuthedRequest, res: Response) => {
  const parsed = CreateConversationSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid conversation payload' });
    return;
  }
  const allMembers = new Set([req.userId!, ...parsed.data.memberUserIds]);
  for (const id of allMembers) {
    if (!users.has(id)) {
      res.status(404).json({ error: 'One or more members do not exist' });
      return;
    }
  }
  const conversationId =
    parsed.data.conversationId ?? `conv_${parsed.data.isGroup ? 'grp' : 'dm'}_${crypto.randomBytes(6).toString('hex')}`;
  const existing = conversations.get(conversationId);
  if (existing) {
    if (!existing.memberUserIds.has(req.userId!)) {
      res.status(403).json({ error: 'Not a member of this conversation' });
      return;
    }
    res.status(200).json({
      conversationId: existing.conversationId,
      title: existing.title,
      isGroup: existing.isGroup,
      memberUserIds: Array.from(existing.memberUserIds),
      memberCount: existing.memberUserIds.size,
      existing: true,
    });
    return;
  }
  const now = Date.now();
  conversations.set(conversationId, {
    conversationId,
    title: parsed.data.title,
    isGroup: parsed.data.isGroup,
    memberUserIds: allMembers,
    mlsEpoch: 1,
    createdAtMs: now,
  });
  notifyUsersConversationsUpdated(allMembers);
  logAudit('CONVERSATION_CREATED', req.userId!, conversationId, 0, `MEMBERS_${allMembers.size}`, now);
  res.status(201).json({
    conversationId,
    title: parsed.data.title,
    isGroup: parsed.data.isGroup,
    memberUserIds: Array.from(allMembers),
    memberCount: allMembers.size,
    existing: false,
  });
});

// Revoke a device belonging to the authenticated user (or any member if OWNER)
app.post('/v1/devices/:deviceId/revoke', requireAuth, (req: AuthedRequest, res: Response) => {
  const deviceId = String(req.params.deviceId);
  const device = devices.get(deviceId);
  if (!device) {
    res.status(404).json({ error: 'Device not found' });
    return;
  }
  if (device.userId !== req.userId && req.role !== 'OWNER') {
    res.status(403).json({ error: 'Not authorized to revoke this device' });
    return;
  }
  device.revoked = true;
  for (const session of sessionsByHash.values()) {
    if (session.deviceId === deviceId) session.revoked = true;
  }
  logAudit('DEVICE_REVOKED', req.userId!, deviceId, 0, 'OK');
  res.json({ deviceId, revoked: true });
});

// Enqueue ciphertext temporarily in memory (idempotent by messageId, strict 7-day max TTL)
app.post('/v1/relay/enqueue', requireAuth, (req: AuthedRequest, res: Response) => {
  const now = Date.now();
  purgeExpiredState(now);

  const parsed = EnqueueSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid encrypted envelope payload' });
    return;
  }
  const data = parsed.data;
  const conv = conversations.get(data.conversationId);
  if (!conv) {
    res.status(404).json({ error: 'Conversation not found' });
    return;
  }
  if (!conv.memberUserIds.has(req.userId!)) {
    logAudit('RELAY_ENQUEUE', req.userId!, data.messageId, 0, 'FORBIDDEN_NOT_MEMBER', now);
    res.status(403).json({ error: 'Not a member of this conversation' });
    return;
  }
  if (data.recipientUserIds.some((id) => !conv.memberUserIds.has(id))) {
    res.status(403).json({ error: 'Recipient is not an authorized member of this conversation' });
    return;
  }

  // Idempotent duplicate handling
  if (seenMessageIds.has(data.messageId)) {
    logAudit('RELAY_ENQUEUE_DUP', req.userId!, data.messageId, 0, 'IDEMPOTENT_IGNORED', now);
    res.status(200).json({ messageId: data.messageId, status: 'DUPLICATE_IGNORED' });
    return;
  }

  if (relayQueue.size >= MAX_QUEUE_SIZE) {
    res.status(503).json({ error: 'Ephemeral relay queue is temporarily full' });
    return;
  }

  const boundedTtlSeconds = Math.min(data.ttlSeconds, MAX_TTL_SECONDS);
  const expiresAtMs = now + boundedTtlSeconds * 1000;
  const recipients = new Set(data.recipientUserIds);

  relayQueue.set(data.messageId, {
    messageId: data.messageId,
    conversationId: data.conversationId,
    senderUserId: req.userId!,
    senderDeviceId: req.deviceId!,
    recipientUserIds: recipients,
    ackedByUserIds: new Set<string>(),
    ciphertextB64: data.ciphertextB64,
    ivB64: data.ivB64,
    aad: data.aad,
    signatureB64: data.signatureB64,
    messageType: data.messageType,
    mediaId: data.mediaId ?? null,
    deliveryAttempts: 0,
    lastAttemptMs: null,
    createdAtMs: now,
    expiresAtMs,
  });
  seenMessageIds.set(data.messageId, expiresAtMs);

  for (const recipientId of recipients) {
    if (recipientId !== req.userId) {
      notifyUserWakeup(recipientId);
    }
  }

  logAudit('RELAY_ENQUEUED', req.userId!, data.messageId, data.ciphertextB64.length, 'QUEUED_TTL', now);
  res.status(202).json({
    messageId: data.messageId,
    status: 'QUEUED_TTL',
    expiresAt: new Date(expiresAtMs).toISOString(),
    pushPreview: 'You have a new private message.',
  });
});

// Fetch pending ciphertext (DOES NOT delete — waits for explicit local persistence ACK)
app.get('/v1/relay/pending', requireAuth, (req: AuthedRequest, res: Response) => {
  const now = Date.now();
  purgeExpiredState(now);

  const pending = [];
  for (const env of relayQueue.values()) {
    const conv = conversations.get(env.conversationId);
    if (
      conv?.memberUserIds.has(req.userId!) &&
      env.recipientUserIds.has(req.userId!) &&
      !env.ackedByUserIds.has(req.userId!)
    ) {
      env.deliveryAttempts += 1;
      env.lastAttemptMs = now;
      pending.push({
        messageId: env.messageId,
        conversationId: env.conversationId,
        senderUserId: env.senderUserId,
        ciphertextB64: env.ciphertextB64,
        ivB64: env.ivB64,
        aad: env.aad,
        signatureB64: env.signatureB64,
        messageType: env.messageType,
        mediaId: env.mediaId,
        createdAt: new Date(env.createdAtMs).toISOString(),
        expiresAt: new Date(env.expiresAtMs).toISOString(),
      });
      if (pending.length >= 100) break;
    }
  }

  logAudit('RELAY_FETCH', req.userId!, `count:${pending.length}`, 0, 'AWAITING_ACK', now);
  res.json({ envelopes: pending });
});

// Acknowledge persistence ONLY after local encrypted SQLite commit; deletes ciphertext immediately
app.post('/v1/relay/ack', requireAuth, (req: AuthedRequest, res: Response) => {
  const now = Date.now();
  const parsed = AckSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Explicit localPersistenceConfirmed=true required' });
    return;
  }
  const env = relayQueue.get(parsed.data.messageId);
  if (!env) {
    res.status(200).json({ deletedFromRelay: false });
    return;
  }
  const conv = conversations.get(env.conversationId);
  if (!conv?.memberUserIds.has(req.userId!) || !env.recipientUserIds.has(req.userId!)) {
    logAudit('RELAY_ACK', req.userId!, parsed.data.messageId, 0, 'FORBIDDEN', now);
    res.status(403).json({ error: 'Not authorized to acknowledge this message' });
    return;
  }

  env.ackedByUserIds.add(req.userId!);
  let allAcked = true;
  for (const recipientId of env.recipientUserIds) {
    if (!env.ackedByUserIds.has(recipientId)) {
      allAcked = false;
      break;
    }
  }
  if (allAcked) {
    relayQueue.delete(env.messageId);
  }
  logAudit(
    allAcked ? 'RELAY_DELETED_AFTER_ACK' : 'RELAY_PARTIAL_ACK',
    req.userId!,
    env.messageId,
    0,
    allAcked ? 'PURGED' : 'PARTIAL',
    now,
  );
  res.json({ deletedFromRelay: allAcked });
});

// Periodic in-memory TTL cleanup timer (no paid background worker needed)
const cleanupTimer: NodeJS.Timeout = setInterval(() => {
  purgeExpiredState();
}, CLEANUP_INTERVAL_MS);
cleanupTimer.unref();

const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: '/ws' });

wss.on('connection', (socket: WebSocket, req: http.IncomingMessage) => {
  const authHeader = req.headers.authorization;
  let authedUserId: string | null = null;

  const registerSocket = (userId: string) => {
    authedUserId = userId;
    let set = socketsByUser.get(userId);
    if (!set) {
      set = new Set<WebSocket>();
      socketsByUser.set(userId, set);
    }
    set.add(socket);
    socket.send(JSON.stringify({ type: 'authenticated', policy: 'ack_required_after_local_persistence' }));
  };

  if (authHeader?.startsWith('Bearer ')) {
    const session = resolveSessionToken(authHeader.slice('Bearer '.length).trim());
    if (session) {
      registerSocket(session.userId);
    } else {
      socket.close(4001, 'Invalid session');
      return;
    }
  } else {
    // Allow first-frame Bearer auth for clients unable to attach WS upgrade headers
    const authTimeout: NodeJS.Timeout = setTimeout(() => {
      if (!authedUserId) socket.close(4001, 'Authentication timeout');
    }, 10_000);
    socket.once('message', (raw: RawData) => {
      clearTimeout(authTimeout);
      try {
        const msg = JSON.parse(raw.toString()) as { type?: string; token?: string };
        if (msg.type === 'auth' && typeof msg.token === 'string') {
          const session = resolveSessionToken(msg.token);
          if (session) {
            registerSocket(session.userId);
            return;
          }
        }
      } catch {
        // fall through to close
      }
      socket.close(4001, 'Authentication required');
    });
  }

  socket.on('close', () => {
    if (!authedUserId) return;
    const set = socketsByUser.get(authedUserId);
    if (set) {
      set.delete(socket);
      if (set.size === 0) socketsByUser.delete(authedUserId);
    }
  });
});

server.listen(PORT, () => {
  console.log(`Circle in-memory ephemeral relay listening on port ${PORT} (no database, max TTL ${MAX_TTL_SECONDS}s)`);
});
