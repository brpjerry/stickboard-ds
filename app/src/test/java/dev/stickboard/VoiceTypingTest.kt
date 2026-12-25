package dev.stickboard

import android.media.AudioRecord
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.KeyEvent
import java.time.Duration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSpeechRecognizer

/** Holding the talk button, or tapping the mic key, and what ends up in the field. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "+nokeys")
class VoiceTypingTest {
    private val ime = TestIme()
    private val field = TestEditor(ime.service)

    @Before
    fun setUp() {
        TestSpeech.allowMicrophone()
        TestSpeech.install("preinstalled.speech", preinstalled = true)
        ime.open(field)
    }

    /** The recognizer in use, once its service has had the time to connect. */
    private fun speech(): ShadowSpeechRecognizer {
        ime.passTime(50)
        return TestSpeech.recognizer!!
    }

    private fun partial(words: String) = speech().triggerOnPartialResults(TestSpeech.words(words))
    private fun sentence(words: String) = speech().triggerOnSegmentResults(TestSpeech.words(words))
    private fun holdTalk() = ime.keyDown(TALK)
    private fun releaseTalk() = ime.keyUp(TALK)
    private fun tapMicKey() = ime.service.kc.press(Layouts.LETTERS.left.rows.last().single { it.type == KeyType.VOICE })

    // Bugs caught: 0, False positives: 0
    @Test
    fun wordsAppearWhileTheButtonIsHeldAndAreFinalAfterIt() {
        field.text = "Hi."
        holdTalk()
        assertTrue(ime.service.listening)
        partial("Where is")
        assertEquals("Hi. Where is", field.text)
        partial("Where is the save?")
        sentence("Where is the save point?")
        partial(" I kneed")
        assertEquals("Hi. Where is the save point? I kneed", field.text)
        releaseTalk()
        assertFalse(ime.service.listening)
        partial(" I need")
        sentence(" I need potions.")
        speech().triggerOnEndOfSegmentedSession()
        assertEquals("Hi. Where is the save point? I need potions.", field.text)
        assertNull(ime.service.voiceBanner)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun talkingAgainContinuesTheText() {
        for (words in listOf("One.", "Two.")) {
            holdTalk()
            releaseTalk()
            sentence(words)
            speech().triggerOnEndOfSegmentedSession()
        }
        assertEquals("One. Two.", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aTerminalGetsFinishedSentencesWithSpacesBetween() {
        val terminal = TestEditor(ime.service, InputType.TYPE_NULL)
        ime.open(terminal)
        for (words in listOf("List files.", "Then stop.")) {
            holdTalk()
            partial(words)
            assertFalse(words in terminal.text)
            releaseTalk()
            sentence(words)
            speech().triggerOnEndOfSegmentedSession()
        }
        assertEquals("List files. Then stop.", terminal.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun typingWhileTalkingKeepsTheWordsAndStopsListening() {
        for (key in listOf(KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_DPAD_LEFT)) {
            field.text = ""
            holdTalk()
            partial("Hello there")
            val old = speech()
            ime.press(key)
            assertFalse(ime.service.listening)
            val typed = field.text
            assertTrue(typed, typed.startsWith("Hello ther"))
            old.triggerOnSegmentResults(TestSpeech.words("Hello there friend"))
            assertEquals(typed, field.text)
            releaseTalk()
        }
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun lateWordsDoNotReachAnotherField() {
        holdTalk()
        partial("Search for")
        val other = TestEditor(ime.service)
        ime.open(other)
        assertFalse(ime.service.listening)
        sentence("Search for boots")
        assertEquals("", other.text)
        assertEquals("Search for", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theMicrophoneGoesOffWithTheKeyboardOrTheController() {
        holdTalk()
        ime.hide()
        assertFalse("hidden", ime.service.listening)

        ime.open(field)
        holdTalk()
        assertTrue(ime.service.listening)
        ime.disconnectController()
        assertFalse("disconnected", ime.service.listening)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun passwordsAreNeverDictated() {
        val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        ime.open(TestEditor(ime.service, password))
        holdTalk()
        tapMicKey()
        assertFalse(ime.service.listening)
        assertNull(TestSpeech.recognizer)
        assertNotNull(ime.service.voiceBanner)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theMicKeyTogglesAndStopsByItselfInSilence() {
        tapMicKey()
        assertTrue(ime.service.listening)
        tapMicKey()
        assertFalse(ime.service.listening)

        tapMicKey()
        ime.passTime(8_000)
        partial("Still here")
        ime.passTime(8_000)
        assertTrue(ime.service.listening)
        ime.passTime(4_000)
        assertFalse(ime.service.listening)
        assertEquals("Still here", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun repeatedWordsDoNotKeepTheMicrophoneOnInSilence() {
        tapMicKey()
        for (i in 1..4) {
            if (ime.service.listening) partial("Hello")
            ime.passTime(4_000)
        }
        assertFalse(ime.service.listening)
        assertEquals("Hello", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun wordsTheServiceIsUnsureOfAreShownToo() {
        holdTalk()
        speech().triggerOnPartialResults(
            TestSpeech.words("I need").apply {
                putStringArrayList("android.speech.extra.UNSTABLE_TEXT", arrayListOf(" potions"))
            },
        )
        assertEquals("I need potions", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aMessageGoesAwayOnceTheUserTypes() {
        holdTalk()
        speech().triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertNotNull(ime.service.voiceBanner)
        ime.press(KeyEvent.KEYCODE_BUTTON_Y)
        assertNull(ime.service.voiceBanner)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    @Config(shadows = [NoMicrophone::class])
    fun aMicrophoneThatDoesNotWorkIsReported() {
        holdTalk()
        assertFalse(ime.service.listening)
        assertEquals("Can't use the microphone", ime.service.voiceBanner)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun aFailureIsExplainedOnlyWhenNothingWasHeard() {
        holdTalk()
        speech().triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertNotNull(ime.service.voiceBanner)
        ime.passTime(5_000)
        assertNull(ime.service.voiceBanner)
        releaseTalk()

        holdTalk()
        partial("Hello")
        speech().triggerOnError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        assertFalse(ime.service.listening)
        assertNull(ime.service.voiceBanner)
        assertEquals("Hello", field.text)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun theRequestNamesThePlainSystemLanguage() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("en-US-u-mu-celsius"))
            holdTalk()
            assertEquals("en-US", TestSpeech.request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
            assertTrue(TestSpeech.request.hasExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE))
        } finally {
            Locale.setDefault(saved)
        }
    }

    private companion object {
        const val TALK = KeyEvent.KEYCODE_BUTTON_THUMBR
    }
}

/** A device without a microphone that works. */
@Implements(AudioRecord::class)
class NoMicrophone {
    @Implementation
    fun getState() = AudioRecord.STATE_UNINITIALIZED
}

/** Android 12 and older can't hand audio to a speech service, so the service records and stops after a sentence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class VoiceInputBeforeAndroid13Test {
    private val heard = mutableListOf<String>()
    private val voice: VoiceInput = VoiceInput(RuntimeEnvironment.getApplication(), object : VoiceInput.Host {
        override fun onVoiceStart() { heard += "" }
        override fun onHeard(done: String, live: String): Boolean {
            heard[heard.lastIndex] = done + live
            return true
        }
        override fun onVoiceChanged() = Unit
    })

    private fun speech(): ShadowSpeechRecognizer {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        return TestSpeech.recognizer!!
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun listeningGoesOnAfterEachSentenceWhileTheButtonIsHeld() {
        TestSpeech.allowMicrophone()
        TestSpeech.install("preinstalled.speech", preinstalled = true)
        voice.start(handsFree = false)
        assertFalse(speech().lastRecognizerIntent.hasExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE))
        speech().triggerOnResults(TestSpeech.words("One."))
        assertTrue(voice.listening)
        speech().triggerOnPartialResults(TestSpeech.words("Two"))
        voice.finish()
        speech().triggerOnResults(TestSpeech.words("Two."))
        assertEquals(listOf("One.", "Two."), heard)
        assertFalse(voice.listening)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun silenceAfterASentenceIsNotAFailure() {
        TestSpeech.allowMicrophone()
        TestSpeech.install("preinstalled.speech", preinstalled = true)
        voice.start(handsFree = true)
        speech().triggerOnResults(TestSpeech.words("One."))
        speech().triggerOnError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        assertFalse(voice.listening)
        assertNull(voice.banner)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun missingSetupIsExplainedInsteadOfListening() {
        voice.start(handsFree = false)
        assertTrue(voice.banner!!, "microphone" in voice.banner!!)
        TestSpeech.allowMicrophone()
        voice.start(handsFree = false)
        assertTrue(voice.banner!!, "setup" in voice.banner!!)
        assertFalse(voice.listening)
    }
}

/** Which of the installed speech services is used. */
@RunWith(RobolectricTestRunner::class)
class SpeechServicesTest {
    private fun find() = SpeechServices.find(RuntimeEnvironment.getApplication())

    // Bugs caught: 0, False positives: 0
    @Test
    fun theDefaultComesFirstThenOneThatCameWithTheDeviceThenGoogles() {
        TestSpeech.install("some.assistant")
        assertNull("an assistant can't take dictation", find())

        val google = TestSpeech.install(SpeechServices.GOOGLE)
        assertEquals(google, find()!!.component)
        assertFalse(find()!!.trusted)

        val preinstalled = TestSpeech.install("preinstalled.speech", preinstalled = true)
        assertEquals(preinstalled, find()!!.component)
        assertTrue(find()!!.trusted)

        TestSpeech.makeDefault(google)
        assertEquals(google, find()!!.component)
        assertTrue(find()!!.trusted)
    }
}
