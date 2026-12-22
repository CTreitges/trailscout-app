package de.ctreitges.locuscraft.guide

import android.app.Application
import android.media.AudioManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.ctreitges.locuscraft.navigation.Announcement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import org.robolectric.shadows.ShadowToneGenerator
import org.robolectric.util.ReflectionHelpers
import java.util.Locale

/** Prüfbericht TF-SAFE: Die Navigation sprach in einen laufenden Anruf, weil niemand auf den Audio-Fokus achtete. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SpeakerFocusTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val audio = app.getSystemService(AudioManager::class.java)
    private var idle = 0

    @Before
    fun germanVoice() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.GERMANY)
        audio.mode = AudioManager.MODE_NORMAL
    }

    @After
    fun forgetTones() = ShadowToneGenerator.reset()

    /** [ready] = false: die Stimme startet noch, Ansagen warten. */
    private fun speaker(ready: Boolean = true): Speaker {
        val speaker = Speaker(app, onIdle = { idle++ }) {}
        if (ready) startVoice()
        return speaker
    }

    private fun startVoice() {
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.SUCCESS)
    }

    private fun spoken(): List<String> = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).spokenTextList

    private fun Speaker.say(text: String) = say(listOf(Announcement(Announcement.Kind.START, text)))

    @Test
    fun speaksWhenNothingElseNeedsTheSpeaker() {
        speaker().say("Jetzt links abbiegen.")
        assertEquals(listOf("Jetzt links abbiegen."), spoken())
    }

    @Test
    fun refusedFocusDropsTheAnnouncementForGood() {
        val speaker = speaker()
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        speaker.say("Jetzt links abbiegen.")
        assertEquals(emptyList<String>(), spoken())
        assertEquals("„Vorlesen“ in der Hilfe darf nicht hängen bleiben", 1, idle)

        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        speaker.say("Jetzt rechts abbiegen.")
        assertEquals("die alte Ansage wird nicht nachgeholt", listOf("Jetzt rechts abbiegen."), spoken())
    }

    /** Internet-Anrufe halten den Fokus nicht immer so, dass unsere Anfrage scheitert: dann entscheidet der Anruf-Zustand. */
    @Test
    fun staysSilentWhileACallRingsOrRuns() {
        val speaker = speaker()
        for (mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) {
            audio.mode = mode
            speaker.say("Ansage im Anruf $mode")
        }
        assertEquals(emptyList<String>(), spoken())
        audio.mode = AudioManager.MODE_NORMAL
        speaker.say("Jetzt rechts abbiegen.")
        assertEquals(listOf("Jetzt rechts abbiegen."), spoken())
    }

    private fun tones() = ShadowToneGenerator.getPlayedTones().size

    @Test
    fun theWarningToneFollowsTheVoice() {
        val speaker = speaker()
        speaker.beep()
        assertEquals("ohne Anruf wie bisher", 1, tones())
        for (mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) {
            audio.mode = mode
            speaker.beep()
            assertEquals("Anruf $mode", 1, tones())
        }
        audio.mode = AudioManager.MODE_NORMAL
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        speaker.beep()
        assertEquals("Fokus verweigert", 1, tones())
    }

    /** Ohne deutsche Stimme folgt auf den Ton keine Ansage, die den Fokus zurückgäbe: Musik bliebe für immer leise. */
    @Test
    fun theWarningToneAloneGivesTheFocusBack() {
        speaker(ready = false).beep()
        assertEquals(1, tones())
        assertNotNull("Musik wird wieder laut", shadowOf(audio).lastAbandonedAudioFocusRequest)
    }

    @Test
    fun announcementsWaitingForTheVoiceAlsoExpireDuringACall() {
        val speaker = speaker(ready = false)
        speaker.say("Navigation gestartet.")
        audio.mode = AudioManager.MODE_IN_CALL
        startVoice()
        audio.mode = AudioManager.MODE_NORMAL
        speaker.say("Jetzt links abbiegen.")
        assertEquals(listOf("Jetzt links abbiegen."), spoken())
    }

    /** Ein Anruf mitten in der Ansage: sofort still. Wer nur kurz lauter sein will, unterbricht nicht. */
    @Test
    fun aCallStartingMidSentenceStopsTheVoice() {
        val speaker = speaker()
        speaker.say("In 500 Metern links abbiegen, dann dem Weg folgen.")
        val tts = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        // Der Getter ist in Android versteckt.
        val listener: AudioManager.OnAudioFocusChangeListener? =
            ReflectionHelpers.callInstanceMethod(shadowOf(audio).lastAudioFocusRequest.audioFocusRequest, "getOnAudioFocusChangeListener")
        listener?.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals("nur leiser: weitersprechen", false, tts.isStopped)
        listener?.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(true, tts.isStopped)
        assertEquals(1, idle)
    }
}
