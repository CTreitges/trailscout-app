package de.ctreitges.locuscraft.guide

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import de.ctreitges.locuscraft.navigation.Announcement
import java.util.Locale

/**
 * Deutsche Sprachausgabe über die Android-TTS, offline bevorzugt: von den deutschen Stimmen wird eine ohne Netz gewählt,
 * falls vorhanden. Jede Ansage steht im Log (Tag `LcNav`, „Ansage …“), auch wenn keine Stimme da ist — so lässt sich die
 * Führung im Container ohne Ton prüfen. Während einer Ansage wird andere Musik leiser (Audio-Fokus „duck“). Bei
 * einem Anruf oder verweigertem Fokus bleiben Stimme und Warnton still; die Ansage verfällt, nachgeholt wäre sie falsch.
 * [onIdle] meldet das Ende der letzten Ansage (aus einem eigenen Thread; Hilfe: „Vorlesen“ ist fertig).
 * [beep] = kurzer Warnton (Track verlassen), damit es auch bei leiser Stimme auffällt.
 */
// Context7: Android TextToSpeech (speak mit utteranceId, setAudioAttributes, setLanguage → LANG_MISSING_DATA/
// LANG_NOT_SUPPORTED, Voice.isNetworkConnectionRequired; Manifest <queries> TTS_SERVICE ab Android 11).
class Speaker(context: Context, private val onIdle: () -> Unit = {}, private val onStatus: (VoiceStatus) -> Unit) : Announcer {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            // „Nur leiser“ (CAN_DUCK) ist kein Grund aufzuhören, ein Anruf schon.
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) fallSilent()
        }
        .build()
    private val queue = SpeechQueue()
    private var counter = 0
    private val tones = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME) }.getOrNull()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> onInit(status) }

    private fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "Sprachausgabe nicht verfügbar (Status $status)")
            queue.unavailable()
            onStatus(VoiceStatus.MISSING)
            return
        }
        val language = tts.setLanguage(Locale.GERMANY)
        if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "Keine deutsche Stimme (setLanguage $language)")
            queue.unavailable()
            onStatus(VoiceStatus.MISSING)
            return
        }
        // Offline-Stimme bevorzugen: unterwegs gibt es oft kein Netz.
        runCatching {
            tts.voices?.filter { it.locale.language == "de" && !it.isNetworkConnectionRequired }
                ?.maxByOrNull { it.quality }
                ?.let { tts.voice = it }
        }
        tts.setAudioAttributes(attributes)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = release()
            @Deprecated("Pflicht-Override", ReplaceWith("release()"))
            override fun onError(utteranceId: String?) = release()
        })
        onStatus(VoiceStatus.READY)
        queue.becameReady().forEach(::speak) // was vor dem Start der Stimme kam (z. B. „Navigation gestartet“)
    }

    /**
     * Ansagen in Reihenfolge; eine neue Aktualisierung verdrängt nichts (QUEUE_ADD), Ansagen sind kurz. Vor dem Start
     * der Stimme warten sie ([SpeechQueue]).
     */
    override fun say(announcements: List<Announcement>) {
        for (a in announcements) {
            Log.i(TAG, "Ansage ${a.kind}: ${a.text}")
            queue.offer(a.text).forEach(::speak)
        }
    }

    private fun speak(text: String) {
        queue.started()
        if (!maySpeak()) {
            Log.i(TAG, "Ansage verfällt: Anruf oder Audio-Fokus verweigert")
            release()
            return
        }
        if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, "nav-${counter++}") != TextToSpeech.SUCCESS) release()
    }

    /** Internet-Anrufe halten den Fokus nicht immer so, dass unsere Anfrage scheitert, darum zählt auch der Anruf-Zustand. */
    private fun maySpeak() =
        audio.mode == AudioManager.MODE_NORMAL && audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    /** Fokus mitten in der Ansage verloren: sofort still, auch die wartenden Ansagen verfallen. */
    private fun fallSilent() {
        tts.stop()
        queue.dropped()
        release()
    }

    /** Folgt der Stimme: im Anruf oder bei verweigertem Fokus kein Ton. Gibt den Fokus selbst zurück, falls keine Ansage folgt. */
    fun beep() {
        queue.started()
        if (maySpeak()) tones?.startTone(ToneGenerator.TONE_PROP_BEEP2, BEEP_MS) else Log.i(TAG, "Kein Warnton: Anruf oder Audio-Fokus verweigert")
        release()
    }

    /** Musik erst wieder laut, wenn die letzte wartende Ansage fertig ist (nicht zwischen zwei Ansagen). */
    private fun release() {
        if (!queue.finished()) return
        audio.abandonAudioFocusRequest(focus)
        onIdle()
    }

    override fun shutdown() {
        tts.stop()
        tts.shutdown()
        tones?.release()
        audio.abandonAudioFocusRequest(focus)
    }

    private companion object {
        const val TAG = "LcNav"
        const val TONE_VOLUME = 90
        const val BEEP_MS = 400
    }
}

/** Was eine Stimme kann: Ansagen sprechen und freigeben ([Speaker]; im Test eine Attrappe). Name nicht „Voice“ (android.speech.tts.Voice). */
interface Announcer {
    fun say(announcements: List<Announcement>)
    fun shutdown()
}
