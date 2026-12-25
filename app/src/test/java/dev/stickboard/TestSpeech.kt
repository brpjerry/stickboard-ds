package dev.stickboard

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSpeechRecognizer

/** The device's speech services, and what the one in use hears. Needs Robolectric. */
object TestSpeech {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    fun allowMicrophone() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)

    fun install(packageName: String, preinstalled: Boolean = false): ComponentName {
        val service = ServiceInfo().apply {
            this.packageName = packageName
            name = "$packageName.Recognizer"
            applicationInfo = ApplicationInfo().apply {
                this.packageName = packageName
                if (preinstalled) flags = ApplicationInfo.FLAG_SYSTEM
            }
        }
        val component = ComponentName(packageName, service.name)
        shadowOf(app.packageManager).apply {
            addOrUpdateService(service)
            addIntentFilterForService(component, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        }
        return component
    }

    fun makeDefault(component: ComponentName) {
        Settings.Secure.putString(app.contentResolver, SpeechServices.DEFAULT_SETTING, component.flattenToString())
    }

    /** The recognizer that was created last, if any. */
    val recognizer: ShadowSpeechRecognizer? get() = ShadowSpeechRecognizer.getLatestSpeechRecognizer()?.let { shadowOf(it) }

    val request: Intent get() = recognizer!!.lastRecognizerIntent

    fun words(vararg best: String) =
        Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*best)) }
}
