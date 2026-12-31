package com.myhobbyislearning.fibersocial.storage

import com.myhobbyislearning.fibersocial.debug.DiagFileStore
import java.io.File

/** The diagnostic log ([com.myhobbyislearning.fibersocial.debug.DiagFileLog]) as a plain file. */
class FileDiagStore(private val file: File) : DiagFileStore {
    override fun append(text: String) = file.appendText(text)

    override fun size(): Long = if (file.exists()) file.length() else 0L

    override fun readText(): String = if (file.exists()) file.readText() else ""

    override fun replace(text: String) = file.writeText(text)
}
