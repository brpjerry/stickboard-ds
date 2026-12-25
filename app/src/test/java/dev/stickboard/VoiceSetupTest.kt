package dev.stickboard

import android.content.ClipboardManager
import android.os.Looper
import android.speech.RecognitionSupport
import android.widget.Button
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The settings screen asks for one thing at a time until voice typing works. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class VoiceSetupTest {
    private val screen = Robolectric.buildActivity(SettingsActivity::class.java).setup()
    private val text get() = screen.get().findViewById<TextView>(R.id.status_voice).text.toString()
    private val button get() = screen.get().findViewById<Button>(R.id.btn_voice)

    /** Leaves the screen and comes back, as after changing something elsewhere. */
    private fun comeBack() {
        screen.pause().resume()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun support(installed: Boolean) = RecognitionSupport.Builder()
        .addSupportedOnDeviceLanguage("en-US").addSupportedOnDeviceLanguage("de-DE")
        .apply { if (installed) addInstalledOnDeviceLanguage("en-US") }.build()

    // Bugs caught: 0, False positives: 0
    @Test
    fun anInterruptedPermissionPromptDoesNotLeaveTheScreen() {
        TestSpeech.install(SpeechServices.GOOGLE)
        screen.get().onRequestPermissionsResult(0, emptyArray(), intArrayOf())
        assertEquals(null, shadowOf(screen.get()).nextStartedActivity)
    }

    // Bugs caught: 0, False positives: 0
    @Test
    fun eachMissingPartIsAskedForInTurn() {
        val activity = shadowOf(screen.get())
        button.performClick()
        assertEquals("market://details?id=com.google.android.tts", activity.nextStartedActivity.dataString)

        val google = TestSpeech.install(SpeechServices.GOOGLE)
        comeBack()
        button.performClick()
        assertEquals(android.Manifest.permission.RECORD_AUDIO, activity.lastRequestedPermission.requestedPermissions.single())

        TestSpeech.allowMicrophone()
        comeBack()
        button.performClick()
        val copied = screen.get().getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text
        assertTrue("$copied", copied.endsWith("settings put secure voice_recognition_service ${google.flattenToString()}"))
        assertTrue(text, copied in text)

        TestSpeech.makeDefault(google)
        comeBack()
        TestSpeech.recognizer!!.triggerSupportResult(support(installed = false))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(text, "download your language" in text)
        assertTrue(button.isEnabled)

        comeBack()
        TestSpeech.recognizer!!.triggerSupportResult(support(installed = true))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(text, text.startsWith("✓"))
        assertEquals(false, button.isEnabled)
    }
}
