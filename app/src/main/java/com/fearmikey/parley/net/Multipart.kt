package com.fearmikey.parley.net

import java.io.ByteArrayOutputStream

/** Minimal multipart/form-data body builder (one file part plus text fields). */
class Multipart(val boundary: String = "parley" + System.nanoTime().toString(16)) {
    private val out = ByteArrayOutputStream()

    val contentType: String get() = "multipart/form-data; boundary=$boundary"

    fun field(name: String, value: String): Multipart {
        write("--$boundary\r\n")
        write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
        write(value)
        write("\r\n")
        return this
    }

    fun file(name: String, filename: String, mime: String, data: ByteArray): Multipart {
        write("--$boundary\r\n")
        write("Content-Disposition: form-data; name=\"$name\"; filename=\"$filename\"\r\n")
        write("Content-Type: $mime\r\n\r\n")
        out.write(data)
        write("\r\n")
        return this
    }

    fun build(): ByteArray {
        write("--$boundary--\r\n")
        return out.toByteArray()
    }

    private fun write(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
}
