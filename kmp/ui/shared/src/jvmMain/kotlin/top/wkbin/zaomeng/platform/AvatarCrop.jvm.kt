package top.wkbin.zaomeng.platform

import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

actual fun cropAvatarBytes(bytes: ByteArray, side: Int, left: Int, top: Int): ByteArray =
    Image.makeFromEncoded(bytes).use { source ->
        val minDimension = minOf(source.width, source.height)
        require(minDimension > 0) { "所选图片无效。" }
        val safeSide = side.coerceIn(1, minDimension)
        val safeLeft = left.coerceIn(0, source.width - safeSide)
        val safeTop = top.coerceIn(0, source.height - safeSide)
        Surface.makeRasterN32Premul(512, 512).use { surface ->
            val canvas = surface.canvas
            canvas.save()
            canvas.clipRRect(RRect.makeXYWH(0f, 0f, 512f, 512f, 256f), true)
            Paint().use { paint ->
                paint.isAntiAlias = true
                canvas.drawImageRect(
                    source,
                    Rect.makeXYWH(
                        safeLeft.toFloat(),
                        safeTop.toFloat(),
                        safeSide.toFloat(),
                        safeSide.toFloat(),
                    ),
                    Rect.makeWH(512f, 512f),
                    SamplingMode.LINEAR,
                    paint,
                    true,
                )
            }
            canvas.restore()
            surface.makeImageSnapshot().use { snapshot ->
                requireNotNull(snapshot.encodeToData(EncodedImageFormat.PNG)) { "无法生成 PNG 头像。" }
                    .use { it.bytes }
            }
        }
    }
