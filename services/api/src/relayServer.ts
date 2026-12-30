import crypto from 'crypto';
import express, { Request, Response, NextFunction } from 'express';
import helmet from 'helmet';
import rateLimit from 'express-rate-limit';
import cors from 'cors';
import { Pool } from 'pg';
import { z } from 'zod';
import { WebSocketServer } from 'ws';
import http from 'http';

const PORT = Number(process.env.PORT ?? 10000);
const MAX_TTL_SECONDS = 7 * 24 * 60 * 60; // 7 days hard cap
const ALLOWED_ORIGINS = (process.env.ALLOWED_ORIGINS ?? '').split(',').filter(Boolean);

const pool = new Pool({
  connectionString: process.env.DATABASE_URL,
  ssl: process.env.NODE_ENV === 'production' ? { rejectUnauthorized: true } : false,
  max: 12,
});

const app = express();
app.use(helmet());
app.use(
  cors({
    origin: (origin, cb) => {
      if (!origin || ALLOWED_ORIGINS.includes(origin)) return cb(null, true);
      return cb(new Error('Origin not allowed'));
    },
    credentials: true,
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
  role?: 'OWNER' | 'MEMBER';
}

function sha256Hex(input: string): string {
  return crypto.createHash('sha256').update(input).digest('hex');
}

async function logAudit(
  eventType: string,
  actorId: string,
  targetId: string,
  payloadBytes: number,
  outcome: string,
): Promise<void> {
  await pool.query(
    `INSERT INTO audit_events (event_type, actor_hash_prefix, target_id, payload_bytes, outcome)
     VALUES ($1, $2, $3, $4, $5)`,
    [eventType.slice(0, 48), sha256Hex(actorId).slice(0, 10), targetId.slice(0, 48), payloadBytes, outcome.slice(0, 48)],
  );
}

async function requireAuth(req: AuthedRequest, res: Response, next: NextFunction): Promise<void> {
  const header = req.headers.authorization;
  if (!header?.startsWith('Bearer ')) {
    res.status(401).json({ error: 'Authentication required' });
    return;
  }
  const token = header.slice('Bearer '.length).trim();
  const tokenHash = sha256Hex(token);
  const { rows } = await pool.query(
    `SELECT s.user_id, s.device_id, u.role
     FROM sessions s
     JOIN users u ON u.user_id = s.user_id
     JOIN devices d ON d.device_id = s.device_id
     WHERE s.token_hash_hex = $1 AND s.revoked = FALSE AND d.revoked = FALSE AND s.expires_at > NOW()`,
    [tokenHash],
  );
  if (rows.length === 0) {
    res.status(401).json({ error: 'Invalid or expired session' });
    return;
  }
  req.userId = rows[0].user_id;
  req.deviceId = rows[0].device_id;
  req.role = rows[0].role;
  next();
}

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
  ttlSeconds: z.number().int().min(60).max(MAX_TTL_SECONDS).default(MAX_TTL_SECONDS),
});

const AckSchema = z.object({
  messageId: z.string().min(8).max(64),
  localPersistenceConfirmed: z.literal(true),
});

app.get('/health', async (_req, res) => {
  await pool.query('SELECT 1');
  res.json({ status: 'ok', relayMode: 'ephemeral_ttl_7d', permanentMessageHistory: false });
});

// Owner-only single-use expiring invite generation
app.post('/v1/invitations', requireAuth, async (req: AuthedRequest, res: Response) => {
  if (req.role !== 'OWNER') {
    await logAudit('INVITE_CREATE', req.userId!, 'denied', 0, 'FORBIDDEN');
    res.status(403).json({ error: 'Only the circle owner can generate invitations' });
    return;
  }
  const ttlHours = Math.min(Math.max(Number(req.body?.ttlHours ?? 24), 1), 168);
  const rawToken = `CRC-${crypto.randomBytes(8).toString('hex').toUpperCase().match(/.{4}/g)!.join('-')}`;
  const inviteId = `inv_${crypto.randomBytes(6).toString('hex')}`;
  await pool.query(
    `INSERT INTO invitations (invite_id, token_hash_hex, created_by, expires_at)
     VALUES ($1, $2, $3, NOW() + ($4 || ' hours')::INTERVAL)`,
    [inviteId, sha256Hex(rawToken), req.userId, String(ttlHours)],
  );
  await logAudit('INVITE_CREATED', req.userId!, inviteId, 0, 'OK');
  res.status(201).json({ inviteId, token: rawToken, ttlHours });
});

// Enqueue ciphertext temporarily (idempotent by messageId, strict TTL)
app.post('/v1/relay/enqueue', requireAuth, async (req: AuthedRequest, res: Response) => {
  const parsed = EnqueueSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Invalid encrypted envelope payload' });
    return;
  }
  const data = parsed.data;
  const memberRes = await pool.query(
    `SELECT user_id FROM conversation_members WHERE conversation_id = $1`,
    [data.conversationId],
  );
  const members = new Set(memberRes.rows.map((r) => r.user_id as string));
  if (!members.has(req.userId!)) {
    await logAudit('RELAY_ENQUEUE', req.userId!, data.messageId, 0, 'FORBIDDEN_NOT_MEMBER');
    res.status(403).json({ error: 'Not a member of this conversation' });
    return;
  }
  if (data.recipientUserIds.some((id) => !members.has(id))) {
    res.status(403).json({ error: 'Recipient not authorized in conversation' });
    return;
  }

  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    await client.query(
      `INSERT INTO ephemeral_relay_queue
       (message_id, conversation_id, sender_user_id, sender_device_id, ciphertext_b64, iv_b64, aad, signature_b64, message_type, media_id, expires_at)
       VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10, NOW() + ($11 || ' seconds')::INTERVAL)
       ON CONFLICT (message_id) DO NOTHING`,
      [
        data.messageId,
        data.conversationId,
        req.userId,
        req.deviceId,
        data.ciphertextB64,
        data.ivB64,
        data.aad,
        data.signatureB64,
        data.messageType,
        data.mediaId ?? null,
        String(data.ttlSeconds),
      ],
    );
    for (const recipientId of data.recipientUserIds) {
      await client.query(
        `INSERT INTO ephemeral_relay_recipients (message_id, recipient_user_id)
         VALUES ($1, $2) ON CONFLICT DO NOTHING`,
        [data.messageId, recipientId],
      );
    }
    await client.query('COMMIT');
    await logAudit('RELAY_ENQUEUED', req.userId!, data.messageId, data.ciphertextB64.length, 'QUEUED');
    // Push notification payload is strictly generic (no message plaintext!)
    res.status(202).json({
      messageId: data.messageId,
      status: 'QUEUED_TTL',
      pushPreview: 'You have a new private message.',
    });
  } catch {
    await client.query('ROLLBACK');
    res.status(500).json({ error: 'Relay enqueue failed' });
  } finally {
    client.release();
  }
});

// Fetch pending ciphertext (DOES NOT delete — waits for explicit local persistence ACK)
app.get('/v1/relay/pending', requireAuth, async (req: AuthedRequest, res: Response) => {
  const { rows } = await pool.query(
    `SELECT q.message_id, q.conversation_id, q.sender_user_id, q.ciphertext_b64, q.iv_b64,
            q.aad, q.signature_b64, q.message_type, q.media_id, q.created_at, q.expires_at
     FROM ephemeral_relay_queue q
     JOIN ephemeral_relay_recipients r ON r.message_id = q.message_id
     WHERE r.recipient_user_id = $1 AND r.acked_persisted = FALSE AND q.expires_at > NOW()
     ORDER BY q.created_at ASC
     LIMIT 100`,
    [req.userId],
  );
  await pool.query(
    `UPDATE ephemeral_relay_recipients
     SET delivery_attempts = delivery_attempts + 1, last_attempt_at = NOW()
     WHERE recipient_user_id = $1 AND acked_persisted = FALSE`,
    [req.userId],
  );
  res.json({ envelopes: rows });
});

// Acknowledge persistence ONLY after local encrypted SQLite commit; purges ciphertext when all ACK
app.post('/v1/relay/ack', requireAuth, async (req: AuthedRequest, res: Response) => {
  const parsed = AckSchema.safeParse(req.body);
  if (!parsed.success) {
    res.status(400).json({ error: 'Explicit localPersistenceConfirmed=true required' });
    return;
  }
  const { messageId } = parsed.data;
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const updated = await client.query(
      `UPDATE ephemeral_relay_recipients
       SET acked_persisted = TRUE
       WHERE message_id = $1 AND recipient_user_id = $2`,
      [messageId, req.userId],
    );
    if (updated.rowCount === 0) {
      await client.query('ROLLBACK');
      res.status(200).json({ deletedFromRelay: false });
      return;
    }
    const remaining = await client.query(
      `SELECT COUNT(*)::int AS cnt FROM ephemeral_relay_recipients
       WHERE message_id = $1 AND acked_persisted = FALSE`,
      [messageId],
    );
    let deleted = false;
    if (remaining.rows[0].cnt === 0) {
      await client.query(`DELETE FROM ephemeral_relay_queue WHERE message_id = $1`, [messageId]);
      deleted = true;
    }
    await client.query('COMMIT');
    await logAudit(deleted ? 'RELAY_DELETED_AFTER_ACK' : 'RELAY_PARTIAL_ACK', req.userId!, messageId, 0, 'OK');
    res.json({ deletedFromRelay: deleted });
  } catch {
    await client.query('ROLLBACK');
    res.status(500).json({ error: 'ACK processing failed' });
  } finally {
    client.release();
  }
});

// Automatic TTL purge worker (runs every 15 minutes)
async function purgeExpiredEnvelopes(): Promise<void> {
  const result = await pool.query(`DELETE FROM ephemeral_relay_queue WHERE expires_at <= NOW()`);
  if ((result.rowCount ?? 0) > 0) {
    await logAudit('RELAY_EXPIRED_PURGE', 'system_cron', `count:${result.rowCount}`, 0, 'PURGED');
  }
}
setInterval(() => {
  void purgeExpiredEnvelopes().catch(() => {});
}, 15 * 60_000);

const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: '/ws' });
wss.on('connection', (socket) => {
  // WebSocket only sends lightweight wakeup pings — never deletes relay messages on connect!
  socket.send(JSON.stringify({ type: 'connected', policy: 'ack_required_after_local_persistence' }));
});

server.listen(PORT, () => {
  console.log(`Circle ephemeral relay listening on port ${PORT}`);
});
