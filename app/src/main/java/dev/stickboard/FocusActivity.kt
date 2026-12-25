package dev.stickboard

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/**
 * Closes at once without showing anything. Android sends the controller's input to the screen that was used last,
 * and opening an activity counts, so this moves it to another screen without a touch there. The app on that
 * screen is paused for a moment, about 50 ms on a Retroid Pocket Duo, and keeps its text field.
 */
class FocusActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }

    companion object {
        fun moveControllerTo(displayId: Int, context: Context) {
            val intent = Intent(context, FocusActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
            )
            try {
                context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
            } catch (e: RuntimeException) {
                Log.w("StickBoard", "Can't move the controller to display $displayId", e)
            }
        }
    }
}
