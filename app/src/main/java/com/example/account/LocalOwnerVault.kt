package com.example.account

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Device-local owner settings stored encrypted inside [LocalOwnerVault].
 * Strictly scoped to this device — NEVER grants access to other users' Firebase data.
 */
data class LocalOwnerSettings(
    val diagnosticsHudEnabled: Boolean = false,
    val experimentalOmrControlsEnabled: Boolean = false,
    val localFeatureSandboxEnabled: Boolean = false,
    val privateNote: String = ""
)

sealed class LocalVaultUnlockResult {
    data class Success(val settings: LocalOwnerSettings) : LocalVaultUnlockResult()
    data class InvalidPin(val remainingAttempts: Int) : LocalVaultUnlockResult()
    data class LockedOut(val retryAfterSeconds: Long) : LocalVaultUnlockResult()
    data object NotConfigured : LocalVaultUnlockResult()
    data class Error(val message: String) : LocalVaultUnlockResult()
}

/**
 * Pure-Kotlin salted PBKDF2-HMAC-SHA256 hasher & constant-time verifier.
 * Zero hardcoded PINs or passwords anywhere in source code.
 */
object LocalPinHasher {
    const val MIN_PIN_LENGTH = 6
    const val MAX_PIN_LENGTH = 32
    const val ITERATIONS = 120_000
    const val KEY_LENGTH_BITS = 256
    const val MAX_FAILED_ATTEMPTS = 5
    const val BASE_LOCKOUT_MS = 60_000L

    private val random = SecureRandom()

    fun validateNewPin(pin: String): String? = when {
        pin.length < MIN_PIN_LENGTH -> "PIN must be at least $MIN_PIN_LENGTH characters."
        pin.length > MAX_PIN_LENGTH -> "PIN must be at most $MAX_PIN_LENGTH characters."
        else -> null
    }

    fun generateSalt(bytes: Int = 16): ByteArray = ByteArray(bytes).also { random.nextBytes(it) }

    fun hashPin(pin: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun verifyPin(pin: CharArray, salt: ByteArray, expectedHash: ByteArray, iterations: Int = ITERATIONS): Boolean {
        val candidate = hashPin(pin, salt, iterations)
        return try {
            MessageDigest.isEqual(candidate, expectedHash)
        } finally {
            candidate.fill(0)
        }
    }

    fun computeLockoutMs(failedAttempts: Int): Long {
        if (failedAttempts < MAX_FAILED_ATTEMPTS) return 0L
        val tier = ((failedAttempts - MAX_FAILED_ATTEMPTS) / MAX_FAILED_ATTEMPTS).coerceAtLeast(0).coerceAtMost(4)
        return BASE_LOCKOUT_MS * (1L shl tier)
    }
}

/**
 * Hardware-backed Android Keystore (AES-256-GCM) vault for Device-Local Owner Mode.
 *
 * Security boundaries:
 * - Zero hardcoded credentials; owner chooses their own PIN on first setup.
 * - PIN is stored only as salted PBKDF2-HMAC-SHA256 hash inside Keystore-encrypted blob.
 * - Optional OS screen-lock/biometric unlock via [KeyguardManager.createConfirmDeviceCredentialIntent].
 * - Brute-force lockout after 5 wrong PIN attempts (exponential cooldown).
 * - Strictly device-local: never writes roles or tiers to Firebase Firestore.
 */
class LocalOwnerVault(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager

    fun isConfigured(): Boolean = prefs.contains(KEY_BLOB)

    fun isDeviceScreenLockAvailable(): Boolean = keyguardManager?.isDeviceSecure == true

    @Suppress("DEPRECATION")
    fun createDeviceCredentialIntent(): Intent? {
        if (!isDeviceScreenLockAvailable()) return null
        return keyguardManager?.createConfirmDeviceCredentialIntent(
            "Unlock Local Owner Vault",
            "Verify your device lock screen or biometric to access local owner settings."
        )
    }

    fun setupPin(newPin: String): Result<LocalOwnerSettings> {
        val validationError = LocalPinHasher.validateNewPin(newPin)
        if (validationError != null) return Result.failure(IllegalArgumentException(validationError))
        return runCatching {
            val salt = LocalPinHasher.generateSalt()
            val hash = LocalPinHasher.hashPin(newPin.toCharArray(), salt)
            val initialSettings = LocalOwnerSettings()
            val record = VaultRecord(
                saltB64 = b64Encode(salt),
                hashB64 = b64Encode(hash),
                iterations = LocalPinHasher.ITERATIONS,
                failedAttempts = 0,
                lockedUntilMs = 0L,
                settings = initialSettings
            )
            saveRecord(record)
            hash.fill(0)
            initialSettings
        }
    }

    fun unlockWithPin(pin: String, nowMs: Long = System.currentTimeMillis()): LocalVaultUnlockResult {
        if (!isConfigured()) return LocalVaultUnlockResult.NotConfigured
        val record = loadRecord() ?: return LocalVaultUnlockResult.Error("Encrypted vault could not be read. Reset vault to set up again.")
        if (record.lockedUntilMs > nowMs) {
            val waitSec = ((record.lockedUntilMs - nowMs + 999L) / 1000L).coerceAtLeast(1L)
            return LocalVaultUnlockResult.LockedOut(waitSec)
        }
        val salt = b64Decode(record.saltB64)
        val expected = b64Decode(record.hashB64)
        val ok = LocalPinHasher.verifyPin(pin.toCharArray(), salt, expected, record.iterations)
        return if (ok) {
            saveRecord(record.copy(failedAttempts = 0, lockedUntilMs = 0L))
            LocalVaultUnlockResult.Success(record.settings)
        } else {
            val nextAttempts = record.failedAttempts + 1
            val lockoutMs = LocalPinHasher.computeLockoutMs(nextAttempts)
            val lockedUntil = if (lockoutMs > 0L) nowMs + lockoutMs else 0L
            saveRecord(record.copy(failedAttempts = nextAttempts, lockedUntilMs = lockedUntil))
            if (lockoutMs > 0L) {
                LocalVaultUnlockResult.LockedOut(lockoutMs / 1000L)
            } else {
                LocalVaultUnlockResult.InvalidPin((LocalPinHasher.MAX_FAILED_ATTEMPTS - nextAttempts).coerceAtLeast(0))
            }
        }
    }

    /**
     * Called strictly after Android OS confirms real device biometric / screen lock credential.
     */
    fun unlockAfterOsCredential(): LocalVaultUnlockResult {
        if (!isConfigured()) return LocalVaultUnlockResult.NotConfigured
        val record = loadRecord() ?: return LocalVaultUnlockResult.Error("Encrypted vault could not be read.")
        saveRecord(record.copy(failedAttempts = 0, lockedUntilMs = 0L))
        return LocalVaultUnlockResult.Success(record.settings)
    }

    fun updateSettings(settings: LocalOwnerSettings): Result<Unit> = runCatching {
        val current = loadRecord() ?: error("Vault not initialized.")
        saveRecord(current.copy(settings = settings))
    }

    fun changePin(currentPin: String, newPin: String): Result<Unit> {
        val validationError = LocalPinHasher.validateNewPin(newPin)
        if (validationError != null) return Result.failure(IllegalArgumentException(validationError))
        return when (val verify = unlockWithPin(currentPin)) {
            is LocalVaultUnlockResult.Success -> runCatching {
                val salt = LocalPinHasher.generateSalt()
                val hash = LocalPinHasher.hashPin(newPin.toCharArray(), salt)
                saveRecord(
                    VaultRecord(
                        saltB64 = b64Encode(salt),
                        hashB64 = b64Encode(hash),
                        iterations = LocalPinHasher.ITERATIONS,
                        failedAttempts = 0,
                        lockedUntilMs = 0L,
                        settings = verify.settings
                    )
                )
                hash.fill(0)
            }
            is LocalVaultUnlockResult.InvalidPin -> Result.failure(IllegalArgumentException("Current PIN is incorrect (${verify.remainingAttempts} tries left)."))
            is LocalVaultUnlockResult.LockedOut -> Result.failure(IllegalStateException("Too many attempts. Try again in ${verify.retryAfterSeconds}s."))
            LocalVaultUnlockResult.NotConfigured -> Result.failure(IllegalStateException("Vault is not configured."))
            is LocalVaultUnlockResult.Error -> Result.failure(IllegalStateException(verify.message))
        }
    }

    fun wipeVault() {
        prefs.edit().remove(KEY_BLOB).apply()
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun saveRecord(record: VaultRecord) {
        val json = JSONObject().apply {
            put("salt", record.saltB64)
            put("hash", record.hashB64)
            put("iter", record.iterations)
            put("fails", record.failedAttempts)
            put("lockUntil", record.lockedUntilMs)
            put("diag", record.settings.diagnosticsHudEnabled)
            put("omrExp", record.settings.experimentalOmrControlsEnabled)
            put("sandbox", record.settings.localFeatureSandboxEnabled)
            put("note", record.settings.privateNote.take(500))
        }.toString().toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = try {
            cipher.doFinal(json)
        } finally {
            json.fill(0)
        }
        val blob = "${b64Encode(iv)}:${b64Encode(ct)}"
        prefs.edit().putString(KEY_BLOB, blob).apply()
    }

    private fun loadRecord(): VaultRecord? = runCatching {
        val blob = prefs.getString(KEY_BLOB, null) ?: return null
        val parts = blob.split(":", limit = 2)
        if (parts.size != 2) return null
        val iv = b64Decode(parts[0])
        val ct = b64Decode(parts[1])
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val plain = String(cipher.doFinal(ct), Charsets.UTF_8)
        val obj = JSONObject(plain)
        VaultRecord(
            saltB64 = obj.getString("salt"),
            hashB64 = obj.getString("hash"),
            iterations = obj.optInt("iter", LocalPinHasher.ITERATIONS),
            failedAttempts = obj.optInt("fails", 0),
            lockedUntilMs = obj.optLong("lockUntil", 0L),
            settings = LocalOwnerSettings(
                diagnosticsHudEnabled = obj.optBoolean("diag", false),
                experimentalOmrControlsEnabled = obj.optBoolean("omrExp", false),
                localFeatureSandboxEnabled = obj.optBoolean("sandbox", false),
                privateNote = obj.optString("note", "")
            )
        )
    }.getOrNull()

    private fun b64Encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun b64Decode(str: String): ByteArray = Base64.decode(str, Base64.NO_WRAP)

    private data class VaultRecord(
        val saltB64: String,
        val hashB64: String,
        val iterations: Int,
        val failedAttempts: Int,
        val lockedUntilMs: Long,
        val settings: LocalOwnerSettings
    )

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "piano_studio_local_owner_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "piano_studio_local_owner_vault"
        private const val KEY_BLOB = "vault_blob_v1"
    }
}
