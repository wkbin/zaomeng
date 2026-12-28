package top.wkbin.zaomeng.ui.graphics

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import top.wkbin.zaomeng.platform.SillyTavernPng

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? = try {
    val image = Image.makeFromEncoded(bytes)
    try {
        image.toComposeImageBitmap()
    } finally {
        image.close()
    }
} catch (error: Throwable) {
    null
}

actual fun encodeAvatarAsPng(bytes: ByteArray): ByteArray {
    val image = Image.makeFromEncoded(bytes)
    try {
        require(SillyTavernPng.fitsDimensions(image.width, image.height)) { "头像尺寸过大。" }
        val data = requireNotNull(image.encodeToData(EncodedImageFormat.PNG)) { "无法生成 PNG 头像。" }
        try {
            return data.bytes
        } finally {
            data.close()
        }
    } finally {
        image.close()
    }
}
