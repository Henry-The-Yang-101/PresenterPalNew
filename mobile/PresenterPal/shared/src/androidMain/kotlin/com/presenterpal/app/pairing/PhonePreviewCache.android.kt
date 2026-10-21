package com.presenterpal.app.pairing

import android.graphics.BitmapFactory
import java.security.MessageDigest

internal actual fun previewSha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal actual fun decodePreviewSize(bytes: ByteArray): Pair<Int, Int> {
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        ?: throw PairingFailure("The phone could not decode a slide preview.")
    return try { bitmap.width to bitmap.height } finally { bitmap.recycle() }
}
