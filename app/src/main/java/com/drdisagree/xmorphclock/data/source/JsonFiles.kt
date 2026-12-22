package com.drdisagree.xmorphclock.data.source

import java.io.File
import java.io.IOException

internal object JsonFiles {

    private const val TEMP_SUFFIX = ".tmp"

    fun read(file: File): String? = try {
        file.readText()
    } catch (_: IOException) {
        null
    }

    fun write(file: File, text: String) {
        val temp = File(file.parentFile, file.name + TEMP_SUFFIX)
        temp.writeText(text)
        if (!temp.renameTo(file)) {
            file.writeText(text)
            temp.delete()
        }
    }
}
