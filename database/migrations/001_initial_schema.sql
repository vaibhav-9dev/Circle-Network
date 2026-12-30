-- CIRCLE PostgreSQL Initial Schema
-- Privacy Guarantee: NO permanent message bodies or conversation history tables exist.
-- Only ephemeral encrypted envelopes (with strict 7-day max TTL) are queued until ACK deletion.

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

CREATE TABLE IF NOT EXISTS users (
    user_id         TEXT PRIMARY KEY,
    username        TEXT UNIQUE NOT NULL,
    role            TEXT NOT NULL CHECK (role IN ('OWNER', 'MEMBER')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS invitations (
    invite_id       TEXT PRIMARY KEY,
    token_hash_hex  TEXT UNIQUE NOT NULL,
    created_by      TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    expires_at      TIMESTAMPTZ NOT NULL,
    used_by         TEXT REFERENCES users(user_id),
    revoked         BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS devices (
    device_id       TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    device_label    TEXT NOT NULL,
    platform        TEXT NOT NULL,
    public_key_b64  TEXT NOT NULL,
    fingerprint     TEXT NOT NULL,
    revoked         BOOLEAN NOT NULL DEFAULT FALSE,
    last_active_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS public_keys (
    key_id          TEXT PRIMARY KEY,
    device_id       TEXT NOT NULL REFERENCES devices(device_id) ON DELETE CASCADE,
    key_type        TEXT NOT NULL CHECK (key_type IN ('IDENTITY', 'SIGNED_PREKEY', 'ONE_TIME_PREKEY')),
    public_key_b64  TEXT NOT NULL,
    signature_b64   TEXT,
    consumed        BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS sessions (
    session_id      TEXT PRIMARY KEY,
    user_id         TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    device_id       TEXT NOT NULL REFERENCES devices(device_id) ON DELETE CASCADE,
    token_hash_hex  TEXT UNIQUE NOT NULL,
    expires_at      TIMESTAMPTZ NOT NULL,
    revoked         BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS friend_relationships (
    requester_id    TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    target_id       TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    status          TEXT NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (requester_id, target_id)
);

CREATE TABLE IF NOT EXISTS conversations (
    conversation_id TEXT PRIMARY KEY,
    is_group        BOOLEAN NOT NULL,
    mls_epoch       INTEGER NOT NULL DEFAULT 1,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS conversation_members (
    conversation_id TEXT NOT NULL REFERENCES conversations(conversation_id) ON DELETE CASCADE,
    user_id         TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    joined_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (conversation_id, user_id)
);

CREATE TABLE IF NOT EXISTS key_packages (
    package_id      TEXT PRIMARY KEY,
    conversation_id TEXT NOT NULL REFERENCES conversations(conversation_id) ON DELETE CASCADE,
    recipient_id    TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    ciphertext_b64  TEXT NOT NULL,
    iv_b64          TEXT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Encrypted media blob references ONLY (original plaintext media is never uploaded)
CREATE TABLE IF NOT EXISTS encrypted_media (
    media_id        TEXT PRIMARY KEY,
    owner_user_id   TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    object_key      TEXT NOT NULL,
    mime_type       TEXT NOT NULL,
    ciphertext_sha256 TEXT NOT NULL,
    expires_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS posts (
    post_id         TEXT PRIMARY KEY,
    author_user_id  TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    ciphertext_b64  TEXT NOT NULL,
    iv_b64          TEXT NOT NULL,
    aad             TEXT NOT NULL,
    media_id        TEXT REFERENCES encrypted_media(media_id) ON DELETE SET NULL,
    expires_at      TIMESTAMPTZ, -- non-null for 24h stories
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS comments (
    comment_id      TEXT PRIMARY KEY,
    post_id         TEXT NOT NULL REFERENCES posts(post_id) ON DELETE CASCADE,
    author_user_id  TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    ciphertext_b64  TEXT NOT NULL,
    iv_b64          TEXT NOT NULL,
    aad             TEXT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS reactions (
    post_id         TEXT NOT NULL REFERENCES posts(post_id) ON DELETE CASCADE,
    user_id         TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    emoji_code      TEXT NOT NULL DEFAULT 'HEART',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (post_id, user_id)
);

-- EPHEMERAL ENCRYPTED MESSAGE RELAY QUEUE
-- Strictly temporary: deleted immediately upon recipient persistence ACK or after expires_at (max 7 days).
CREATE TABLE IF NOT EXISTS ephemeral_relay_queue (
    message_id          TEXT PRIMARY KEY,
    conversation_id     TEXT NOT NULL REFERENCES conversations(conversation_id) ON DELETE CASCADE,
    sender_user_id      TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    sender_device_id    TEXT NOT NULL REFERENCES devices(device_id) ON DELETE CASCADE,
    ciphertext_b64      TEXT NOT NULL,
    iv_b64              TEXT NOT NULL,
    aad                 TEXT NOT NULL,
    signature_b64       TEXT NOT NULL,
    message_type        TEXT NOT NULL CHECK (message_type IN ('TEXT', 'PHOTO_FILE', 'VOICE_NOTE', 'VIDEO')),
    media_id            TEXT REFERENCES encrypted_media(media_id) ON DELETE SET NULL,
    expires_at          TIMESTAMPTZ NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (expires_at <= created_at + INTERVAL '7 days')
);

CREATE TABLE IF NOT EXISTS ephemeral_relay_recipients (
    message_id          TEXT NOT NULL REFERENCES ephemeral_relay_queue(message_id) ON DELETE CASCADE,
    recipient_user_id   TEXT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    acked_persisted     BOOLEAN NOT NULL DEFAULT FALSE,
    delivery_attempts   INTEGER NOT NULL DEFAULT 0,
    last_attempt_at     TIMESTAMPTZ,
    PRIMARY KEY (message_id, recipient_user_id)
);

CREATE INDEX IF NOT EXISTS idx_relay_expires_at ON ephemeral_relay_queue(expires_at);
CREATE INDEX IF NOT EXISTS idx_relay_recipient_pending ON ephemeral_relay_recipients(recipient_user_id) WHERE acked_persisted = FALSE;

CREATE TABLE IF NOT EXISTS recovery_metadata (
    user_id             TEXT PRIMARY KEY REFERENCES users(user_id) ON DELETE CASCADE,
    encrypted_vault_b64 TEXT NOT NULL,
    kdf_algorithm       TEXT NOT NULL DEFAULT 'PBKDF2WithHmacSHA256',
    kdf_iterations      INTEGER NOT NULL CHECK (kdf_iterations >= 100000),
    salt_b64            TEXT NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Metadata-only audit log (zero plaintext fields by schema design)
CREATE TABLE IF NOT EXISTS audit_events (
    event_id            BIGSERIAL PRIMARY KEY,
    event_type          TEXT NOT NULL,
    actor_hash_prefix   TEXT NOT NULL,
    target_id           TEXT NOT NULL,
    payload_bytes       INTEGER NOT NULL DEFAULT 0,
    outcome             TEXT NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
