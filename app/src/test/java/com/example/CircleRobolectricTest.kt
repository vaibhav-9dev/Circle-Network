package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.RecoveryKeyManager
import com.example.crypto.SoftwareTestKeyProvider
import com.example.data.CircleDatabase
import com.example.data.CircleOpResult
import com.example.data.CircleRepository
import com.example.relay.EphemeralRelayEngine
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CircleRobolectricTest {

    private lateinit var db: CircleDatabase
    private lateinit var repo: CircleRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, CircleDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = CircleRepository(
            dao = db.circleDao(),
            keyProvider = SoftwareTestKeyProvider(),
            relayEngine = EphemeralRelayEngine(),
            appContext = context,
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `app name matches Circle`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Circle", context.getString(R.string.app_name))
    }

    @Test
    fun `owner bootstrap starts clean and enforces single use invite tokens`() = runTest {
        val recoveryKey = RecoveryKeyManager.generateRecoveryKey()
        val boot = repo.bootstrapOwnerCircle("owner_account", "Test Phone", recoveryKey)
        assertTrue(boot is CircleOpResult.Ok)

        // Generate single-use invite token
        val invResult = repo.generateInvitation(ttlHours = 24L)
        assertTrue(invResult is CircleOpResult.Ok)
        val token = (invResult as CircleOpResult.Ok).value.rawToken

        // Redeem once -> succeeds
        val join1 = repo.joinWithInviteToken("member_one", token, "Member Phone", RecoveryKeyManager.generateRecoveryKey())
        assertTrue(join1 is CircleOpResult.Ok)

        // Attempt reuse -> rejected
        val join2 = repo.joinWithInviteToken("member_two", token, "Second Phone", RecoveryKeyManager.generateRecoveryKey())
        assertTrue(join2 is CircleOpResult.Err)

        // Non-owner cannot generate invitations
        val unauthorizedInvite = repo.generateInvitation(ttlHours = 24L)
        assertTrue(unauthorizedInvite is CircleOpResult.Err)
    }

    @Test
    fun `local SQLite rows contain ciphertext rather than plaintext message`() = runTest {
        val recoveryKey = RecoveryKeyManager.generateRecoveryKey()
        repo.bootstrapOwnerCircle("owner_account", "Test Phone", recoveryKey)
        val convResult = repo.createGroupConversation("Private Test Group", emptyList())
        assertTrue(convResult is CircleOpResult.Ok)
        val convId = (convResult as CircleOpResult.Ok).value
        val secret = "Secret dinner passcode 8842"
        val sent = repo.sendMessage(convId, secret)
        assertTrue(sent is CircleOpResult.Ok)

        val rawRows = repo.inspectLocalDbCiphertext()
        assertTrue(rawRows.isNotEmpty())
        assertTrue(rawRows.none { it.ciphertextPreview.contains(secret) })
        assertFalse(repo.relayEngine.auditLogger.exportAllText().contains(secret))
    }
}
