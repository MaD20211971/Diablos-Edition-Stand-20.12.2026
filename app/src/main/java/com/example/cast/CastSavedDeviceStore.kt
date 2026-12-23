package com.example.cast

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Persistent storage for user-added / favorite manual Cast devices shared across all 3 app modules.
 */
object CastSavedDeviceStore {

    private const val PREFS_NAME = "diablos_universal_cast_devices"
    private const val KEY_DEVICES = "saved_manual_devices_v2"
    private const val LEGACY_IPTV_PREFS = "mad_iptv_universal_cast_prefs"
    private const val LEGACY_IPTV_KEY = "manual_cast_devices_v1"

    fun loadDevices(context: Context): List<CastDevice> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DEVICES, null)
        if (!raw.isNullOrBlank()) {
            return parseJsonList(raw)
        }
        // One-time seamless migration from legacy IPTV manual cast store if present
        val legacyPrefs = context.applicationContext.getSharedPreferences(LEGACY_IPTV_PREFS, Context.MODE_PRIVATE)
        val legacyRaw = legacyPrefs.getString(LEGACY_IPTV_KEY, null)
        if (!legacyRaw.isNullOrBlank()) {
            val migrated = parseJsonList(legacyRaw)
            if (migrated.isNotEmpty()) {
                saveDevices(context, migrated)
                return migrated
            }
        }
        return emptyList()
    }

    fun upsertDevice(context: Context, device: CastDevice): List<CastDevice> {
        val current = loadDevices(context).toMutableList()
        val normalized = device.copy(
            isManual = true,
            authHeader = device.authHeader ?: buildBasicAuthHeader(device.username, device.password)
        )
        val existingIdx = current.indexOfFirst {
            it.id == normalized.id ||
                (it.protocol == normalized.protocol &&
                    it.host.equals(normalized.host, ignoreCase = true) &&
                    it.port == normalized.port)
        }
        if (existingIdx >= 0) {
            current[existingIdx] = normalized
        } else {
            current.add(0, normalized)
        }
        val capped = current.take(24)
        saveDevices(context, capped)
        return capped
    }

    fun deleteDevice(context: Context, deviceId: String): List<CastDevice> {
        val updated = loadDevices(context).filterNot { it.id == deviceId }
        saveDevices(context, updated)
        return updated
    }

    internal fun buildBasicAuthHeader(username: String, password: String): String? {
        if (username.isBlank() && password.isBlank()) return null
        val raw = "$username:$password".toByteArray(StandardCharsets.UTF_8)
        val encoded = runCatching {
            Base64.encodeToString(raw, Base64.NO_WRAP)
        }.getOrElse {
            java.util.Base64.getEncoder().encodeToString(raw)
        }
        return "Basic $encoded"
    }

    private fun saveDevices(context: Context, list: List<CastDevice>) {
        val arr = JSONArray()
        for (d in list) {
            arr.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("name", d.name)
                    put("protocol", d.protocol.name)
                    put("host", d.host)
                    put("port", d.port)
                    put("modelName", d.modelName)
                    put("manufacturer", d.manufacturer)
                    put("controlUrl", d.controlUrl.orEmpty())
                    put("renderingControlUrl", d.renderingControlUrl.orEmpty())
                    put("avTransportServiceType", d.avTransportServiceType)
                    put("renderingControlServiceType", d.renderingControlServiceType)
                    put("dlnaProfile", d.dlnaProfile.name)
                    put("username", d.username)
                    put("password", d.password)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEVICES, arr.toString())
            .apply()
    }

    private fun parseJsonList(raw: String): List<CastDevice> {
        val out = mutableListOf<CastDevice>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val protocol = runCatching {
                    CastProtocol.valueOf(obj.optString("protocol"))
                }.getOrNull() ?: continue
                val host = obj.optString("host").trim()
                if (host.isBlank()) continue
                val port = obj.optInt("port", protocol.defaultPort).takeIf { it in 1..65535 } ?: protocol.defaultPort
                val username = obj.optString("username", "")
                val password = obj.optString("password", "")
                val profile = runCatching {
                    DlnaDeviceProfile.valueOf(obj.optString("dlnaProfile"))
                }.getOrElse { DlnaDeviceProfile.GENERIC }
                out += CastDevice(
                    id = obj.optString("id").ifBlank {
                        "manual_${protocol.name.lowercase(Locale.US)}_${host}_$port"
                    },
                    name = obj.optString("name").ifBlank { "${protocol.displayName} ($host)" },
                    protocol = protocol,
                    host = host,
                    port = port,
                    modelName = obj.optString("modelName", ""),
                    manufacturer = obj.optString("manufacturer", ""),
                    controlUrl = obj.optString("controlUrl", "").takeIf { it.isNotBlank() },
                    renderingControlUrl = obj.optString("renderingControlUrl", "").takeIf { it.isNotBlank() },
                    avTransportServiceType = obj.optString("avTransportServiceType")
                        .ifBlank { "urn:schemas-upnp-org:service:AVTransport:1" },
                    renderingControlServiceType = obj.optString("renderingControlServiceType")
                        .ifBlank { "urn:schemas-upnp-org:service:RenderingControl:1" },
                    dlnaProfile = profile,
                    username = username,
                    password = password,
                    authHeader = buildBasicAuthHeader(username, password),
                    isManual = true
                )
            }
        }
        return out
    }
}
