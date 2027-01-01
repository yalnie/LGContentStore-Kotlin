package com.webos.app.discovery.data.drm

import android.content.Context
import android.util.Base64
import org.json.JSONObject

/**
 * Persistent CEK cache (CID -> 32-byte key||iv) stored in app SharedPreferences.
 */
class CekStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("webos_drm_prefs", Context.MODE_PRIVATE)

    @Synchronized
    fun getAll(): Map<String, ByteArray> {
        val raw = prefs.getString(KEY_CEKS, "{}") ?: "{}"
        val out = LinkedHashMap<String, ByteArray>()
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val cid = keys.next()
                val b64 = obj.optString(cid, "")
                if (b64.isNotBlank()) {
                    val bytes = Base64.decode(b64, Base64.NO_WRAP)
                    if (bytes.size == 32) out[cid] = bytes
                }
            }
        }
        return out
    }

    @Synchronized
    fun putAll(newEntries: Map<String, ByteArray>) {
        val merged = LinkedHashMap(getAll())
        for ((cid, cek) in newEntries) {
            if (cek.size == 32) merged[cid] = cek
        }
        val obj = JSONObject()
        for ((cid, cek) in merged) {
            obj.put(cid, Base64.encodeToString(cek, Base64.NO_WRAP))
        }
        prefs.edit().putString(KEY_CEKS, obj.toString()).apply()
    }

    var deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_DEVICE_ID, value).apply()
        }

    companion object {
        private const val KEY_CEKS = "ceks_json"
        private const val KEY_DEVICE_ID = "device_id"
    }
}
