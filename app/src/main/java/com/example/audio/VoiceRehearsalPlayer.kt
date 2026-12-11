package com.example.audio

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

class VoiceRehearsalPlayer(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = TextToSpeech(appContext, this)

    var isReady by mutableStateOf(false)
        private set
    var isSpeaking by mutableStateOf(false)
        private set
    var activeReelId by mutableStateOf<String?>(null)
        private set
    var speechRate by mutableFloatStateOf(1.0f)
        private set
    var activeCharRange by mutableStateOf<IntRange?>(null)
        private set

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = tts?.setLanguage(Locale.US)
            isReady = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isSpeaking = true
                }

                override fun onDone(utteranceId: String?) {
                    isSpeaking = false
                    activeReelId = null
                    activeCharRange = null
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isSpeaking = false
                    activeReelId = null
                    activeCharRange = null
                }

                override fun onRangeStart(
                    utteranceId: String?,
                    start: Int,
                    end: Int,
                    frame: Int
                ) {
                    activeCharRange = start until end
                }
            })
        } else {
            isReady = false
        }
    }

    fun setRate(rate: Float) {
        speechRate = rate.coerceIn(0.75f, 1.35f)
        tts?.setSpeechRate(speechRate)
    }

    fun speak(reelId: String, text: String) {
        if (!isReady || text.isBlank()) return
        tts?.setSpeechRate(speechRate)
        activeReelId = reelId
        activeCharRange = null
        isSpeaking = true
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, reelId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, reelId)
        }
    }

    fun stop() {
        tts?.stop()
        isSpeaking = false
        activeReelId = null
        activeCharRange = null
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        isReady = false
        isSpeaking = false
    }
}

@Composable
fun rememberVoiceRehearsalPlayer(): VoiceRehearsalPlayer {
    val context = LocalContext.current
    val player = remember { VoiceRehearsalPlayer(context) }
    DisposableEffect(Unit) {
        onDispose { player.shutdown() }
    }
    return player
}
