package dev.stickboard

import android.content.Context
import android.hardware.input.InputManager
import android.os.Binder
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethod
import android.view.inspector.WindowInspector
import java.time.Duration
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.InputDeviceBuilder
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * The keyboard service on screen, with a controller to press. Editors attach the way Android
 * attaches them, so the service sees the framework's own callbacks. Needs Robolectric, with the
 * "+nokeys" qualifier so that Android offers an on-screen keyboard at all.
 */
class TestIme {
    val prefs = Prefs(RuntimeEnvironment.getApplication())
    val service: StickBoardIme = Robolectric.buildService(StickBoardIme::class.java).create().get()
    private val input: InputMethod = service.onCreateInputMethodInterface()
    private val inputManager =
        shadowOf(RuntimeEnvironment.getApplication().getSystemService(InputManager::class.java))

    /** The connected controllers by device id, each with its axes as last reported. */
    private val controllers = LinkedHashMap<Int, MotionEvent.PointerCoords>()

    init {
        // Android's own virtual keyboard, always the first device. Android relies on that when others disconnect.
        inputManager.addInputDevice(InputDeviceBuilder.newBuilder().setId(VIRTUAL_KEYBOARD).build())
        connectController(CONTROLLER)
        // Frames take time, as on a device; by default Robolectric runs them all at once.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS))
        // Android hands the window its token over binder; there is no public way to set it.
        ReflectionHelpers.callInstanceMethod<Any?>(
            service.window, "setToken", ClassParameter.from(IBinder::class.java, Binder()),
        )
    }

    /** Focuses [editor] and shows the keyboard for it. */
    fun open(editor: TestEditor) {
        editor.ime = this
        input.startInput(editor, editor.info)
        if (!service.isInputViewShown) service.showWindow(true)
        passTime(0)
    }

    /** What an app's restartInput does, for example after it set the field's text itself. */
    fun restart(editor: TestEditor) = input.restartInput(editor, editor.info)

    /** The field stops using the keyboard, while the keyboard's window is still up. */
    fun finishInputView() = service.onFinishInputView(false)

    fun hide() {
        service.hideWindow()
        passTime(0)
    }

    /** Lets [ms] pass and runs what is due, a frame at a time so that none are skipped. */
    fun passTime(ms: Long) {
        val looper = shadowOf(Looper.getMainLooper())
        for (step in (FRAME_MS..ms step FRAME_MS)) looper.idleFor(Duration.ofMillis(FRAME_MS))
        looper.idleFor(Duration.ofMillis(ms % FRAME_MS))
    }

    /**
     * The window that has the controller's focus, if that isn't the app's. What the app's window gets goes to
     * the keyboard service first.
     */
    var focused: View? = null

    fun keyDown(code: Int, repeat: Int = 0, controller: Int = CONTROLLER) {
        val event = key(KeyEvent.ACTION_DOWN, code, repeat, controller)
        focused?.dispatchKeyEvent(event) ?: service.onKeyDown(code, event)
        passTime(0)
    }

    fun keyUp(code: Int) {
        val event = key(KeyEvent.ACTION_UP, code, 0, CONTROLLER)
        focused?.dispatchKeyEvent(event) ?: service.onKeyUp(code, event)
        passTime(0)
    }

    fun press(code: Int) {
        keyDown(code)
        keyUp(code)
    }

    /** Touches the window with [root] at ([x], [y]) and lets go. */
    fun tap(root: View, x: Float, y: Float) {
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) touch(root, action, x, y)
    }

    fun touch(root: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        root.dispatchTouchEvent(event)
        event.recycle()
        passTime(0)
    }

    /** The one keyboard on any screen. */
    val keyboard: KeyboardView get() =
        WindowInspector.getGlobalWindowViews().flatMap { it.all() }.filterIsInstance<KeyboardView>().single()

    private fun key(action: Int, code: Int, repeat: Int, controller: Int): KeyEvent {
        val now = SystemClock.uptimeMillis()
        return KeyEvent(now, now, action, code, repeat, 0, controller, 0, 0, InputDevice.SOURCE_GAMEPAD)
    }

    /** Connects a controller with everything at rest. Android gives one that comes back a new [id]. */
    fun connectController(id: Int) {
        val sources = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK
        val controller = InputDeviceBuilder.newBuilder().setId(id).setSources(sources)
        for (axis in STICKS) controller.addMotionRange(axis, InputDevice.SOURCE_JOYSTICK, -1f, 1f, 0f, 0f, 0f)
        inputManager.addInputDevice(controller.build())
        controllers[id] = MotionEvent.PointerCoords()
    }

    /** Android tells apps which controller is gone, but sends no release for what was held on it. */
    fun disconnectController(id: Int = CONTROLLER) {
        controllers -= id
        // Robolectric only drops the device. Pass on the list of those left, as Android's input service does.
        val left = (listOf(VIRTUAL_KEYBOARD) + controllers.keys).flatMap { listOf(it, 0) }.toIntArray()
        val manager = ReflectionHelpers.callStaticMethod<Any>(
            Class.forName("android.hardware.input.InputManagerGlobal"), "getInstance",
        )
        ReflectionHelpers.callInstanceMethod<Any?>(
            manager, "onInputDevicesChanged", ClassParameter.from(IntArray::class.java, left),
        )
        passTime(FRAME_MS) // The news waits for a redraw that is due.
    }

    /** Reports a controller's axes with [changes] applied; the others keep their last value, as on a real one. */
    fun move(vararg changes: Pair<Int, Float>, controller: Int = CONTROLLER) {
        val axes = controllers.getValue(controller)
        for ((axis, value) in changes) axes.setAxisValue(axis, value)
        val now = SystemClock.uptimeMillis()
        val pointer = MotionEvent.PointerProperties().apply { id = 0 }
        val event = MotionEvent.obtain(
            now, now, MotionEvent.ACTION_MOVE, 1, arrayOf(pointer), arrayOf(axes),
            0, 0, 1f, 1f, controller, 0, InputDevice.SOURCE_JOYSTICK, 0,
        )
        focused?.dispatchGenericMotionEvent(event) ?: service.onGenericMotionEvent(event)
        event.recycle()
        passTime(0)
    }

    companion object {
        /** The controller that is connected from the start. */
        const val CONTROLLER = 7
        private const val VIRTUAL_KEYBOARD = -1
        private const val FRAME_MS = 16L
        private val STICKS = intArrayOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)
    }
}

fun View.all(): Sequence<View> = sequence {
    yield(this@all)
    if (this@all is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).all())
}

/** Adds a second screen and lets the keyboard draw on it. Returns its id. */
fun addScreen(): Int {
    ShadowSettings.setCanDrawOverlays(true)
    return ShadowDisplayManager.addDisplay("w620dp-h540dp")
}

/** A text field in an app. [text] is what it holds; the lists record what else the keyboard sent it. */
class TestEditor(
    context: Context,
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    imeOptions: Int = 0,
) : BaseInputConnection(View(context), true) {
    val info = EditorInfo().apply {
        this.inputType = inputType
        this.imeOptions = imeOptions
    }
    lateinit var ime: TestIme
    val arrows = mutableListOf<Int>()
    val otherKeys = mutableListOf<Int>()
    val actions = mutableListOf<Int>()

    /** Makes the app set the text again after each change, which restarts input. */
    var setsTextAgain = false

    var text: String
        get() = editable.toString()
        set(value) {
            editable!!.replace(0, editable!!.length, value)
            setSelection(value.length, value.length)
        }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) (if (event.keyCode in DPAD) arrows else otherKeys) += event.keyCode
        return true
    }

    override fun performEditorAction(actionCode: Int): Boolean {
        actions += actionCode
        return true
    }

    override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
        super.commitText(text, newCursorPosition)
        if (setsTextAgain) {
            this.text = this.text
            ime.restart(this)
        }
        return true
    }

    private companion object {
        val DPAD = KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
    }
}
