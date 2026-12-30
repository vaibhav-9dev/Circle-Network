package com.example.relay

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RenderHealthStatus(
    val isOnline: Boolean,
    val storageMode: String,
    val maxTtlSeconds: Long,
    val queuedEnvelopes: Int,
    val error: String? = null,
)

data class RenderAuthSession(
    val userId: String,
    val deviceId: String,
    val role: String,
    val fingerprint: String,
    val sessionToken: String,
)

data class RemoteRelayEnvelopeDto(
    val messageId: String,
    val conversationId: String,
    val senderUserId: String,
    val ciphertextB64: String,
    val ivB64: String,
    val aad: String,
    val signatureB64: String,
    val messageType: String,
    val mediaId: String?,
)

data class RemoteCircleMemberDto(
    val userId: String,
    val username: String,
    val role: String,
    val fingerprint: String,
    val publicKeyB64: String,
    val agreementPublicKeyB64: String = "",
    val joinedAtMs: Long,
)

data class RemoteConversationDto(
    val conversationId: String,
    val title: String,
    val isGroup: Boolean,
    val memberUserIds: List<String>,
    val mlsEpoch: Int,
    val createdAtMs: Long,
)

data class RemoteDeviceDto(
    val deviceId: String,
    val userId: String,
    val deviceLabel: String,
    val platform: String,
    val fingerprint: String,
    val revoked: Boolean,
    val lastActiveMs: Long,
)

sealed interface RenderApiResult<out T> {
    data class Ok<T>(val value: T) : RenderApiResult<T>
    data class Err(val message: String, val httpCode: Int = 0) : RenderApiResult<Nothing>
}

/**
 * Live HTTPS + WSS client targeting Circle's zero-cost in-memory Render ephemeral relay.
 *
 * Security invariants:
 * - Never logs message bodies, encryption keys, session tokens, or invitation tokens.
 * - Uses Bearer session authentication stored encrypted on device only.
 * - Never deletes queued relay envelopes on WebSocket connect; explicit persistence ACK required.
 */
class RenderRelayClient(
    val baseUrl: String = DEFAULT_BASE_URL,
    val wsUrl: String = DEFAULT_WS_URL,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://circle-ephemeral-relay.onrender.com"
        const val DEFAULT_WS_URL = "wss://circle-ephemeral-relay.onrender.com/ws"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS) // Accommodates Render free-tier cold start
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeSocket: WebSocket? = null

    suspend fun checkHealth(): RenderHealthStatus = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/health")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@runCatching RenderHealthStatus(
                        isOnline = false,
                        storageMode = "unreachable",
                        maxTtlSeconds = 0,
                        queuedEnvelopes = 0,
                        error = "HTTP ${resp.code}",
                    )
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                RenderHealthStatus(
                    isOnline = json.optString("status") == "ok",
                    storageMode = json.optString("storageMode", "in_memory_ephemeral"),
                    maxTtlSeconds = json.optLong("maxTtlSeconds", 604800L),
                    queuedEnvelopes = json.optInt("queuedEnvelopes", 0),
                )
            }
        }.getOrElse { ex ->
            RenderHealthStatus(
                isOnline = false,
                storageMode = "offline",
                maxTtlSeconds = 0,
                queuedEnvelopes = 0,
                error = ex.localizedMessage ?: "Network unavailable",
            )
        }
    }

    suspend fun bootstrapOwner(
        username: String,
        deviceLabel: String,
        publicKeyB64: String,
        agreementPublicKeyB64: String = "",
        bootstrapToken: String = "",
    ): RenderApiResult<RenderAuthSession> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("username", username)
            put("deviceLabel", deviceLabel.ifBlank { "Android Device" })
            put("platform", "android")
            put("publicKeyB64", publicKeyB64)
            put("agreementPublicKeyB64", agreementPublicKeyB64)
            if (bootstrapToken.isNotBlank()) {
                put("bootstrapToken", bootstrapToken.trim())
            }
        }
        postJson("/v1/auth/bootstrap-owner", body, sessionToken = null) { json ->
            RenderAuthSession(
                userId = json.getString("userId"),
                deviceId = json.getString("deviceId"),
                role = json.getString("role"),
                fingerprint = json.getString("fingerprint"),
                sessionToken = json.getString("sessionToken"),
            )
        }
    }

    suspend fun redeemInvite(
        username: String,
        inviteToken: String,
        deviceLabel: String,
        publicKeyB64: String,
        agreementPublicKeyB64: String = "",
    ): RenderApiResult<RenderAuthSession> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("username", username)
            put("inviteToken", inviteToken.trim())
            put("deviceLabel", deviceLabel.ifBlank { "Android Device" })
            put("platform", "android")
            put("publicKeyB64", publicKeyB64)
            put("agreementPublicKeyB64", agreementPublicKeyB64)
        }
        postJson("/v1/auth/redeem-invite", body, sessionToken = null) { json ->
            RenderAuthSession(
                userId = json.getString("userId"),
                deviceId = json.getString("deviceId"),
                role = json.getString("role"),
                fingerprint = json.getString("fingerprint"),
                sessionToken = json.getString("sessionToken"),
            )
        }
    }

    suspend fun createInvite(
        sessionToken: String,
        ttlHours: Int,
    ): RenderApiResult<String> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply { put("ttlHours", ttlHours.coerceIn(1, 168)) }
        postJson("/v1/invitations", body, sessionToken = sessionToken) { json ->
            json.getString("token")
        }
    }

    suspend fun fetchMembers(sessionToken: String): RenderApiResult<List<RemoteCircleMemberDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/v1/members")
                    .header("Authorization", "Bearer $sessionToken")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        return@runCatching RenderApiResult.Err(err.orEmpty().ifBlank { "HTTP ${resp.code}" }, resp.code)
                    }
                    val arr = JSONObject(raw).optJSONArray("members")
                    val list = mutableListOf<RemoteCircleMemberDto>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            list.add(
                                RemoteCircleMemberDto(
                                    userId = obj.getString("userId"),
                                    username = obj.getString("username"),
                                    role = obj.optString("role", "MEMBER"),
                                    fingerprint = obj.optString("fingerprint", ""),
                                    publicKeyB64 = obj.optString("publicKeyB64", ""),
                                    agreementPublicKeyB64 = obj.optString("agreementPublicKeyB64", ""),
                                    joinedAtMs = obj.optLong("joinedAtMs", System.currentTimeMillis()),
                                )
                            )
                        }
                    }
                    RenderApiResult.Ok(list)
                }
            }.getOrElse { ex ->
                RenderApiResult.Err(ex.localizedMessage ?: "Network error")
            }
        }

    suspend fun revokeInvitation(
        sessionToken: String,
        tokenHashHex: String,
    ): RenderApiResult<Boolean> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply { put("tokenHashHex", tokenHashHex.lowercase()) }
        postJson("/v1/invitations/revoke", body, sessionToken = sessionToken) { json ->
            json.optBoolean("revoked", false)
        }
    }

    suspend fun fetchDevices(sessionToken: String): RenderApiResult<List<RemoteDeviceDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/v1/devices")
                    .header("Authorization", "Bearer $sessionToken")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        return@runCatching RenderApiResult.Err(err.orEmpty().ifBlank { "HTTP ${resp.code}" }, resp.code)
                    }
                    val arr = JSONObject(raw).optJSONArray("devices")
                    val list = mutableListOf<RemoteDeviceDto>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            list.add(
                                RemoteDeviceDto(
                                    deviceId = obj.getString("deviceId"),
                                    userId = obj.getString("userId"),
                                    deviceLabel = obj.optString("deviceLabel", "Device"),
                                    platform = obj.optString("platform", "android"),
                                    fingerprint = obj.optString("fingerprint", ""),
                                    revoked = obj.optBoolean("revoked", false),
                                    lastActiveMs = obj.optLong("lastActiveMs", System.currentTimeMillis()),
                                )
                            )
                        }
                    }
                    RenderApiResult.Ok(list)
                }
            }.getOrElse { ex ->
                RenderApiResult.Err(ex.localizedMessage ?: "Network error")
            }
        }

    suspend fun revokeDevice(
        sessionToken: String,
        deviceId: String,
    ): RenderApiResult<Boolean> = withContext(Dispatchers.IO) {
        postJson("/v1/devices/$deviceId/revoke", JSONObject(), sessionToken = sessionToken) { json ->
            json.optBoolean("revoked", false)
        }
    }

    suspend fun fetchConversations(sessionToken: String): RenderApiResult<List<RemoteConversationDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/v1/conversations")
                    .header("Authorization", "Bearer $sessionToken")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        return@runCatching RenderApiResult.Err(err.orEmpty().ifBlank { "HTTP ${resp.code}" }, resp.code)
                    }
                    val arr = JSONObject(raw).optJSONArray("conversations")
                    val list = mutableListOf<RemoteConversationDto>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            val membersArr = obj.optJSONArray("memberUserIds")
                            val members = mutableListOf<String>()
                            if (membersArr != null) {
                                for (j in 0 until membersArr.length()) {
                                    members.add(membersArr.getString(j))
                                }
                            }
                            list.add(
                                RemoteConversationDto(
                                    conversationId = obj.getString("conversationId"),
                                    title = obj.optString("title", ""),
                                    isGroup = obj.optBoolean("isGroup", false),
                                    memberUserIds = members,
                                    mlsEpoch = obj.optInt("mlsEpoch", 1),
                                    createdAtMs = obj.optLong("createdAtMs", System.currentTimeMillis()),
                                )
                            )
                        }
                    }
                    RenderApiResult.Ok(list)
                }
            }.getOrElse { ex ->
                RenderApiResult.Err(ex.localizedMessage ?: "Network error")
            }
        }

    suspend fun ensureConversation(
        sessionToken: String,
        conversationId: String,
        title: String,
        isGroup: Boolean,
        memberUserIds: List<String>,
    ): RenderApiResult<String> = withContext(Dispatchers.IO) {
        val membersJson = org.json.JSONArray().apply {
            memberUserIds.distinct().forEach { put(it) }
        }
        val body = JSONObject().apply {
            put("conversationId", conversationId)
            put("title", title.take(80))
            put("isGroup", isGroup)
            put("memberUserIds", membersJson)
        }
        postJson("/v1/conversations", body, sessionToken = sessionToken) { json ->
            json.getString("conversationId")
        }
    }

    suspend fun enqueueEnvelope(
        sessionToken: String,
        messageId: String,
        conversationId: String,
        recipientUserIds: List<String>,
        ciphertextB64: String,
        ivB64: String,
        aad: String,
        signatureB64: String,
        messageType: String,
        mediaId: String? = null,
        ttlSeconds: Int = 604800,
    ): RenderApiResult<String> = withContext(Dispatchers.IO) {
        val recipientsJson = org.json.JSONArray().apply {
            recipientUserIds.distinct().forEach { put(it) }
        }
        val body = JSONObject().apply {
            put("messageId", messageId)
            put("conversationId", conversationId)
            put("recipientUserIds", recipientsJson)
            put("ciphertextB64", ciphertextB64)
            put("ivB64", ivB64)
            put("aad", aad)
            put("signatureB64", signatureB64)
            put("messageType", messageType)
            if (!mediaId.isNullOrBlank()) put("mediaId", mediaId)
            put("ttlSeconds", ttlSeconds.coerceIn(60, 604800))
        }
        postJson("/v1/relay/enqueue", body, sessionToken = sessionToken) { json ->
            json.optString("status", "QUEUED_TTL")
        }
    }

    suspend fun fetchPending(sessionToken: String): RenderApiResult<List<RemoteRelayEnvelopeDto>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/v1/relay/pending")
                    .header("Authorization", "Bearer $sessionToken")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        return@runCatching RenderApiResult.Err(err.orEmpty().ifBlank { "HTTP ${resp.code}" }, resp.code)
                    }
                    val arr = JSONObject(raw).optJSONArray("envelopes")
                    val list = mutableListOf<RemoteRelayEnvelopeDto>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.getJSONObject(i)
                            list.add(
                                RemoteRelayEnvelopeDto(
                                    messageId = obj.getString("messageId"),
                                    conversationId = obj.getString("conversationId"),
                                    senderUserId = obj.getString("senderUserId"),
                                    ciphertextB64 = obj.getString("ciphertextB64"),
                                    ivB64 = obj.getString("ivB64"),
                                    aad = obj.getString("aad"),
                                    signatureB64 = obj.getString("signatureB64"),
                                    messageType = obj.getString("messageType"),
                                    mediaId = if (obj.isNull("mediaId")) null else obj.optString("mediaId"),
                                )
                            )
                        }
                    }
                    RenderApiResult.Ok(list)
                }
            }.getOrElse { ex ->
                RenderApiResult.Err(ex.localizedMessage ?: "Network error")
            }
        }

    suspend fun acknowledgePersisted(
        sessionToken: String,
        messageId: String,
    ): RenderApiResult<Boolean> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("messageId", messageId)
            put("localPersistenceConfirmed", true)
        }
        postJson("/v1/relay/ack", body, sessionToken = sessionToken) { json ->
            json.optBoolean("deletedFromRelay", false)
        }
    }

    fun connectWakeupSocket(
        sessionToken: String,
        onAuthenticated: () -> Unit,
        onWakeup: () -> Unit,
        onMembersUpdated: () -> Unit = {},
        onConversationsUpdated: () -> Unit = {},
        onDisconnected: (String) -> Unit,
    ) {
        disconnectWakeupSocket()
        val req = Request.Builder().url(wsUrl).build()
        activeSocket = client.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val authFrame = JSONObject().apply {
                        put("type", "auth")
                        put("token", sessionToken)
                    }
                    webSocket.send(authFrame.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val json = JSONObject(text)
                        when (json.optString("type")) {
                            "authenticated" -> onAuthenticated()
                            "new_private_message" -> onWakeup()
                            "members_updated" -> onMembersUpdated()
                            "conversations_updated" -> onConversationsUpdated()
                        }
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    onDisconnected(reason.ifBlank { "Closed ($code)" })
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    onDisconnected(t.localizedMessage ?: "Socket error")
                }
            },
        )
    }

    fun disconnectWakeupSocket() {
        activeSocket?.close(1000, "Client closed")
        activeSocket = null
    }

    private fun <T> postJson(
        path: String,
        body: JSONObject,
        sessionToken: String?,
        parser: (JSONObject) -> T,
    ): RenderApiResult<T> = runCatching {
        val builder = Request.Builder()
            .url("$baseUrl$path")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (!sessionToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $sessionToken")
        }
        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                return@runCatching RenderApiResult.Err(err.orEmpty().ifBlank { "HTTP ${resp.code}" }, resp.code)
            }
            RenderApiResult.Ok(parser(JSONObject(raw)))
        }
    }.getOrElse { ex ->
        RenderApiResult.Err(ex.localizedMessage ?: "Network error")
    }
}
