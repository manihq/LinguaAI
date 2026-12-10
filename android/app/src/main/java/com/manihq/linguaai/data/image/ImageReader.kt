package com.manihq.linguaai.data.image

import java.io.IOException

/** An image ready to upload: re-encoded, size-capped bytes. */
class PreparedImage(val bytes: ByteArray, val mimeType: String) {
    val fileName: String get() = if (mimeType == "image/png") "image.png" else "image.jpg"
}

/** The picked image could not be opened or decoded (deleted, permission revoked, corrupt file). */
class ImageReadException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Turns a picked image (a content:// URI string) into upload-ready bytes. Main-safe.
 * Kept behind an interface so the ViewModel can be unit-tested without Android image APIs.
 */
interface ImageReader {
    /** @throws ImageReadException when the image can't be read. */
    suspend fun read(uri: String): PreparedImage
}
