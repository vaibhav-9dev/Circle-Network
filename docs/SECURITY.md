# CIRCLE Security & Privacy Architecture

## End-to-End Encryption Boundaries

1. **Client-Side AES-256-GCM Authenticated Encryption (Implemented)**
   - Every local SQLite message body, post caption, comment, story, and invite token is encrypted with AES-256-GCM (random 96-bit IV, 128-bit authentication tag, explicit AAD binding).
   - Media attachments generate a fresh random 256-bit Content Encryption Key (CEK) per file with SHA-256 ciphertext verification.
   - Recovery vaults derive keys with `PBKDF2WithHmacSHA256` (120,000 iterations) + AES-256-GCM.

2. **Hardware-Backed Key Isolation (Implemented on Android)**
   - Device identity keys and the local database master key are generated and stored inside `AndroidKeyStore`.
   - `android:allowBackup="false"` and strict `backup_rules.xml` / `data_extraction_rules.xml` exclude databases, DataStore, and encrypted media from Android Auto Backup and unverified device transfers.

3. **Ephemeral Relay Guarantees (Implemented in Engine & `/services/api`)**
   - Server stores **zero permanent message history**.
   - Pending ciphertext is strictly capped at a **7-day maximum TTL**.
   - Duplicate `messageId` submissions are handled idempotently.
   - WebSocket wakeups never delete messages; removal happens **only** after explicit recipient persistence ACK confirming local encrypted SQLite storage.
   - Push notifications carry generic copy only: `"You have a new private message."`.

4. **Explicitly Incomplete Native Protocol Boundaries (Do Not Misrepresent)**
   - **Signal Protocol Double Ratchet (`libsignal-android`)**: Interface boundary `SignalProtocolBoundary` currently uses `ECDH P-256 + HKDF-SHA256 + AES-256-GCM + ECDSA`. Native `libsignal` X3DH + per-message Double Ratchet must be linked before production launch for full forward secrecy and post-compromise security.
   - **MLS Group Messaging (`RFC 9420`)**: Interface boundary `MlsGroupBoundary` currently uses authenticated sender-key AES-256-GCM. Native `OpenMLS` TreeKEM must be linked for cryptographic group forward secrecy on member removal.
   - **Live Render Network Transport**: The Android app runs against the in-process `EphemeralRelayEngine` that enforces the identical contract as `/services/api/src/relayServer.ts`. Production Retrofit/OkHttp + WSS wiring should be enabled once the Render service is deployed with TLS 1.3.

## Remaining Metadata Exposure

Even with E2EE and ephemeral relay deletion, a compromised relay operator can temporarily observe:
- Sender/recipient hashed/opaque user IDs and conversation membership.
- Approximate enqueue/ACK timestamps and ciphertext byte lengths.
- Client IP addresses at TLS termination (mitigated by short log retention and IP scrubbing).
