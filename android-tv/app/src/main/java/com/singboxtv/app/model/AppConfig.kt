package com.singboxtv.app.model

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.lang.ref.WeakReference

private const val PREFS_FILE_NAME = "singbox_tv_prefs"

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = PREFS_FILE_NAME)

object AppConfig {
    // Keys
    private val SERVICE_RUNNING = booleanPreferencesKey("service_running")
    private val LIST_URL = stringPreferencesKey("list_url")
    private val UPDATE_INTERVAL_MS = longPreferencesKey("update_interval_ms")
    private val WARP_PRIVATE_KEY = stringPreferencesKey("warp_private_key")
    private val WARP_PUBLIC_KEY = stringPreferencesKey("warp_public_key")
    private val WARP_SERVER_PUBLIC_KEY = stringPreferencesKey("warp_server_public_key")
    private val WARP_SERVER_ENDPOINT = stringPreferencesKey("warp_server_endpoint")
    private val WARP_SERVER_PORT = longPreferencesKey("warp_server_port")
    private val WARP_LICENSE = stringPreferencesKey("warp_license")
    private val WARP_TOKEN = stringPreferencesKey("warp_token")
    private val WARP_ADDRESS_V4 = stringPreferencesKey("warp_address_v4")
    private val WARP_ADDRESS_V6 = stringPreferencesKey("warp_address_v6")
    private val SINGBOX_BINARY_VERSION = stringPreferencesKey("singbox_binary_version")

    // Default update interval: 1 hour
    const val DEFAULT_UPDATE_INTERVAL_MS: Long = 60L * 60L * 1000L

    // Sing-box binary name (assets -> files dir)
    const val SINGBOX_BINARY_NAME = "singbox"
    const val CONFIG_FILE_NAME = "config.json"
    const val RULESET_FILE_NAME = "warp-list.json"

    @Volatile private var dataStore: DataStore<Preferences>? = null
    @Volatile private var contextRef: WeakReference<Context>? = null

    val context: Context?
        get() = contextRef?.get()

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        if (dataStore == null) {
            dataStore = appContext.appDataStore
        }
        contextRef = WeakReference(appContext)
    }

    val instance: DataStore<Preferences>
        get() = dataStore ?: error("AppConfig not initialized. Call AppConfig.initialize(context) first.")

    private val _serviceRunning = MutableStateFlow(false)

    fun isServiceRunning(): Boolean = _serviceRunning.value

    fun serviceRunningFlow(): Flow<Boolean> =
        instance.data.map { it[SERVICE_RUNNING] == true }

    suspend fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
        instance.edit { prefs ->
            prefs[SERVICE_RUNNING] = running
        }
    }

    private fun <T> getPreference(key: Preferences.Key<T>, defaultValue: T): T =
        runBlocking { instance.data.first()[key] ?: defaultValue }

    private fun <T> setPreference(key: Preferences.Key<T>, value: T) {
        runBlocking {
            instance.edit { prefs ->
                prefs[key] = value
            }
        }
    }

    // --- list url ---
    var listUrl: String
        get() = getPreference(LIST_URL, "")
        set(value) = setPreference(LIST_URL, value)

    // --- update interval ---
    var updateIntervalMs: Long
        get() = getPreference(UPDATE_INTERVAL_MS, DEFAULT_UPDATE_INTERVAL_MS)
        set(value) = setPreference(UPDATE_INTERVAL_MS, value)

    // --- warp keys ---
    var warpPrivateKey: String
        get() = getPreference(WARP_PRIVATE_KEY, "")
        set(value) = setPreference(WARP_PRIVATE_KEY, value)

    var warpPublicKey: String
        get() = getPreference(WARP_PUBLIC_KEY, "")
        set(value) = setPreference(WARP_PUBLIC_KEY, value)

    var warpServerPublicKey: String
        get() = getPreference(WARP_SERVER_PUBLIC_KEY, "")
        set(value) = setPreference(WARP_SERVER_PUBLIC_KEY, value)

    var warpServerEndpoint: String
        get() = getPreference(WARP_SERVER_ENDPOINT, "")
        set(value) = setPreference(WARP_SERVER_ENDPOINT, value)

    var warpServerPort: Long
        get() = getPreference(WARP_SERVER_PORT, 2408L)
        set(value) = setPreference(WARP_SERVER_PORT, value)

    var warpLicense: String
        get() = getPreference(WARP_LICENSE, "")
        set(value) = setPreference(WARP_LICENSE, value)

    var warpToken: String
        get() = getPreference(WARP_TOKEN, "")
        set(value) = setPreference(WARP_TOKEN, value)

    // Локальные адреса интерфейса WARP из ответа регистрации
    // (config.interface.addresses.v4/v6) — нужны полю "address" WireGuard-endpoint.
    var warpAddressV4: String
        get() = getPreference(WARP_ADDRESS_V4, "")
        set(value) = setPreference(WARP_ADDRESS_V4, value)

    var warpAddressV6: String
        get() = getPreference(WARP_ADDRESS_V6, "")
        set(value) = setPreference(WARP_ADDRESS_V6, value)

    /** Версия извлечённого бинарника sing-box; при смене — переизвлечь из assets. */
    var singboxBinaryVersion: String
        get() = getPreference(SINGBOX_BINARY_VERSION, "")
        set(value) = setPreference(SINGBOX_BINARY_VERSION, value)

    fun warpRegistered(): Boolean =
        warpPrivateKey.isNotEmpty() && warpServerPublicKey.isNotEmpty()
}