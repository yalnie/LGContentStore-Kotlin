package com.webos.app.discovery.data.drm

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.math.BigInteger
import java.net.URLEncoder
import java.security.SecureRandom

/**
 * Pure Kotlin implementation of the LG Right Object (RO) exchange
 * (issue-license flow) used to obtain CEKs for NCG-protected packages.
 *
 * It uses the user's imported SDX device headers (device.json) plus the
 * device identifier from the TV /proc/cmdline (ethaddr).
 */
class RoClient(private val http: OkHttpClient) {

    class RoException(message: String, val httpStatus: Int? = null) : Exception(message)

    data class ApplicenseInfo(val sid: String, val roUrl: String)
    data class License(val cid: String, val cekBase64: String, val cek: ByteArray)

    fun fetchApplicense(
        host: String,
        appId: String,
        version: String?,
        headers: Map<String, String>
    ): ApplicenseInfo {
        val cleanHost = host.removePrefix("https://").removePrefix("http://")
            .trim().trimEnd('/')
        val app = URLEncoder.encode(appId, "UTF-8")
        val verPart = if (!version.isNullOrBlank())
            "&version=${URLEncoder.encode(version, "UTF-8")}" else ""
        // Older firmware: /rest/appstore/v6.0/... with dev_usb_flag=N.
        // Newer firmware: /apps/10.0.0/... with dev_usb_flag=0.
        val urls = listOf(
            "https://$cleanHost/rest/appstore/v6.0/applicense/applicenseurl?app_id=$app&dev_usb_flag=N",
            "https://$cleanHost/apps/10.0.0/applicense/applicenseurl?app_id=$app&dev_usb_flag=0$verPart"
        )
        var lastError: RoException? = null
        for (url in urls) {
            try {
                val builder = Request.Builder().url(url).get()
                applyHeaders(builder, headers)
                http.newCall(builder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw RoException(
                            "applicense HTTP ${resp.code}: ${body.take(300)}", resp.code
                        )
                    }
                    val json = JSONObject(body)
                    val secure = json.optJSONObject("secureURL")
                        ?: throw RoException("applicense missing secureURL: ${body.take(300)}")
                    val sid = secure.optString("RightSessionID").trim()
                    val roUrl = secure.optString("RightObjectURL").trim()
                    if (sid.isEmpty() || roUrl.isEmpty()) {
                        throw RoException("applicense missing sid/roUrl: ${body.take(300)}")
                    }
                    return ApplicenseInfo(sid, roUrl)
                }
            } catch (e: RoException) {
                lastError = e
                if (e.httpStatus == 400 || e.httpStatus == 401) throw e
            }
        }
        throw lastError ?: RoException("applicense request failed")
    }

    fun exchange(
        roUrl: String,
        sid: String,
        deviceId: String,
        headers: Map<String, String>
    ): List<License> {
        val secretDeviceId = Base64.encodeToString(
            NcgV2.sha1(deviceId.toByteArray(Charsets.ISO_8859_1)), Base64.NO_WRAP
        )
        val p = BigInteger("D1609DEB7189B744D4BC272550CBF5BF", 16)
        val g = BigInteger("5")
        val random = SecureRandom()
        var priv: BigInteger
        var aHex: String
        do {
            val rb = ByteArray(16)
            random.nextBytes(rb)
            priv = BigInteger(1, rb).mod(p.subtract(BigInteger("3")))
                .add(BigInteger("2"))
            aHex = g.modPow(priv, p).toString(16).uppercase()
        } while (aHex.length != 32)

        val pHex = p.toString(16).uppercase()
        val hmacSource = "sid=$sid&deviceid=$secretDeviceId&devicemodel=webostv" +
            "&p=$pHex&g=5&A=$aHex"
        val hmac = Base64.encodeToString(
            NcgV2.ctrXor(
                NcgV2.sha1(hmacSource.toByteArray(Charsets.ISO_8859_1)),
                HMAC_KEY,
                HMAC_IV
            ),
            Base64.NO_WRAP
        )
        val body = "mode=issuelicense4pre&sid=$sid" +
            "&deviceid=${urlEncode(secretDeviceId)}" +
            "&devicemodel=${urlEncode("webostv")}" +
            "&p=$pHex&g=5&A=$aHex" +
            "&hmac=${urlEncode(hmac)}"

        val builder = Request.Builder()
            .url(roUrl)
            .post(body.toByteArray(Charsets.UTF_8)
                .toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
        applyHeaders(builder, headers)
        val responseText: String
        http.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw RoException("RO POST HTTP ${resp.code}: ${text.take(300)}", resp.code)
            }
            responseText = text
        }
        return parseResponse(responseText, priv, p)
    }

    private fun applyHeaders(builder: Request.Builder, headers: Map<String, String>) {
        for ((key, value) in headers) {
            if (key.isBlank()) continue
            if (key.equals("HOST", true) || key.equals("Host", true)) continue
            if (key.equals("Content-Length", true) ||
                key.equals("Content-Type", true) ||
                key.equals("Connection", true)
            ) continue
            runCatching { builder.header(key, value) }
        }
    }

    private fun parseResponse(response: String, priv: BigInteger, p: BigInteger): List<License> {
        val respDataTag = "<responsedata>"
        val tagIdx = response.indexOf(respDataTag)
        if (tagIdx < 0) {
            // Plain XML response (no DH wrapper)
            val licenses = parseLicenseXml(response)
            if (licenses.isEmpty()) {
                throw RoException("RO response has no cid/cek: ${response.take(300)}")
            }
            return licenses
        }

        val contentStart = tagIdx + respDataTag.length
        val hmacMarker = response.indexOf(";hmac=", contentStart)
        if (hmacMarker < 0) throw RoException("RO response missing ;hmac=")
        val hashInput = response.substring(contentStart, hmacMarker)

        val gmtMarker = response.indexOf(">gmt=", (contentStart - 1).coerceAtLeast(0))
        val bStart: Int
        if (gmtMarker >= 0) {
            val marker = response.indexOf(";B=", gmtMarker + 5)
            if (marker < 0) throw RoException("RO response missing ;B=")
            bStart = marker + 3
        } else {
            val marker = response.indexOf(">B=", (contentStart - 1).coerceAtLeast(0))
            if (marker < 0) throw RoException("RO response missing >B=")
            bStart = marker + 3
        }
        val licenseMarker = response.indexOf(";license=", bStart)
        if (licenseMarker < 0) throw RoException("RO response missing ;license=")
        val bHex = response.substring(bStart, licenseMarker).trim()

        val licenseStart = licenseMarker + ";license=".length
        val actualHmacMarker = response.indexOf(";hmac=", licenseStart)
        if (actualHmacMarker < 0) throw RoException("RO response missing ;hmac=")
        val licenseB64 = response.substring(licenseStart, actualHmacMarker)
        val hmacStart = actualHmacMarker + ";hmac=".length
        val endTag = response.indexOf("</", hmacStart)
        if (endTag < 0) throw RoException("RO response missing hmac terminator")
        val hmacResp = response.substring(hmacStart, endTag)

        val expectedHmac = Base64.encodeToString(
            NcgV2.ctrXor(
                NcgV2.sha1(hashInput.toByteArray(Charsets.ISO_8859_1)),
                HMAC_KEY,
                HMAC_IV
            ),
            Base64.NO_WRAP
        )
        if (expectedHmac != hmacResp) {
            throw RoException("RO response hmac mismatch")
        }

        val shared = BigInteger(bHex, 16).modPow(priv, p)
        val tb = shared.toByteArray()
        val minimal = if (tb.size == 17 && tb[0] == 0.toByte()) {
            tb.copyOfRange(1, 17)
        } else {
            tb
        }
        // Matches _ncg_ComputeDHKey: DH_compute_key writes minimal big-endian
        // bytes at offset 0 of a zeroed 16-byte buffer, then reads all 16 bytes.
        val raw16 = ByteArray(16)
        val copyLen = minOf(16, minimal.size)
        System.arraycopy(minimal, 0, raw16, 0, copyLen)
        val hexStr = buildString {
            for (b in raw16) append(String.format("%02X", b.toInt() and 0xFF))
        }
        val sessionKey = hexStr.substring(0, 16).toByteArray(Charsets.ISO_8859_1)
        val sessionIv = hexStr.substring(16, 32).toByteArray(Charsets.ISO_8859_1)
        val encLicense = Base64.decode(licenseB64, Base64.DEFAULT)
        val plain = NcgV2.ctrXor(encLicense, sessionKey, sessionIv)
        val xml = String(plain, Charsets.UTF_8)
        val licenses = parseLicenseXml(xml)
        if (licenses.isEmpty()) {
            throw RoException("RO license XML has no cid/cek: ${xml.take(300)}")
        }
        return licenses
    }

    private fun parseLicenseXml(xml: String): List<License> {
        val cidRegex = Regex("<cid>\\s*([^<]+?)\\s*</cid>")
        val cekRegex = Regex("<cek>\\s*([^<]+?)\\s*</cek>")
        val cids = cidRegex.findAll(xml).map { it.groupValues[1].trim() }.toList()
        val ceks = cekRegex.findAll(xml).map { it.groupValues[1].trim() }.toList()
        val n = minOf(cids.size, ceks.size)
        val out = ArrayList<License>(n)
        for (i in 0 until n) {
            val cekBytes = runCatching { Base64.decode(ceks[i], Base64.DEFAULT) }.getOrNull()
            if (cekBytes != null && cekBytes.size == 32) {
                out.add(License(cids[i], ceks[i], cekBytes))
            }
        }
        return out
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    companion object {
        // Hardcoded AES-CTR constants from libncg_agent.so.2.0.0 (v56..v66 / v15..v25)
        private val HMAC_KEY = hex("f8870ac5d36d4449039fbd1ea82ff6c3")
        private val HMAC_IV = hex("df3b0213581b12301cd7ada51f5d0133")

        private fun hex(s: String): ByteArray {
            val out = ByteArray(s.length / 2)
            for (i in out.indices) {
                out[i] = s.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return out
        }
    }
}
