package de.sonosmusiccontroller.app.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import de.sonosmusiccontroller.app.data.api.NetworkClientFactory
import de.sonosmusiccontroller.app.data.direct.AmazonTokenStore
import de.sonosmusiccontroller.app.data.model.AmazonTokenPair
import de.sonosmusiccontroller.app.data.model.PendingAmazonLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

data class AppPreferences(
    val selectedDeviceId: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val amazonBannerDismissed: Boolean = false,
    val autoPauseOnCall: Boolean = false,
    val resumeAfterCall: Boolean = true,
)

/**
 * Speichert Amazon-Music-Tokens und offene AppLink-Verknuepfungsdaten verschluesselt
 * per Android Keystore AES-256-GCM (ohne veraltetes EncryptedSharedPreferences).
 */
class SecureCredentialStore(
    context: Context,
    private val json: Json = NetworkClientFactory.json,
) : AmazonTokenStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    fun current(): AppPreferences = _preferences.value

    fun updateSelectedDeviceId(deviceId: String) {
        prefs.edit().putString(KEY_SELECTED_DEVICE_ID, deviceId).apply()
        _preferences.value = _preferences.value.copy(selectedDeviceId = deviceId)
    }

    fun updateThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _preferences.value = _preferences.value.copy(themeMode = mode)
    }

    fun updateDynamicColor(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
        _preferences.value = _preferences.value.copy(dynamicColor = enabled)
    }

    fun updateAmazonBannerDismissed(dismissed: Boolean) {
        prefs.edit().putBoolean(KEY_AMAZON_BANNER_DISMISSED, dismissed).apply()
        _preferences.value = _preferences.value.copy(amazonBannerDismissed = dismissed)
    }

    fun updateAutoPauseOnCall(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PAUSE_ON_CALL, enabled).apply()
        _preferences.value = _preferences.value.copy(autoPauseOnCall = enabled)
    }

    fun updateResumeAfterCall(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RESUME_AFTER_CALL, enabled).apply()
        _preferences.value = _preferences.value.copy(resumeAfterCall = enabled)
    }

    override fun loadTokens(): AmazonTokenPair? {
        val raw = prefs.getString(KEY_AMAZON_TOKENS_ENC, null) ?: return null
        val decrypted = decryptOrClear(raw, KEY_AMAZON_TOKENS_ENC) ?: return null
        return runCatching {
            json.decodeFromString(AmazonTokenPair.serializer(), decrypted)
        }.getOrNull()
    }

    override fun saveTokens(tokens: AmazonTokenPair) {
        val encoded = json.encodeToString(AmazonTokenPair.serializer(), tokens)
        prefs.edit().putString(KEY_AMAZON_TOKENS_ENC, encrypt(encoded)).apply()
    }

    override fun clearTokens() {
        prefs.edit()
            .remove(KEY_AMAZON_TOKENS_ENC)
            .putBoolean(KEY_AMAZON_BANNER_DISMISSED, false)
            .apply()
        _preferences.value = _preferences.value.copy(amazonBannerDismissed = false)
    }

    override fun loadPendingLink(): PendingAmazonLink? {
        val raw = prefs.getString(KEY_AMAZON_PENDING_ENC, null) ?: return null
        val decrypted = decryptOrClear(raw, KEY_AMAZON_PENDING_ENC) ?: return null
        return runCatching {
            json.decodeFromString(PendingAmazonLink.serializer(), decrypted)
        }.getOrNull()
    }

    override fun savePendingLink(link: PendingAmazonLink) {
        val encoded = json.encodeToString(PendingAmazonLink.serializer(), link)
        prefs.edit().putString(KEY_AMAZON_PENDING_ENC, encrypt(encoded)).apply()
    }

    override fun clearPendingLink() {
        prefs.edit().remove(KEY_AMAZON_PENDING_ENC).apply()
    }

    private fun loadPreferences(): AppPreferences {
        val selectedDeviceId = prefs.getString(KEY_SELECTED_DEVICE_ID, "") ?: ""
        val themeMode = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        val dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, true)
        val amazonBannerDismissed = prefs.getBoolean(KEY_AMAZON_BANNER_DISMISSED, false)
        val autoPauseOnCall = prefs.getBoolean(KEY_AUTO_PAUSE_ON_CALL, false)
        val resumeAfterCall = prefs.getBoolean(KEY_RESUME_AFTER_CALL, true)
        return AppPreferences(
            selectedDeviceId = selectedDeviceId,
            themeMode = themeMode,
            dynamicColor = dynamicColor,
            amazonBannerDismissed = amazonBannerDismissed,
            autoPauseOnCall = autoPauseOnCall,
            resumeAfterCall = resumeAfterCall,
        )
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "$ivB64:$ctB64"
    }

    private fun decryptOrClear(payload: String, prefKey: String): String? {
        return try {
            val parts = payload.split(":")
            if (parts.size != 2) throw IllegalArgumentException("Ungültiges Format")
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(prefKey).apply()
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "sonos_controller_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sonos_controller_amazon_key_v2"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val KEY_AMAZON_TOKENS_ENC = "amazon_tokens_gcm"
        private const val KEY_AMAZON_PENDING_ENC = "amazon_pending_gcm"
        private const val KEY_SELECTED_DEVICE_ID = "selected_device_id"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
        private const val KEY_AMAZON_BANNER_DISMISSED = "amazon_banner_dismissed"
        private const val KEY_AUTO_PAUSE_ON_CALL = "auto_pause_on_call"
        private const val KEY_RESUME_AFTER_CALL = "resume_after_call"
    }
}
