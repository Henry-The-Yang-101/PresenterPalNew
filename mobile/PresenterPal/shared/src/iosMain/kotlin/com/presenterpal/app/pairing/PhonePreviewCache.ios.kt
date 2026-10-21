@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.presenterpal.app.pairing

import kotlinx.cinterop.*
import org.jetbrains.skia.Image
import org.jetbrains.skia.Bitmap
import platform.CoreCrypto.CC_SHA256

internal actual fun previewSha256(bytes: ByteArray): String {
    val digest = ByteArray(32)
    digest.usePinned { output ->
        bytes.usePinned { input ->
            CC_SHA256(if (bytes.isEmpty()) null else input.addressOf(0), bytes.size.toUInt(), output.addressOf(0).reinterpret())
        }
    }
    return digest.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

internal actual fun decodePreviewSize(bytes: ByteArray): Pair<Int, Int> {
    val image = Image.makeFromEncoded(bytes)
    val bitmap = Bitmap()
    return try {
        if (!bitmap.allocPixels(image.imageInfo) || !image.readPixels(bitmap)) {
            throw PairingFailure("The phone could not decode a slide preview.")
        }
        image.width to image.height
    } finally { bitmap.close(); image.close() }
}
