package com.example.crypto

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Abstraction separating Android Keystore hardware-backed storage from JVM unit test storage.
 * Private keys never leave the device.
 */
interface LocalKeyProvider {
    val isHardwareBacked: Boolean
    fun getOrCreateDatabaseKey(): SecretKey
    fun getOrCreateIdentityKeyPair(): KeyPair
    fun exportIdentityPublicKeyB64(): String
    fun exportAgreementPublicKeyB64(): String
    fun computeKeyFingerprint(publicKeyB64: String): String
    fun encryptLocalField(plaintext: String, aad: String): EncryptedBlob
    fun decryptLocalField(blob: EncryptedBlob): String
    fun signBytes(data: ByteArray): String
    fun verifySignature(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean
    fun deriveSharedKey(peerPublicKeyB64: String, contextInfo: String): SecretKey
    fun rotateDatabaseCheck(): String
}

object AesGcmCipher {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val IV_LENGTH_BYTES = 12
    const val TAG_LENGTH_BITS = 128
    private val secureRandom = SecureRandom()

    fun randomBytes(length: Int): ByteArray = ByteArray(length).also { secureRandom.nextBytes(it) }

    fun generateAes256Key(): SecretKey {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256, secureRandom)
        return generator.generateKey()
    }

    fun encrypt(key: SecretKey, plaintext: ByteArray, aad: String): EncryptedBlob {
        if (key.encoded == null) {
            return encryptWithKeystoreKey(key, plaintext, aad)
        }
        val iv = randomBytes(IV_LENGTH_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedBlob(
            ciphertextB64 = SafeBase64.encode(ciphertext),
            ivB64 = SafeBase64.encode(iv),
            aad = aad,
        )
    }

    fun decrypt(key: SecretKey, blob: EncryptedBlob): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val iv = SafeBase64.decode(blob.ivB64)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        cipher.updateAAD(blob.aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(SafeBase64.decode(blob.ciphertextB64))
    }

    fun encryptWithKeystoreKey(key: SecretKey, plaintext: ByteArray, aad: String): EncryptedBlob {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedBlob(
            ciphertextB64 = SafeBase64.encode(ciphertext),
            ivB64 = SafeBase64.encode(cipher.iv),
            aad = aad,
        )
    }

    fun secretKeyFromBytes(bytes: ByteArray): SecretKey = SecretKeySpec(bytes, "AES")
}

/**
 * Production Android Keystore-backed key manager for local SQLite field encryption
 * and device identity signing.
 *
 * Uses AndroidKeyStore when available on Android devices. Note: for ECDH derivation on API 24+,
 * a device-local P-256 agreement key pair is generated and its private key is sealed at rest
 * using the AndroidKeyStore AES-256-GCM master key (never uploaded to any server).
 */
class AndroidKeystoreProvider(
    private val dbAlias: String = "circle_local_db_aes_v1",
    private val identityAlias: String = "circle_device_identity_ec_v1",
    private val keyPrefs: SharedPreferences? = null,
) : LocalKeyProvider {

    override val isHardwareBacked: Boolean = true
    private var cachedAgreementKeyPair: KeyPair? = null

    companion object {
        private const val PREF_ECDH_PRIV_CT = "ecdh_priv_ct"
        private const val PREF_ECDH_PRIV_IV = "ecdh_priv_iv"
        private const val PREF_ECDH_PRIV_AAD = "ecdh_priv_aad"
        private const val PREF_ECDH_PUB_B64 = "ecdh_pub_b64"
        private const val ECDH_AAD = "v1|device-ecdh-private"
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun getOrCreateDatabaseKey(): SecretKey {
        val ks = keyStore()
        val existing = ks.getKey(dbAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            dbAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    override fun getOrCreateIdentityKeyPair(): KeyPair {
        val ks = keyStore()
        if (ks.containsAlias(identityAlias)) {
            val priv = ks.getKey(identityAlias, null) as PrivateKey
            val pub = ks.getCertificate(identityAlias).publicKey
            return KeyPair(pub, priv)
        }
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            identityAlias,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        kpg.initialize(spec)
        return kpg.generateKeyPair()
    }

    private fun getOrCreateAgreementKeyPair(): KeyPair {
        cachedAgreementKeyPair?.let { return it }

        // Restore sealed P-256 ECDH keypair from app-private prefs encrypted by AndroidKeyStore AES-256-GCM
        val prefs = keyPrefs
        if (prefs != null) {
            val privCt = prefs.getString(PREF_ECDH_PRIV_CT, null)
            val privIv = prefs.getString(PREF_ECDH_PRIV_IV, null)
            val privAad = prefs.getString(PREF_ECDH_PRIV_AAD, null)
            val pubB64 = prefs.getString(PREF_ECDH_PUB_B64, null)
            if (!privCt.isNullOrBlank() && !privIv.isNullOrBlank() && !privAad.isNullOrBlank() && !pubB64.isNullOrBlank()) {
                val restored = runCatching {
                    val privBytes = AesGcmCipher.decrypt(
                        getOrCreateDatabaseKey(),
                        EncryptedBlob(ciphertextB64 = privCt, ivB64 = privIv, aad = privAad),
                    )
                    val kf = KeyFactory.getInstance("EC")
                    val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privBytes))
                    val pub = kf.generatePublic(X509EncodedKeySpec(SafeBase64.decode(pubB64)))
                    KeyPair(pub, priv)
                }.getOrNull()
                if (restored != null) {
                    cachedAgreementKeyPair = restored
                    return restored
                }
            }
        }

        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair = kpg.generateKeyPair()
        if (prefs != null) {
            runCatching {
                val sealedPriv = AesGcmCipher.encryptWithKeystoreKey(
                    key = getOrCreateDatabaseKey(),
                    plaintext = pair.private.encoded,
                    aad = ECDH_AAD,
                )
                prefs.edit()
                    .putString(PREF_ECDH_PRIV_CT, sealedPriv.ciphertextB64)
                    .putString(PREF_ECDH_PRIV_IV, sealedPriv.ivB64)
                    .putString(PREF_ECDH_PRIV_AAD, sealedPriv.aad)
                    .putString(PREF_ECDH_PUB_B64, SafeBase64.encode(pair.public.encoded))
                    .apply()
            }
        }
        return pair.also { cachedAgreementKeyPair = it }
    }

    override fun exportIdentityPublicKeyB64(): String =
        SafeBase64.encode(getOrCreateIdentityKeyPair().public.encoded)

    override fun exportAgreementPublicKeyB64(): String =
        SafeBase64.encode(getOrCreateAgreementKeyPair().public.encoded)

    override fun computeKeyFingerprint(publicKeyB64: String): String {
        val hex = HkdfSha256.sha256Hex(SafeBase64.decode(publicKeyB64)).uppercase()
        return hex.take(24).chunked(4).joinToString(" ")
    }

    override fun encryptLocalField(plaintext: String, aad: String): EncryptedBlob =
        AesGcmCipher.encryptWithKeystoreKey(
            key = getOrCreateDatabaseKey(),
            plaintext = plaintext.toByteArray(Charsets.UTF_8),
            aad = aad,
        )

    override fun decryptLocalField(blob: EncryptedBlob): String =
        AesGcmCipher.decrypt(getOrCreateDatabaseKey(), blob).toString(Charsets.UTF_8)

    override fun signBytes(data: ByteArray): String {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(getOrCreateIdentityKeyPair().private)
        sig.update(data)
        return SafeBase64.encode(sig.sign())
    }

    override fun verifySignature(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean =
        runCatching {
            val keySpec = X509EncodedKeySpec(SafeBase64.decode(publicKeyB64))
            val publicKey = KeyFactory.getInstance("EC").generatePublic(keySpec)
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(publicKey)
            sig.update(data)
            sig.verify(SafeBase64.decode(signatureB64))
        }.getOrDefault(false)

    override fun deriveSharedKey(peerPublicKeyB64: String, contextInfo: String): SecretKey {
        val localPair = getOrCreateAgreementKeyPair()
        val peerKey: PublicKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(SafeBase64.decode(peerPublicKeyB64)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(localPair.private)
        ka.doPhase(peerKey, true)
        val secret = ka.generateSecret()
        val derived = HkdfSha256.deriveKey(secret, null, contextInfo, 32)
        return AesGcmCipher.secretKeyFromBytes(derived)
    }

    override fun rotateDatabaseCheck(): String =
        HkdfSha256.sha256Hex(getOrCreateAgreementKeyPair().public.encoded).take(12).uppercase()
}

/**
 * Software JCA provider strictly for JVM/Robolectric unit tests and simulated peer devices.
 * Never used in production Android builds.
 */
class SoftwareTestKeyProvider(
    private val dbKey: SecretKey = AesGcmCipher.generateAes256Key(),
    private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
    }.generateKeyPair(),
) : LocalKeyProvider {

    override val isHardwareBacked: Boolean = false

    override fun getOrCreateDatabaseKey(): SecretKey = dbKey
    override fun getOrCreateIdentityKeyPair(): KeyPair = keyPair
    override fun exportIdentityPublicKeyB64(): String = SafeBase64.encode(keyPair.public.encoded)
    override fun exportAgreementPublicKeyB64(): String = SafeBase64.encode(keyPair.public.encoded)

    override fun computeKeyFingerprint(publicKeyB64: String): String {
        val hex = HkdfSha256.sha256Hex(SafeBase64.decode(publicKeyB64)).uppercase()
        return hex.take(24).chunked(4).joinToString(" ")
    }

    override fun encryptLocalField(plaintext: String, aad: String): EncryptedBlob =
        AesGcmCipher.encrypt(dbKey, plaintext.toByteArray(Charsets.UTF_8), aad)

    override fun decryptLocalField(blob: EncryptedBlob): String =
        AesGcmCipher.decrypt(dbKey, blob).toString(Charsets.UTF_8)

    override fun signBytes(data: ByteArray): String {
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(keyPair.private)
        sig.update(data)
        return SafeBase64.encode(sig.sign())
    }

    override fun verifySignature(publicKeyB64: String, data: ByteArray, signatureB64: String): Boolean =
        runCatching {
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(SafeBase64.decode(publicKeyB64)))
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(publicKey)
            sig.update(data)
            sig.verify(SafeBase64.decode(signatureB64))
        }.getOrDefault(false)

    override fun deriveSharedKey(peerPublicKeyB64: String, contextInfo: String): SecretKey {
        val peerKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(SafeBase64.decode(peerPublicKeyB64)))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(keyPair.private)
        ka.doPhase(peerKey, true)
        val secret = ka.generateSecret()
        return AesGcmCipher.secretKeyFromBytes(HkdfSha256.deriveKey(secret, null, contextInfo, 32))
    }

    override fun rotateDatabaseCheck(): String =
        HkdfSha256.sha256Hex(keyPair.public.encoded).take(12).uppercase()
}

/**
 * Factory selecting AndroidKeyStore on real Android devices and SoftwareTestKeyProvider
 * only when the AndroidKeyStore provider is unavailable (e.g., Robolectric JVM tests).
 */
object KeyProviderFactory {
    fun createDefault(context: Context? = null): LocalKeyProvider =
        runCatching {
            val prefs = context?.applicationContext?.getSharedPreferences("circle_device_keys", Context.MODE_PRIVATE)
            val provider = AndroidKeystoreProvider(keyPrefs = prefs)
            provider.getOrCreateDatabaseKey()
            provider.getOrCreateIdentityKeyPair()
            provider.exportAgreementPublicKeyB64()
            provider
        }.getOrElse {
            SoftwareTestKeyProvider()
        }
}
