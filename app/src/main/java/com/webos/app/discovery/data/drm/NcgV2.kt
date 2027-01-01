package com.webos.app.discovery.data.drm

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest

/**
 * LG NCG v2 payload format: header parsing, scatter-table keystream generation,
 * AES-128-CTR decryption and streaming support.
 */
object NcgV2 {
    val NCG_MAGIC: ByteArray = "NCGFILE_HEADER".toByteArray(Charsets.ISO_8859_1)
    val AR_MAGIC: ByteArray = "!<arch>\n".toByteArray(Charsets.ISO_8859_1)

    // 512-byte scatter table for NCG v2 block key extraction.
    private val TABLE_HEX =
        "080d0e0f040001090e0b0f010d050a0505030f0209060d020b0d05030d09060b0a0f080c02050801000a0102060c050106060e060b05010502010105" +
            "09030b0d0f03020b0e050807040e0c0d09010c0c0a060f0309000f07090802020e0905080e0b060200020f050d0e0108050f030f050f0c0805010201" +
            "01080e0e0000000e090b04070a050507030d0503010602070c0b030004050a0e010806010a07010d090f000a060b0b060707030f0500060f080c0507" +
            "0909010b08020a000a040c08020306070a07000c0b0100050c0804030d0a020e0d0603010e030a080f0b090008040d050601080c0d090709060f000c" +
            "03080c0f040f0409090902010a0f0b0b0a070901030c07020f0200070d000a0207050f0501030b040b00060b06090a0002030a0c0d09010c09070f05" +
            "050f0e080f060e050c020404080d0d0e0c040f020903020c0a03030606090e09060e0d0d0c02020c0e0f0103010d0402070904060b0c0c0b050c030f" +
            "0c0e0b0407070105000d010509050d0e0907060c030408000f0a0b09080f010b00010f05000200060103040b090404090f090a0900050503040f0903" +
            "08050a09040c0b08060e0b0a090c0f07090e0a0d010407020f0b0b0e0008030c03010a0a000a080f0205000f0d0e0504050804090007010002070a04" +
            "070f0102050b03070e020f0f0f03070300020d050e090f0909080e07080a0101"

    private val TABLE: ByteArray = hexToBytes(TABLE_HEX)

    data class Header(
        val version: Int,
        val bodySize: Int,
        val cid: String?,
        val xml: String
    )

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "bad hex length" }
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun u16le(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or ((buf[off + 1].toInt() and 0xFF) shl 8)

    private fun u32le(buf: ByteArray, off: Int): Int =
        (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or
            ((buf[off + 3].toInt() and 0xFF) shl 24)

    fun isNcg(buf: ByteArray, offset: Int = 0): Boolean {
        if (offset < 0 || offset + NCG_MAGIC.size > buf.size) return false
        for (i in NCG_MAGIC.indices) {
            if (buf[offset + i] != NCG_MAGIC[i]) return false
        }
        return true
    }

    fun parseHeader(buf: ByteArray): Header {
        require(buf.size >= 14 && isNcg(buf)) { "not an NCG v2 file (bad magic)" }
        val version = u16le(buf, 0x0E)
        val bodySize = u32le(buf, 0x10)
        val xmlStart = minOf(512, buf.size)
        var end = minOf(1024, buf.size)
        for (i in xmlStart until minOf(1024, buf.size)) {
            if (buf[i].toInt() == 0) {
                end = i
                break
            }
        }
        val xml = String(buf, xmlStart, (end - xmlStart).coerceAtLeast(0), Charsets.UTF_8)
        val cidStart = xml.indexOf("<cid>")
        var cid: String? = null
        if (cidStart >= 0) {
            val cidEnd = xml.indexOf("</cid>", cidStart + 5)
            if (cidEnd > cidStart) {
                cid = xml.substring(cidStart + 5, cidEnd).trim()
            }
        }
        return Header(version, bodySize, cid, xml)
    }

    fun seedFor(cid: String): Int {
        var sum = 0
        for (b in cid.toByteArray(Charsets.UTF_8)) {
            sum += b.toInt() and 0xFF
        }
        return sum % 16
    }

    fun sha1(data: ByteArray): ByteArray {
        return MessageDigest.getInstance("SHA-1").digest(data)
    }

    /** Standard AES-128-CTR. Encryption and decryption are the same XOR stream. */
    fun ctrXor(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        require(key.size == 16 && iv.size == 16) { "key and iv must be 16 bytes each" }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(iv)
        )
        return cipher.doFinal(data)
    }

    private fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int) {
        var done = 0
        while (done < len) {
            val n = input.read(buf, off + done, len - done)
            if (n < 0) throw IllegalStateException("Unexpected end of stream")
            done += n
        }
    }

    private fun decryptFullBlock(block: ByteArray, ks: ByteArray, tbl: ByteArray) {
        val keys = ByteArray(32)
        for (k in 0 until 32) {
            val pos = 16 * k + (tbl[k].toInt() and 0xFF)
            keys[k] = block[pos]
        }
        for (j in 0 until 480) {
            block[j] = (block[j].toInt() xor keys[j % 32].toInt()).toByte()
        }
        for (k in 0 until 32) {
            val pos = 16 * k + (tbl[k].toInt() and 0xFF)
            block[pos] = (keys[k].toInt() xor ks[k].toInt()).toByte()
        }
    }

    /**
     * Payload blocks are 512 bytes. The CTR counter is re-seeded from iv for every
     * block, so the keystream for all blocks is one fixed 512-byte prefix.
     * Streaming variant: uses constant memory regardless of file size.
     */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        payloadLength: Long,
        key: ByteArray,
        iv: ByteArray,
        seed: Int
    ) {
        require(payloadLength >= 0) { "negative payload length" }
        require(key.size == 16 && iv.size == 16) { "key and iv must be 16 bytes each" }
        val ks = ctrXor(ByteArray(512), key, iv)
        val tbl = ByteArray(32) { i -> TABLE[32 * seed + i] }
        val block = ByteArray(512)
        var remaining = payloadLength
        while (remaining >= 512L) {
            readFully(input, block, 0, 512)
            decryptFullBlock(block, ks, tbl)
            output.write(block, 0, 512)
            remaining -= 512L
        }
        if (remaining > 0L) {
            val tailLen = remaining.toInt()
            readFully(input, block, 0, tailLen)
            for (j in 0 until tailLen) {
                block[j] = (block[j].toInt() xor ks[j].toInt()).toByte()
            }
            output.write(block, 0, tailLen)
        }
    }

    fun decryptPayload(payload: ByteArray, key: ByteArray, iv: ByteArray, seed: Int): ByteArray {
        val out = ByteArrayOutputStream(payload.size)
        decryptStream(ByteArrayInputStream(payload), out, payload.size.toLong(), key, iv, seed)
        return out.toByteArray()
    }
}
