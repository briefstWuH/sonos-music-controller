package de.sonosmusiccontroller.app.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import de.sonosmusiccontroller.app.data.api.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    val backendUrl: String = SecureCredentialStore.DEFAULT_TAILSCALE_URL,
    val apiToken: String = "",
    val selectedDeviceId: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
) {
    val isConfigured: Boolean
        get() = backendUrl.isNotBlank() && UrlUtils.isValidBackendUrl(backendUrl)
}

/**
 * Speichert das API-Token verschluesselt per Android Keystore AES-256-GCM.
 * Es wird bewusst kein veraltetes EncryptedSharedPreferences verwendet.
 */
class SecureCredentialStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _preferences = MutableStateFlow(loadPreferences())
    val preferences: StateFlow<AppPreferences> = _preferences.asStateFlow()

    fun current(): AppPreferences = _preferences.value

    fun updateBackendUrl(rawUrl: String) {
        val normalized = UrlUtils.normalizeBackendUrl(rawUrl)
        prefs.edit().putString(KEY_BACKEND_URL, normalized).apply()
        _preferences.value = _preferences.value.copy(backendUrl = normalized)
    }

    fun updateApiToken(token: String) {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_API_TOKEN_ENC).apply()
        } else {
            val encrypted = encrypt(cleaned)
            prefs.edit().putString(KEY_API_TOKEN_ENC, encrypted).apply()
        }
        _preferences.value = _preferences.value.copy(apiToken = cleaned)
    }

    fun updateConnection(rawUrl: String, token: String) {
        val normalized = UrlUtils.normalizeBackendUrl(rawUrl)
        val cleanedToken = token.trim()
        val editor = prefs.edit().putString(KEY_BACKEND_URL, normalized)
        if (cleanedToken.isEmpty()) {
            editor.remove(KEY_API_TOKEN_ENC)
        } else {
            editor.putString(KEY_API_TOKEN_ENC, encrypt(cleanedToken))
        }
        editor.apply()
        _preferences.value = _preferences.value.copy(
            backendUrl = normalized,
            apiToken = cleanedToken,
        )
    }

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

    private fun loadPreferences(): AppPreferences {
        val savedUrl = prefs.getString(KEY_BACKEND_URL, null)
            ?.takeIf { it.isNotBlank() }
            ?.let(UrlUtils::normalizeBackendUrl)
            ?: DEFAULT_TAILSCALE_URL
        val encryptedToken = prefs.getString(KEY_API_TOKEN_ENC, null)
        val token = if (!encryptedToken.isNullOrBlank()) decryptOrClear(encryptedToken) else ""
        val selectedDeviceId = prefs.getString(KEY_SELECTED_DEVICE_ID, "") ?: ""
        val themeMode = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        val dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, true)
        return AppPreferences(
            backendUrl = savedUrl,
            apiToken = token,
            selectedDeviceId = selectedDeviceId,
            themeMode = themeMode,
            dynamicColor = dynamicColor,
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

    private fun decryptOrClear(payload: String): String {
        return try {
            val parts = payload.split(":")
            if (parts.size != 2) throw IllegalArgumentException("Ungueltiges Token-Format")
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(KEY_API_TOKEN_ENC).apply()
            ""
        }
    }

    companion object {
        const val DEFAULT_TAILSCALE_URL = "https://mein-host.ts.net:8448"
        const val DEFAULT_LAN_URL = "http://192.168.1.100:8780"

        private const val PREFS_NAME = "sonos_controller_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sonos_controller_api_token_key_v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_API_TOKEN_ENC = "api_token_gcm"
        private const val KEY_SELECTED_DEVICE_ID = "selected_device_id"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    }
}
