package dev.stickboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.speech.RecognitionService
import java.util.Locale

/** The apps on this device that turn speech into text. */
object SpeechServices {
    /** Google's speech app, "Speech Recognition & Synthesis" on the Play Store. */
    const val GOOGLE = "com.google.android.tts"

    /** The setting that holds the default service. It has no public constant, and no settings screen on many devices. */
    const val DEFAULT_SETTING = "voice_recognition_service"

    /**
     * [trusted] tells whether Android lets the service hear anything. It only does for services that came with
     * the device and for the default one. Others get silence, and refuse audio that is handed to them.
     */
    class Found(val component: ComponentName, val trusted: Boolean)

    /** The service to use for voice typing, or null if there is none. */
    fun find(context: Context): Found? {
        val services = context.packageManager
            .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).map { it.serviceInfo }
        val default = Settings.Secure.getString(context.contentResolver, DEFAULT_SETTING)
            ?.let(ComponentName::unflattenFromString)
        services.firstOrNull { ComponentName(it.packageName, it.name) == default }
            ?.let { return Found(ComponentName(it.packageName, it.name), trusted = true) }
        services.firstOrNull { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            ?.let { return Found(ComponentName(it.packageName, it.name), trusted = true) }
        // Not just any other app: assistants register a service too, without being able to take dictation.
        return services.firstOrNull { it.packageName == GOOGLE }
            ?.let { Found(ComponentName(it.packageName, it.name), trusted = false) }
    }

    /** The system language, without extras such as the preferred temperature unit, which services don't expect. */
    fun language(): String = Locale.getDefault().stripExtensions().toLanguageTag()
}
