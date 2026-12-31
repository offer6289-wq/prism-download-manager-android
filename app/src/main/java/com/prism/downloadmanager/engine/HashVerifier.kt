package com.prism.downloadmanager.engine

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

object HashVerifier {

    data class Result(val algo: String, val hex: String, val matches: Boolean?)

    fun compute(file: File, algo: String = "SHA-256", expected: String? = null): Result {
        val normalizedAlgo = when (algo.uppercase()) {
            "MD5" -> "MD5"
            "SHA-1", "SHA1" -> "SHA-1"
            else -> "SHA-256"
        }
        val digest = MessageDigest.getInstance(normalizedAlgo)
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        val cleanExpected = expected
            ?.trim()
            ?.substringAfter(':')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
        val matches = cleanExpected?.let { it == hex }
        return Result(normalizedAlgo, hex, matches)
    }
}
