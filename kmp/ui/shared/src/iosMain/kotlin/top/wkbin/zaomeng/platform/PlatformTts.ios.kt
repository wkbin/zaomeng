package top.wkbin.zaomeng.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.cinterop.ObjCSignatureOverride
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.darwin.NSObject

internal class IosPlatformTts : PlatformTts {
    private val synthesizer = AVSpeechSynthesizer()
    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _currentSpeakingId = MutableStateFlow<String?>(null)
    override val currentSpeakingId: StateFlow<String?> = _currentSpeakingId.asStateFlow()

    private var activeId: String? = null
    private var activeUtterance: AVSpeechUtterance? = null

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        // didStart / didFinish / didCancel 在 Kotlin 侧签名完全相同，需要显式声明 Obj-C 选择器
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didStartSpeechUtterance: AVSpeechUtterance) {
            if (didStartSpeechUtterance === activeUtterance) {
                _isSpeaking.value = true
                _currentSpeakingId.value = activeId
            }
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) {
            if (didFinishSpeechUtterance === activeUtterance) {
                _isSpeaking.value = false
                _currentSpeakingId.value = null
                activeId = null
                activeUtterance = null
            }
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) {
            // 切换到新语句时上一句的异步 didCancel 会晚到，仅在仍指向当前活跃 utterance 时才清理状态。
            if (didCancelSpeechUtterance === activeUtterance) {
                _isSpeaking.value = false
                _currentSpeakingId.value = null
                activeId = null
                activeUtterance = null
            }
        }
    }

    init {
        synthesizer.delegate = delegate
    }

    override fun speak(
        id: String,
        text: String,
        pitch: Float,
        speed: Float,
        voiceName: String,
    ) {
        val clean = cleanSpokenText(text)
        if (clean.isBlank()) return

        stop()

        activeId = id
        val utterance = AVSpeechUtterance(string = clean)
        activeUtterance = utterance
        utterance.voice = AVSpeechSynthesisVoice.voiceWithLanguage("zh-CN")
        utterance.pitchMultiplier = pitch.coerceIn(0.5f, 2.0f)
        utterance.rate = (speed * 0.5f).coerceIn(0.1f, 1.0f)

        synthesizer.speakUtterance(utterance)
        _isSpeaking.value = true
        _currentSpeakingId.value = id
    }

    override fun stop() {
        activeId = null
        activeUtterance = null
        if (synthesizer.isSpeaking()) {
            synthesizer.stopSpeakingAtBoundary(platform.AVFAudio.AVSpeechBoundary.AVSpeechBoundaryImmediate)
        }
        _isSpeaking.value = false
        _currentSpeakingId.value = null
    }

    override fun shutdown() {
        stop()
        synthesizer.delegate = null
    }
}

@Composable
actual fun rememberPlatformTts(): PlatformTts {
    val platformTts = remember { IosPlatformTts() }
    DisposableEffect(Unit) {
        onDispose {
            platformTts.shutdown()
        }
    }
    return platformTts
}
