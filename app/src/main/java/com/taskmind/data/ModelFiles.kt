package com.taskmind.data

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/** A model downloaded once and used on the phone: pinned by size and SHA-256. */
data class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String)

object ModelFiles {

    /** Downloads [file] to [target], keeping it only if it is exactly the file expected. */
    fun fetch(http: OkHttpClient, file: ModelFile, target: File, progress: (Long) -> Unit) {
        val part = File(target.path + ".part")
        http.newCall(Request.Builder().url(file.url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("The download failed (HTTP ${response.code}). Check the connection and try again.")
            val body = response.body ?: throw IllegalStateException("The download came back empty.")
            val digest = MessageDigest.getInstance("SHA-256")
            var got = 0L
            body.byteStream().use { input ->
                part.outputStream().buffered(1 shl 16).use { out ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        got += n
                        progress(got)
                    }
                }
            }
            if (hex(digest) != file.sha256) {
                part.delete()
                throw IllegalStateException("The downloaded ${file.name} is not the expected file, so it was not used. It may have changed at its source; tell the developer.")
            }
            if (!part.renameTo(target)) throw IllegalStateException("Could not save ${file.name}.")
        }
    }

    fun sha256(file: File): String? {
        if (!file.exists()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 16).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest)
    }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }
}
