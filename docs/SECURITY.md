# CIRCLE Security & Privacy Architecture

## End-to-End Encryption Boundaries

1. **Client-Side AES-256-GCM Authenticated Encryption (Implemented)**
   - Every local SQLite message body, post caption, comment, story, and invite token is encrypted with AES-256-GCM (random 96-bit IV, 128-bit authentication tag, explicit AAD binding).
   - Media attachments generate a fresh random 256-bit Content Encryption Key (CEK) per file with SHA-256 ciphertext verification.
   - Recovery vaults derive keys with `PBKDF2WithHmacSHA256` (120,000 iterations) + AES-256-GCM.

2. **Hardware-Backed Key Isolation (Implemented on Android)**
   - Device identity keys and the local database master key are generated and stored inside `AndroidKeyStore`.
   - `android:allowBackup="false"` and strict `backup_rules.xml` / `data_extraction_rules.xml` exclude databases, DataStore, and encrypted media from Android Auto Backup and unverified device transfers.

3. **Zero-Cost In-Memory Ephemeral Relay (Render Free Tier)**
   - `render.yaml` provisions **only** a free Node.js/TypeScript Web Service (`plan: free`) with **no PostgreSQL database, no `DATABASE_URL`, no persistent disks, and no paid background workers**.
   - Encrypted envelopes are held exclusively in volatile RAM with a **hard-capped 7-day maximum TTL** (`RELAY_MAX_TTL_SECONDS=604800`).
   - Duplicate `messageId` submissions are handled idempotently.
   - WebSocket wakeups never delete messages; ciphertext is deleted **only** after explicit recipient `POST /v1/relay/ack` with `localPersistenceConfirmed: true`.
   - An automatic in-process timer (`cleanupTimer`) removes expired envelopes every 5 minutes, and lazy expiry checks also run on `/health`, `/v1/relay/enqueue`, and `/v1/relay/pending`.
   - Push/wakeup notifications carry generic text only: `"You have a new private message."`.
   - Encrypted conversation history is stored **exclusively on mobile devices** in local encrypted SQLite.

### Important Free-Tier Volatility Limitation

Because the Render Free Web Service uses **volatile in-memory storage** with no database or persistent disk:
- Any **server restart, redeploy, crash, or idle spin-down** clears all in-memory state.
- **Pending undelivered messages** that have not yet been downloaded and acknowledged by recipient devices **can be lost** during a restart.
- Active in-memory user records, invites, sessions, and conversation memberships on the free relay are also reset on restart; clients must re-register/re-sync metadata if the free instance cycles.
- Previously delivered and persisted messages remain intact locally on users' devices inside encrypted SQLite.

> Note: `/database/migrations/001_initial_schema.sql` is retained strictly as an optional future reference if you later upgrade to persistent infrastructure; it is **not** required or provisioned by `render.yaml`.

## Explicitly Incomplete Native Protocol Boundaries

- **Signal Protocol Double Ratchet (`libsignal-android`)**: Interface boundary `SignalProtocolBoundary` currently uses `ECDH P-256 + HKDF-SHA256 + AES-256-GCM + ECDSA`. Native `libsignal` X3DH + per-message Double Ratchet must be linked before production launch for full forward secrecy and post-compromise security.
- **MLS Group Messaging (`RFC 9420`)**: Interface boundary `MlsGroupBoundary` currently uses authenticated sender-key AES-256-GCM. Native `OpenMLS` TreeKEM must be linked for cryptographic group forward secrecy on member removal.
- **Live Render Network Transport**: The Android app currently runs against the in-process `EphemeralRelayEngine` enforcing the same contract as `/services/api/src/relayServer.ts`. Wire Retrofit/OkHttp + WSS once your Render free service URL is deployed.

## Remaining Metadata Exposure

Even with E2EE and ephemeral in-memory relay deletion, a compromised relay operator can temporarily observe:
- Sender/recipient opaque user IDs and conversation membership.
- Approximate enqueue/ACK timestamps and ciphertext byte lengths.
- Client IP addresses at TLS termination.
