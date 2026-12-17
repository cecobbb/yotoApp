package com.yotomaker.app.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Abstraction over key-value settings persistence so [AppSettingsStore] stays pure-JVM testable.
 */
interface SettingsStorage {
    fun getString(key: String, defaultValue: String = ""): String
    fun putString(key: String, value: String)
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
}

/**
 * [EncryptedSharedPreferences]-backed [SettingsStorage] using an AES-256-GCM [MasterKey].
 */
class EncryptedSettingsStorage(
    context: Context,
    prefsFileName: String = PREFS_FILE_NAME,
) : SettingsStorage {

    private val prefs: SharedPreferences = createEncryptedSharedPreferences(context, prefsFileName)

    override fun getString(key: String, defaultValue: String): String =
        prefs.getString(key, defaultValue) ?: defaultValue

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    companion object {
        const val PREFS_FILE_NAME = "yoto_maker_encrypted_settings"

        internal fun createEncryptedSharedPreferences(
            context: Context,
            fileName: String,
        ): SharedPreferences {
            val appContext = context.applicationContext ?: context
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appContext,
                fileName,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}

/**
 * Encrypted application settings for Yoto Developer API `client_id` and experimental stream flags.
 */
class AppSettingsStore(
    private val storage: SettingsStorage,
) {
    constructor(context: Context) : this(EncryptedSettingsStorage(context))

    private val _clientId = MutableStateFlow(storage.getString(KEY_CLIENT_ID).trim())
    val clientId: StateFlow<String> = _clientId.asStateFlow()

    private val _experimentalHttpRadioEnabled = MutableStateFlow(
        storage.getBoolean(KEY_EXPERIMENTAL_HTTP_RADIO, false),
    )
    val experimentalHttpRadioEnabled: StateFlow<Boolean> = _experimentalHttpRadioEnabled.asStateFlow()

    fun getClientId(): String = _clientId.value

    fun setClientId(id: String) {
        val normalized = id.trim()
        storage.putString(KEY_CLIENT_ID, normalized)
        _clientId.value = normalized
    }

    fun isExperimentalHttpRadioEnabled(): Boolean = _experimentalHttpRadioEnabled.value

    fun setExperimentalHttpRadioEnabled(enabled: Boolean) {
        storage.putBoolean(KEY_EXPERIMENTAL_HTTP_RADIO, enabled)
        _experimentalHttpRadioEnabled.value = enabled
    }

    companion object {
        private const val KEY_CLIENT_ID = "yoto_client_id"
        private const val KEY_EXPERIMENTAL_HTTP_RADIO = "experimental_http_radio"
    }
}
