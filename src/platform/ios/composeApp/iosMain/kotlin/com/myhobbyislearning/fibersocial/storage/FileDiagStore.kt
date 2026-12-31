package com.myhobbyislearning.fibersocial.storage

import com.myhobbyislearning.fibersocial.debug.DIAG_LOG_FILE_NAME
import com.myhobbyislearning.fibersocial.debug.DiagFileStore
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.SEEK_END
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.fseek
import platform.posix.ftell

/**
 * The diagnostic log ([com.myhobbyislearning.fibersocial.debug.DiagFileLog]) as a file at
 * `Library/Caches/fibersocial-diag.log` in the app's data container.
 */
@OptIn(ExperimentalForeignApi::class)
class FileDiagStore(private val path: String = defaultPath()) : DiagFileStore {

    override fun append(text: String) {
        val file = fopen(path, "a") ?: error("cannot open the diagnostic file")
        try {
            fputs(text, file)
        } finally {
            fclose(file)
        }
    }

    override fun size(): Long {
        val file = fopen(path, "rb") ?: return 0L
        try {
            fseek(file, 0L, SEEK_END)
            return ftell(file)
        } finally {
            fclose(file)
        }
    }

    override fun readText(): String =
        NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null) ?: ""

    override fun replace(text: String) {
        NSString.create(string = text).writeToFile(path, true, NSUTF8StringEncoding, null)
    }

    companion object {
        /** `<container>/Library/Caches/fibersocial-diag.log`. */
        fun defaultPath(): String {
            val caches = NSFileManager.defaultManager
                .URLsForDirectory(NSCachesDirectory, NSUserDomainMask)
                .firstOrNull() as? NSURL
            val dir = caches?.path ?: error("no caches directory")
            return "$dir/$DIAG_LOG_FILE_NAME"
        }
    }
}
