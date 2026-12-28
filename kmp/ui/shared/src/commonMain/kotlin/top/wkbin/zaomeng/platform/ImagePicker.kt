package top.wkbin.zaomeng.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import io.github.vinceglb.filekit.extension
import io.github.vinceglb.filekit.readBytes
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * 选择一张本地图片并拷贝到应用文件目录，回调其本地文件路径。
 * 三端均使用 FileKit 原生相册/文件选择，避免持久化 content:// 授权问题。
 */
@OptIn(ExperimentalTime::class)
@Composable
fun rememberImagePicker(filesDir: Path, onPicked: (uri: String) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val launcher = rememberFilePickerLauncher(type = FileKitType.Image) { file ->
        if (file != null) {
            scope.launch {
                // FileKit 的 readBytes 与写盘都是阻塞 IO，不能跑在主线程；
                // 使用带时间戳的唯一文件名，保证更换相同扩展名图片时 URI 变化并触发图片缓存刷新，同时清理旧背景文件。
                val destination = withContext(platformIoDispatcher) {
                    runCatching {
                        val fs = FileSystem.SYSTEM
                        val extension = file.extension.ifBlank { "jpg" }
                        val stamp = Clock.System.now().toEpochMilliseconds()
                        val destination = filesDir / "chat-background-$stamp.$extension"
                        fs.createDirectories(filesDir)
                        fs.write(destination) { write(file.readBytes()) }
                        runCatching {
                            fs.list(filesDir)
                                .filter { existing ->
                                    existing != destination && existing.name.startsWith("chat-background")
                                }
                                .forEach(fs::delete)
                        }
                        destination.toString()
                    }.getOrNull()
                }
                if (destination != null) onPicked(destination)
            }
        }
    }
    return { launcher.launch() }
}
