package com.webos.app.discovery.data.drm

import android.content.Context
import java.io.File

/**
 * High-level entry point used by the app: coordinates cached CEKs and
 * streaming IPK decryption. Device-specific files are user-imported only.
 */
class DrmManager(context: Context) {
    private val store = CekStore(context.applicationContext)
    private val decryptor = NcgIpkDecryptor()

    sealed class IpkDecryptOutcome {
        data object NotEncrypted : IpkDecryptOutcome()
        data class Decrypted(
            val output: File,
            val replaced: List<NcgIpkDecryptor.ReplacedFile>
        ) : IpkDecryptOutcome()
        data class MissingCeks(
            val missing: List<NcgIpkDecryptor.MissingCek>,
            val roError: String? = null
        ) : IpkDecryptOutcome()
        data class Failed(val message: String) : IpkDecryptOutcome()
    }

    fun getDeviceId(): String = store.deviceId

    fun putCeks(entries: Map<String, ByteArray>) {
        store.putAll(entries)
    }

    fun readIpkControlInfo(file: File): NcgIpkDecryptor.ControlInfo? =
        decryptor.readControlInfo(file)

    fun setDeviceIdFromCmdline(text: String): String {
        val value = deviceIdFromCmdline(text) ?: text.trim()
        store.deviceId = value
        return value
    }

    fun decryptIpk(input: File, output: File? = null): IpkDecryptOutcome {
        if (!input.isFile) return IpkDecryptOutcome.Failed("File not found: ${input.absolutePath}")
        val out = output ?: File(input.parentFile, input.nameWithoutExtension + "_plain.tmp")
        if (runCatching { out.canonicalPath == input.canonicalPath }.getOrDefault(false)) {
            return IpkDecryptOutcome.Failed("Output path equals input path")
        }
        val ceks = store.getAll()
        return try {
            when (val result = decryptor.decrypt(input, out, ceks)) {
                is NcgIpkDecryptor.Result.NoNcg -> IpkDecryptOutcome.NotEncrypted
                is NcgIpkDecryptor.Result.MissingCeks -> IpkDecryptOutcome.MissingCeks(result.missing)
                is NcgIpkDecryptor.Result.Decrypted ->
                    IpkDecryptOutcome.Decrypted(out, result.replaced)
            }
        } catch (e: Exception) {
            IpkDecryptOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        /** Extracts the ethaddr token value from /proc/cmdline. */
        fun deviceIdFromCmdline(cmdline: String): String? {
            val pos = cmdline.indexOf("ethaddr")
            if (pos < 0) return null
            val after = cmdline.substring(pos)
            val space = after.indexOf(' ')
            val token = if (space < 0) after else after.substring(0, space)
            if (token.length <= "ethaddr".length) return null
            return token.substring("ethaddr".length + 1)
        }
    }

}
