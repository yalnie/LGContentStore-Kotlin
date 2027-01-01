package com.webos.app.discovery.data.drm

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Streaming NCG v2 decryptor + IPK (ar / data.tar.gz / ustar) repacker.
 * Uses constant memory even for large IPKs (100 MB+).
 */
class NcgIpkDecryptor {

    data class ReplacedFile(val name: String, val oldSize: Int, val newSize: Int)
    data class MissingCek(val name: String, val cid: String)
    data class ControlInfo(val packageName: String, val version: String, val architecture: String = "")

    sealed class Result {
        data object NoNcg : Result()
        data class Decrypted(val replaced: List<ReplacedFile>) : Result()
        data class MissingCeks(val missing: List<MissingCek>) : Result()
    }

    private data class ArMember(
        val name: String,
        val hdr: ByteArray,
        val bodyOffset: Long,
        val bodySize: Long
    )

    private data class TarHeader(
        val raw: ByteArray,
        val name: String,
        val type: Char,
        val mode: Long,
        val uid: Long,
        val gid: Long,
        val size: Long,
        val mtime: Long,
        val linkname: String,
        val uname: String,
        val gname: String
    )

    private data class NcgEntry(
        val name: String,
        val cid: String,
        val bodySize: Int,
        val oldSize: Long,
        val newSize: Long
    )

    fun readControlInfo(input: File): ControlInfo? {
        return try {
            RandomAccessFile(input, "r").use { raf ->
                val members = readArMembers(raf)
                val control = members.firstOrNull { it.name == "control.tar.gz" } ?: return null
                if (control.bodySize <= 0 || control.bodySize > 8L * 1024 * 1024) return null
                val controlBytes = ByteArray(control.bodySize.toInt())
                raf.seek(control.bodyOffset)
                raf.readFully(controlBytes)
                var pkg: String? = null
                var ver: String? = null
                var arch: String? = null
                BoundedInputStream(input, control.bodyOffset, control.bodySize).use { bounded ->
                    BufferedInputStream(GZIPInputStream(bounded), 32 * 1024).use { gz ->
                        val pending = ArrayList<ByteArray>()
                        while (true) {
                            val block = readBlock(gz) ?: break
                            val hdr = parseTarHeader(block)
                            when (hdr.type) {
                                'L', 'K' -> {
                                    val data = readExact(gz, hdr.size.toInt())
                                    writePending(pending, hdr.raw, data, gz, hdr.size)
                                    if (hdr.type == 'L') {
                                        // Control tar usually has no GNU long names; ignored here.
                                    }
                                }
                                'x', 'g' -> throw IllegalStateException("pax tar extension is not supported")
                                'S' -> throw IllegalStateException("sparse tar members are not supported")
                                else -> {
                                    if (hdr.type == '0' && hdr.name.endsWith("control")) {
                                        val data = readExact(gz, hdr.size.toInt())
                                        val text = String(data, Charsets.UTF_8)
                                        for (line in text.lineSequence()) {
                                            when {
                                                line.startsWith("Package:") && pkg == null ->
                                                    pkg = line.substringAfter(":").trim()
                                                line.startsWith("Version:") && ver == null ->
                                                    ver = line.substringAfter(":").trim()
                                                line.startsWith("Architecture:") && arch == null ->
                                                    arch = line.substringAfter(":").trim()
                                            }
                                        }
                                        skipFully(gz, pad512(hdr.size).toLong())
                                    } else {
                                        skipFully(gz, hdr.size + pad512(hdr.size).toLong())
                                    }
                                }
                            }
                        }
                    }
                }
                if (!pkg.isNullOrBlank() && !ver.isNullOrBlank()) ControlInfo(pkg, ver, arch.orEmpty()) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decrypt(input: File, output: File, ceks: Map<String, ByteArray>): Result {
        val members: List<ArMember>
        val dataMember: ArMember
        RandomAccessFile(input, "r").use { raf ->
            members = readArMembers(raf)
            dataMember = members.firstOrNull { it.name == "data.tar.gz" }
                ?: return Result.NoNcg
        }

        val ncgEntries = scanTarForNcg(input, dataMember)
        if (ncgEntries.isEmpty()) return Result.NoNcg

        val missing = ArrayList<MissingCek>()
        for (entry in ncgEntries) {
            if (entry.newSize > 0L) {
                val cek = ceks[entry.cid]
                if (cek == null || cek.size != 32) {
                    missing.add(MissingCek(entry.name, entry.cid))
                }
            }
        }
        if (missing.isNotEmpty()) return Result.MissingCeks(missing)

        val outDir = output.parentFile ?: input.parentFile ?: File(".")
        if (!outDir.exists()) outDir.mkdirs()
        val tmpTarGz = File.createTempFile("ncg-data-", ".tar.gz", outDir)
        val tmpIpk = File.createTempFile("ncg-out-", ".ipk", outDir)
        try {
            val replaced = repackDataTar(input, dataMember, tmpTarGz, ceks, ncgEntries)
            writeArWithNewData(input, members, tmpTarGz, tmpIpk)
            moveFileReplace(tmpIpk, output)
            return Result.Decrypted(replaced)
        } finally {
            runCatching { tmpTarGz.delete() }
            runCatching { tmpIpk.delete() }
        }
    }

    private fun moveFileReplace(source: File, target: File) {
        if (target.exists()) target.delete()
        if (source.renameTo(target)) return
        try {
            source.inputStream().use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        } finally {
            source.delete()
        }
    }

    // -------------------------------------------------------------------------
    // Scan data.tar.gz for NCG files
    // -------------------------------------------------------------------------

    private fun openDataTar(input: File, member: ArMember): InputStream {
        val bounded = BoundedInputStream(input, member.bodyOffset, member.bodySize)
        return BufferedInputStream(GZIPInputStream(bounded), 64 * 1024)
    }

    private fun scanTarForNcg(input: File, member: ArMember): List<NcgEntry> {
        val entries = ArrayList<NcgEntry>()
        openDataTar(input, member).use { tarIn ->
            var pendingName: String? = null
            var pendingLink: String? = null
            while (true) {
                val block = readBlock(tarIn) ?: break
                val hdr = parseTarHeader(block)
                var name = hdr.name
                var link = hdr.linkname
                when (hdr.type) {
                    'L' -> {
                        val data = readExact(tarIn, hdr.size.toInt())
                        pendingName = String(data, Charsets.ISO_8859_1)
                        skipFully(tarIn, pad512(hdr.size).toLong())
                        continue
                    }
                    'K' -> {
                        val data = readExact(tarIn, hdr.size.toInt())
                        pendingLink = String(data, Charsets.ISO_8859_1)
                        skipFully(tarIn, pad512(hdr.size).toLong())
                        continue
                    }
                    'x', 'g' -> throw IllegalStateException("pax tar extension is not supported")
                    'S' -> throw IllegalStateException("sparse tar members are not supported")
                }
                pendingName?.let {
                    name = it
                    pendingName = null
                }
                pendingLink?.let {
                    link = it
                    pendingLink = null
                }

                if (hdr.type == '0' && hdr.size > 0) {
                    val peekLen = minOf(hdr.size, 4096L).toInt()
                    val peek = readExact(tarIn, peekLen)
                    if (peek.size >= NcgV2.NCG_MAGIC.size && NcgV2.isNcg(peek)) {
                        val ncgHeader = NcgV2.parseHeader(peek)
                        val cid = ncgHeader.cid
                            ?: throw IllegalStateException("$name: NCG header has no <cid>")
                        val headerSize = 512L + ncgHeader.bodySize
                        if (headerSize > hdr.size) {
                            throw IllegalStateException("$name: NCG payload offset out of range")
                        }
                        val payloadLen = hdr.size - headerSize
                        entries.add(NcgEntry(name, cid, ncgHeader.bodySize, hdr.size, payloadLen))
                    }
                    skipFully(tarIn, (hdr.size - peekLen) + pad512(hdr.size).toLong())
                } else if (hdr.size > 0) {
                    skipFully(tarIn, hdr.size + pad512(hdr.size).toLong())
                }
            }
        }
        return entries
    }

    // -------------------------------------------------------------------------
    // Streaming repack of data.tar.gz
    // -------------------------------------------------------------------------

    private fun repackDataTar(
        input: File,
        member: ArMember,
        outTarGz: File,
        ceks: Map<String, ByteArray>,
        ncgEntries: List<NcgEntry>
    ): List<ReplacedFile> {
        val replaced = ArrayList<ReplacedFile>()
        var ncgIndex = 0
        var pendingPrefix = ByteArray(0)
        var pendingName: String? = null
        var pendingLink: String? = null

        openDataTar(input, member).use { tarIn ->
            GZIPOutputStream(BufferedOutputStream(FileOutputStream(outTarGz), 64 * 1024)).use { out ->
                val copyBuf = ByteArray(64 * 1024)
                while (true) {
                    val block = readBlock(tarIn) ?: break
                    val hdr = parseTarHeader(block)
                    var name = hdr.name
                    var link = hdr.linkname

                    when (hdr.type) {
                        'L', 'K' -> {
                            val data = readExact(tarIn, hdr.size.toInt())
                            val padLen = pad512(hdr.size)
                            val padBytes = if (padLen > 0) readExact(tarIn, padLen) else ByteArray(0)
                            val prefixOut = ByteArrayOutputStream()
                            prefixOut.write(pendingPrefix)
                            prefixOut.write(hdr.raw)
                            prefixOut.write(data)
                            prefixOut.write(padBytes)
                            pendingPrefix = prefixOut.toByteArray()
                            if (hdr.type == 'L') {
                                pendingName = String(data, Charsets.ISO_8859_1)
                            } else {
                                pendingLink = String(data, Charsets.ISO_8859_1)
                            }
                            continue
                        }
                        'x', 'g' -> throw IllegalStateException("pax tar extension is not supported")
                        'S' -> throw IllegalStateException("sparse tar members are not supported")
                    }

                    pendingName?.let {
                        name = it
                        pendingName = null
                    }
                    pendingLink?.let {
                        link = it
                        pendingLink = null
                    }

                    if (hdr.type == '0' && hdr.size > 0) {
                        val peekLen = minOf(hdr.size, 4096L).toInt()
                        tarIn.mark(8192)
                        val peek = readExact(tarIn, peekLen)
                        tarIn.reset()
                        val isNcg = peek.size >= NcgV2.NCG_MAGIC.size && NcgV2.isNcg(peek)

                        if (isNcg) {
                            val ncgHeader = NcgV2.parseHeader(peek)
                            val cid = ncgHeader.cid
                                ?: throw IllegalStateException("$name: NCG header has no <cid>")
                            val headerSize = 512L + ncgHeader.bodySize
                            val payloadLen = hdr.size - headerSize
                            if (payloadLen < 0) {
                                throw IllegalStateException("$name: NCG payload offset out of range")
                            }
                            val newHeader = tarHeaderFor(hdr, name, link, payloadLen)
                            out.write(pendingPrefix)
                            pendingPrefix = ByteArray(0)
                            out.write(newHeader)
                            skipFully(tarIn, headerSize)
                            if (payloadLen > 0L) {
                                val cek = ceks[cid]
                                    ?: throw IllegalStateException("$name: missing CEK for cid=$cid")
                                val key = cek.copyOfRange(0, 16)
                                val iv = cek.copyOfRange(16, 32)
                                NcgV2.decryptStream(
                                    tarIn, out, payloadLen, key, iv, NcgV2.seedFor(cid)
                                )
                            }
                            val newPad = pad512(payloadLen)
                            if (newPad > 0) out.write(ByteArray(newPad))
                            skipFully(tarIn, pad512(hdr.size).toLong())
                            replaced.add(ReplacedFile(name, hdr.size.toInt(), payloadLen.toInt()))
                            if (ncgIndex < ncgEntries.size) ncgIndex++
                        } else {
                            out.write(pendingPrefix)
                            pendingPrefix = ByteArray(0)
                            out.write(hdr.raw)
                            copyN(tarIn, out, hdr.size, copyBuf)
                            val padLen = pad512(hdr.size)
                            if (padLen > 0) {
                                out.write(ByteArray(padLen))
                                skipFully(tarIn, padLen.toLong())
                            }
                        }
                    } else {
                        out.write(pendingPrefix)
                        pendingPrefix = ByteArray(0)
                        out.write(hdr.raw)
                        if (hdr.size > 0) {
                            copyN(tarIn, out, hdr.size, copyBuf)
                            val padLen = pad512(hdr.size)
                            if (padLen > 0) {
                                out.write(ByteArray(padLen))
                                skipFully(tarIn, padLen.toLong())
                            }
                        }
                    }
                }
                out.write(ByteArray(1024)) // two EOF blocks
                out.flush()
            }
        }
        return replaced
    }

    // -------------------------------------------------------------------------
    // ar container streaming
    // -------------------------------------------------------------------------

    private fun arMemberName(hdr: ByteArray): String {
        val raw = String(hdr, 0, 16, Charsets.ISO_8859_1).filterNot { it.isWhitespace() }
        return if (raw.endsWith("/")) raw.dropLast(1) else raw
    }

    private fun readArMembers(raf: RandomAccessFile): List<ArMember> {
        val len = raf.length()
        if (len < NcgV2.AR_MAGIC.size) throw IllegalStateException("not an ar archive")
        val magic = ByteArray(NcgV2.AR_MAGIC.size)
        raf.seek(0)
        raf.readFully(magic)
        for (i in magic.indices) {
            if (magic[i] != NcgV2.AR_MAGIC[i]) throw IllegalStateException("not an ar archive")
        }
        val members = ArrayList<ArMember>()
        var off = 8L
        val hdr = ByteArray(60)
        while (off + 60 <= len) {
            raf.seek(off)
            raf.readFully(hdr)
            if (hdr[58] != '`'.code.toByte() || hdr[59] != '\n'.code.toByte()) {
                throw IllegalStateException("bad ar magic at offset 0x${off.toString(16)}")
            }
            val sizeStr = String(hdr, 48, 10, Charsets.ISO_8859_1).trim()
            val size = sizeStr.toLongOrNull()
                ?: throw IllegalStateException("bad ar member size '$sizeStr'")
            val bodyOff = off + 60
            if (size < 0 || bodyOff + size > len) {
                throw IllegalStateException("ar member body overruns file at 0x${off.toString(16)}")
            }
            members.add(ArMember(arMemberName(hdr), hdr.copyOf(), bodyOff, size))
            off = bodyOff + size + (size and 1L)
        }
        if (off != len) throw IllegalStateException("trailing bytes after last ar member")
        return members
    }

    private fun writeArWithNewData(
        input: File,
        members: List<ArMember>,
        newDataGz: File,
        outFile: File
    ) {
        val copyBuf = ByteArray(64 * 1024)
        RandomAccessFile(input, "r").use { raf ->
            FileOutputStream(outFile).use { out ->
                out.write(NcgV2.AR_MAGIC)
                for (m in members) {
                    if (m.name == "data.tar.gz") {
                        val newHdr = m.hdr.copyOf()
                        for (i in 48 until 58) newHdr[i] = ' '.code.toByte()
                        val sizeStr = newDataGz.length().toString().padEnd(10, ' ')
                        if (sizeStr.length > 10) {
                            throw IllegalStateException("data.tar.gz too large for ar header")
                        }
                        for (i in 0 until 10) newHdr[48 + i] = sizeStr[i].code.toByte()
                        out.write(newHdr)
                        FileInputStream(newDataGz).use { fin ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = fin.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                            }
                        }
                        if ((newDataGz.length() and 1L) == 1L) out.write('\n'.code)
                    } else {
                        out.write(m.hdr)
                        raf.seek(m.bodyOffset)
                        var remaining = m.bodySize
                        while (remaining > 0L) {
                            val toRead = minOf(remaining, copyBuf.size.toLong()).toInt()
                            val n = raf.read(copyBuf, 0, toRead)
                            if (n < 0) throw IllegalStateException("ar member truncated")
                            out.write(copyBuf, 0, n)
                            remaining -= n
                        }
                        if ((m.bodySize and 1L) == 1L) out.write('\n'.code)
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // tar helpers (streaming)
    // -------------------------------------------------------------------------

    private fun readBlock(input: InputStream): ByteArray? {
        val block = ByteArray(512)
        var read = 0
        while (read < 512) {
            val n = input.read(block, read, 512 - read)
            if (n < 0) {
                if (read == 0) return null
                throw IllegalStateException("truncated tar header")
            }
            read += n
        }
        var allZero = true
        for (b in block) if (b.toInt() != 0) {
            allZero = false
            break
        }
        return if (allZero) null else block
    }

    private fun readExact(input: InputStream, len: Int): ByteArray {
        val out = ByteArray(len)
        var read = 0
        while (read < len) {
            val n = input.read(out, read, len - read)
            if (n < 0) throw IllegalStateException("unexpected end of tar stream")
            read += n
        }
        return out
    }

    private fun skipFully(input: InputStream, len: Long) {
        var remaining = len
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) throw IllegalStateException("unexpected end of stream")
                remaining--
            }
        }
    }

    private fun copyN(input: InputStream, output: OutputStream, len: Long, buf: ByteArray) {
        var remaining = len
        while (remaining > 0L) {
            val toRead = minOf(remaining, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, toRead)
            if (n < 0) throw IllegalStateException("unexpected end of tar data")
            output.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun writePending(
        pending: ArrayList<ByteArray>,
        raw: ByteArray,
        data: ByteArray,
        input: InputStream,
        size: Long
    ) {
        val padLen = pad512(size)
        val padBytes = if (padLen > 0) readExact(input, padLen) else ByteArray(0)
        pending.add(raw)
        pending.add(data)
        pending.add(padBytes)
    }

    private fun pad512(size: Long): Int {
        val rem = (size % 512L).toInt()
        return if (rem == 0) 0 else 512 - rem
    }

    private fun tarOctal(buf: ByteArray, off: Int, len: Int): Long {
        val sb = StringBuilder()
        for (i in 0 until len) {
            val b = buf[off + i].toInt() and 0xFF
            if (b == 0 || b == 0x20) break
            sb.append(b.toChar())
        }
        if (sb.isEmpty()) return 0L
        if ((sb[0].code and 0x80) != 0) {
            throw IllegalStateException("unsupported GNU base-256 tar field")
        }
        return sb.toString().toLongOrNull(8)
            ?: throw IllegalStateException("bad tar octal field '$sb'")
    }

    private fun tarCstr(buf: ByteArray, off: Int, len: Int): String {
        var end = off + len
        for (i in off until off + len) {
            if (buf[i].toInt() == 0) {
                end = i
                break
            }
        }
        return String(buf, off, end - off, Charsets.ISO_8859_1)
    }

    private fun parseTarHeader(hdr: ByteArray): TarHeader {
        var sum = 0L
        for (i in 0 until 512) {
            sum += if (i in 148 until 156) 0x20 else (hdr[i].toInt() and 0xFF)
        }
        val chk = tarOctal(hdr, 148, 8)
        if (chk != sum) throw IllegalStateException("bad tar checksum (want $chk, got $sum)")
        val magic = String(hdr, 257, 5, Charsets.ISO_8859_1)
        if (magic != "ustar") throw IllegalStateException("unsupported tar magic")
        val prefix = tarCstr(hdr, 345, 155)
        val baseName = tarCstr(hdr, 0, 100)
        val name = if (prefix.isNotEmpty()) "$prefix/$baseName" else baseName
        val typeByte = hdr[156].toInt() and 0xFF
        val type = if (typeByte == 0) '0' else typeByte.toChar()
        return TarHeader(
            raw = hdr,
            name = name,
            type = type,
            mode = tarOctal(hdr, 100, 8),
            uid = tarOctal(hdr, 108, 8),
            gid = tarOctal(hdr, 116, 8),
            size = tarOctal(hdr, 124, 12),
            mtime = tarOctal(hdr, 136, 12),
            linkname = tarCstr(hdr, 157, 100),
            uname = tarCstr(hdr, 265, 32),
            gname = tarCstr(hdr, 297, 32)
        )
    }

    private fun tarFieldOctal(v: Long, len: Int): ByteArray {
        val s = v.toString(8).padStart(len - 1, '0') + "\u0000"
        if (s.length > len) throw IllegalStateException("tar octal field overflow for $v")
        return s.toByteArray(Charsets.ISO_8859_1)
    }

    private fun tarFieldStr(s: String, len: Int): ByteArray {
        val b = s.toByteArray(Charsets.ISO_8859_1)
        if (b.size > len) throw IllegalStateException("tar field too long: \"$s\"")
        val out = ByteArray(len)
        System.arraycopy(b, 0, out, 0, b.size)
        return out
    }

    private fun tarHeaderFor(hdr: TarHeader, fullName: String, fullLink: String, newSize: Long): ByteArray {
        val out = ByteArray(512)
        var name = fullName
        var prefix = ""
        if (name.length > 100) {
            val cut = name.lastIndexOf('/', 155)
            if (cut <= 0 || name.length - cut - 1 > 100) {
                throw IllegalStateException("tar name too long and unsplittable: $name")
            }
            prefix = name.substring(0, cut)
            name = name.substring(cut + 1)
        }
        tarFieldStr(name, 100).copyInto(out, 0)
        tarFieldOctal(hdr.mode, 8).copyInto(out, 100)
        tarFieldOctal(hdr.uid, 8).copyInto(out, 108)
        tarFieldOctal(hdr.gid, 8).copyInto(out, 116)
        tarFieldOctal(newSize, 12).copyInto(out, 124)
        tarFieldOctal(hdr.mtime, 12).copyInto(out, 136)
        for (i in 148 until 156) out[i] = 0x20
        out[156] = if (hdr.type == '0') 0x30 else hdr.type.code.toByte()
        tarFieldStr(fullLink, 100).copyInto(out, 157)
        "ustar\u0000".toByteArray(Charsets.ISO_8859_1).copyInto(out, 257)
        "00".toByteArray(Charsets.US_ASCII).copyInto(out, 263)
        tarFieldStr(hdr.uname, 32).copyInto(out, 265)
        tarFieldStr(hdr.gname, 32).copyInto(out, 297)
        tarFieldStr(prefix, 155).copyInto(out, 345)
        var sum = 0L
        for (b in out) sum += (b.toInt() and 0xFF)
        val chk = sum.toString(8).padStart(6, '0') + " \u0000"
        chk.toByteArray(Charsets.ISO_8859_1).copyInto(out, 148)
        return out
    }

    // Bounded file reader for one ar member inside the IPK.
    private class BoundedInputStream(
        file: File,
        offset: Long,
        private var remaining: Long
    ) : InputStream() {
        private val raf = RandomAccessFile(file, "r").also { it.seek(offset) }

        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = raf.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            if (len == 0) return 0
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = raf.read(b, off, toRead)
            if (n > 0) remaining -= n
            return n
        }

        override fun close() {
            raf.close()
        }
    }
}
