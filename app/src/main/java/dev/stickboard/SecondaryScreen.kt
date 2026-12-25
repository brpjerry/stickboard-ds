package dev.stickboard

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import kotlin.math.roundToInt

/**
 * Hosts the keyboard on a screen other than the one the IME window is on, as an overlay without focus,
 * so the app keeps its focused text field and keeps routing input to us. See [Root] for the exception.
 */
class SecondaryScreen(private val ime: StickBoardIme, private val kc: KeyboardController, private val prefs: Prefs) :
    KeyboardView.DragHost {

    private var wm: WindowManager? = null
    private var root: View? = null
    private var preview: TextView? = null
    private var keyboard: KeyboardView? = null
    var displayId = -1
        private set

    val isShowing get() = root != null

    /** Returns false if the overlay could not be added (for example, permission missing). */
    fun show(display: Display): Boolean {
        if (root != null && displayId == display.displayId) {
            updateLayout()
            applyStyle()
            return true
        }
        hide()
        val displayCtx = ime.createDisplayContext(display)
        val ctx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayCtx.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            displayCtx
        }
        val wm = ctx.getSystemService(WindowManager::class.java)
        val view = buildViews(ctx)
        touchedBehindAt = null
        try {
            wm.addView(view, layoutParams(ctx))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't show keyboard on display ${display.displayId}", e)
            return false
        }
        this.wm = wm
        root = view
        displayId = display.displayId
        applyStyle()
        return true
    }

    fun hide() {
        val view = root ?: return
        try {
            wm?.removeViewImmediate(view)
        } catch (e: RuntimeException) {
            Log.w(TAG, "removeView failed", e)
        }
        root = null
        preview = null
        keyboard = null
        wm = null
        displayId = -1
    }

    private fun buildViews(ctx: Context): View {
        val dp = ctx.resources.displayMetrics.density
        val preview = TextView(ctx).apply {
            setTextColor(0xFFEEF0F4.toInt())
            setHintTextColor(0xFF7A808A.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
            setBackgroundColor(0xFF23262C.toInt())
        }
        this.preview = preview
        // No background here: KeyboardView paints its own, so the middle can be left see-through.
        return Root(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val keyboard = KeyboardView(ctx, kc).also { it.dragHost = this@SecondaryScreen }
            this@SecondaryScreen.keyboard = keyboard
            addView(keyboard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun screenHeight(ctx: Context): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ctx.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds.height()
        } else {
            ctx.resources.displayMetrics.heightPixels
        }

    private fun heightFor(ctx: Context): Int {
        val pct = prefs.secondaryHeightPct.coerceIn(30, 100)
        return if (pct >= 100) WindowManager.LayoutParams.MATCH_PARENT
        else screenHeight(ctx) * pct / 100
    }

    /** How far the window can move down from the top of the screen. */
    private fun freeSpace(ctx: Context, height: Int): Int =
        if (height == WindowManager.LayoutParams.MATCH_PARENT) 0 else (screenHeight(ctx) - height).coerceAtLeast(0)

    private fun yFor(ctx: Context, height: Int): Int =
        (freeSpace(ctx, height) * prefs.secondaryPosition.coerceIn(0f, 1f)).roundToInt()

    /**
     * Puts the keyboard [y] pixels down from the top of the screen in [lp]. The window reaches a little further
     * than the keyboard, so that touches that just miss the keys don't land on whatever is behind.
     */
    private fun place(ctx: Context, lp: WindowManager.LayoutParams, y: Int) {
        val height = heightFor(ctx)
        val free = freeSpace(ctx, height)
        val room = (KeyboardView.ROOM * ctx.resources.displayMetrics.density).toInt()
        val above = if (prefs.showPreview) 0 else minOf(room, y)
        val below = minOf(room, free - y)
        lp.y = y - above
        lp.height = if (free == 0) height else height + above + below
        keyboardY = y
        keyboard?.setRoom(above, below)
    }

    /** Where the keyboard itself starts, in pixels from the top of the screen. */
    private var keyboardY = 0

    private fun layoutParams(ctx: Context) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        place(ctx, this, yFor(ctx, heightFor(ctx)))
        title = "StickBoard"
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    /** Applies settings that can change while the overlay stays up. */
    private fun applyStyle() {
        preview?.visibility = if (prefs.showPreview) View.VISIBLE else View.GONE
        root?.invalidate()
    }

    private fun updateLayout() {
        val view = root ?: return
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        moveTo(view, lp, yFor(view.context, heightFor(view.context)))
    }

    private fun moveTo(view: View, lp: WindowManager.LayoutParams, y: Int) {
        val oldY = lp.y
        val oldHeight = lp.height
        place(view.context, lp, y)
        if (lp.y != oldY || lp.height != oldHeight) wm?.updateViewLayout(view, lp)
    }

    // ---- the controller's focus ----

    /** When something behind the keyboard was touched, until the controller's input comes through the app again. */
    private var touchedBehindAt: Long? = null

    /**
     * Touching something behind the keyboard, such as a launcher, makes Android send the controller's input
     * there instead of to the app and so to us. The next touch on the keyboard takes it back: the window then
     * has the focus itself and passes the input on. It stays out of the way of the app's text field.
     */
    private inner class Root(ctx: Context) : LinearLayout(ctx) {
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            // Newer versions of Android report Back this way instead of as a key.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                ime.hideKeyboard()
            }
        }

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> {
                    touchedBehindAt = SystemClock.uptimeMillis()
                    takeFocus(false)
                    return true
                }
                MotionEvent.ACTION_DOWN -> if (touchedBehindAt != null && kc.controllerPresent) takeFocus(true)
            }
            return super.dispatchTouchEvent(e)
        }

        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) ime.hideKeyboard()
                return true
            }
            return ime.onControllerKey(e) || super.dispatchKeyEvent(e)
        }

        override fun dispatchGenericMotionEvent(e: MotionEvent) =
            ime.onControllerMotion(e) || super.dispatchGenericMotionEvent(e)
    }

    /** The controller's input came through the app, so the app has the focus. */
    fun onAppHasController() {
        val touchedAt = touchedBehindAt ?: return
        // Input from around the time of the touch was still on its way to the app.
        if (SystemClock.uptimeMillis() - touchedAt < FOCUS_MOVES_MS) return
        touchedBehindAt = null
        takeFocus(false)
    }

    private fun takeFocus(on: Boolean) {
        val view = root ?: return
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        val flags = if (on) {
            // The second flag keeps this window from becoming the one the keyboard is for.
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        } else {
            lp.flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM.inv() or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (flags == lp.flags) return
        lp.flags = flags
        wm?.updateViewLayout(view, lp)
    }

    // ---- dragging (KeyboardView.DragHost) ----

    private var dragStartY = 0

    override fun canDrag(): Boolean {
        val view = root ?: return false
        return freeSpace(view.context, heightFor(view.context)) > 0
    }

    override fun onDragStart() {
        dragStartY = keyboardY
    }

    override fun onDragMove(dy: Float) {
        val view = root ?: return
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        val free = freeSpace(view.context, heightFor(view.context))
        moveTo(view, lp, (dragStartY + dy).toInt().coerceIn(0, free))
    }

    override fun onDragEnd() {
        val view = root ?: return
        val free = freeSpace(view.context, heightFor(view.context))
        if (free > 0) prefs.secondaryPosition = keyboardY.toFloat() / free
    }

    /** Shows the text around the caret, since the field itself is on the other screen. */
    fun setPreview(before: CharSequence, after: CharSequence, hint: CharSequence?) {
        val p = preview ?: return
        if (before.isEmpty() && after.isEmpty()) {
            p.text = ""
            p.hint = hint ?: ""
        } else {
            p.text = buildString {
                append(before)
                append('▏')
                append(after)
            }
        }
    }

    companion object {
        private const val TAG = "StickBoard"

        /** Longer than Android takes to move the controller's focus after a touch. */
        private const val FOCUS_MOVES_MS = 500L
    }
}
