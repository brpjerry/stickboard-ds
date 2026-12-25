package dev.stickboard

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Keyboard state shared by every view that draws it, plus the Steam Deck style controller
 * scheme: each stick drives a cursor on its own half, and the matching trigger types the key
 * under that cursor.
 */
class KeyboardController(private val ime: StickBoardIme, private val prefs: Prefs) {

    enum class Shift { OFF, ONCE, LOCK }

    var symbols = false
        private set
    var shift = Shift.OFF
        private set
    private var autoShifted = false
    private var lastShiftTap = 0L

    val layout
        get() = when {
            symbols -> Layouts.SYMBOLS
            prefs.numberRow -> Layouts.LETTERS
            else -> Layouts.LETTERS_NO_NUMBERS
        }

    /** Cursor positions per side (0 = left, 1 = right), normalized to that half. */
    val cursorX = floatArrayOf(HOME_X[0], HOME_X[1])
    val cursorY = floatArrayOf(0.5f, 0.5f)
    var activeSide = 0
        private set
    var cursorsVisible = false
    var controllerPresent = false
        private set

    var enterLabel = "↵"
        private set

    val transparentMiddle get() = prefs.transparentMiddle

    /** Set by the IME: Select moves the keyboard between screens instead of opening the picker. */
    var dualScreen = false

    /** Half width / half height in pixels, so the cursor moves at the same speed in x and y. */
    var halfAspect = 1f

    private val views = LinkedHashSet<View>()
    private val handler = Handler(Looper.getMainLooper())

    init {
        // Redraw straight away when a setting changes, e.g. while dragging a slider in settings.
        prefs.onChange { invalidate() }
    }

    val keyboardWidthPct get() = prefs.keyboardWidthPct.coerceIn(Prefs.MIN_KEYBOARD_WIDTH, 100)

    // ---- views ----

    fun attach(v: View) {
        views += v
    }

    fun detach(v: View) {
        views -= v
    }

    fun invalidate() = views.forEach { it.invalidate() }

    private val flashed = arrayOfNulls<Key>(2)
    private val clearFlash = Runnable { flashed.fill(null); invalidate() }

    fun isFlashed(key: Key) = flashed[0] === key || flashed[1] === key

    fun hoveredKey(side: Int): Key? = if (cursorsVisible) aimedKey(side) else null

    /** The key a trigger press on [side] would type right now. */
    private fun aimedKey(side: Int): Key? {
        if (prefs.trackpadMode) {
            // Let go of the stick and pull the trigger at the same moment: the stick often reaches
            // center first. Type what was aimed at just before, as a trackpad lift would.
            if (TrackpadMapping.isResting(stickX[side], stickY[side]) &&
                SystemClock.uptimeMillis() - lastAimedAt[side] < RELEASE_GRACE_MS
            ) {
                lastAimed[side]?.let { return it }
            }
            sticky[side]?.let { return it }
        }
        return layout.half(side).keyAt(cursorX[side], cursorY[side])
    }

    /** Whether the cursor on [side] is sitting at rest (trackpad mode, stick centered). */
    fun cursorResting(side: Int) = prefs.trackpadMode && TrackpadMapping.isResting(stickX[side], stickY[side])

    // ---- editor lifecycle ----

    /** Input type of the field that the layer, shift and cursors were set up for. */
    private var inputType = InputType.TYPE_NULL

    /**
     * Sets the keyboard up for a field. [restarting] means it is the same field as before: apps
     * restart input whenever they set the text themselves, which can be after every character, so
     * everything stays where the user has it unless the field now wants other input.
     */
    fun onStartInput(info: EditorInfo, restarting: Boolean) {
        if (!restarting || info.inputType != inputType) startFresh(info.inputType)
        enterLabel = enterLabelFor(info)
        updateAutoCap()
        invalidate()
    }

    private fun startFresh(newInputType: Int) {
        inputType = newInputType
        val cls = newInputType and InputType.TYPE_MASK_CLASS
        symbols = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        shift = Shift.OFF
        autoShifted = false
        controllerPresent = gamepadConnected()
        cursorsVisible = controllerPresent
        recenter()
    }

    private fun recenter() {
        for (s in 0..1) {
            stickX[s] = 0f
            stickY[s] = 0f
            sticky[s] = null
            lastAimed[s] = null
            when (prefs.cursorMode) {
                Prefs.CursorMode.TRACKPAD -> applyTrackpad(s) // a centered stick points at the middle of the half
                Prefs.CursorMode.CONSOLE -> selectHome(s)
                Prefs.CursorMode.RELATIVE -> {
                    cursorX[s] = HOME_X[s]
                    cursorY[s] = layout.half(s).rowCenterOf(HOME_KEYS[s]) ?: 0.5f
                }
            }
        }
        console.reset()
    }

    private fun enterLabelFor(info: EditorInfo): String {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return "↵"
        info.actionLabel?.let { if (it.isNotBlank()) return it.toString() }
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "Done"
            EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
            else -> "↵"
        }
    }

    /** Turns shift on at the start of a sentence when the editor asks for it, and back off when not. */
    fun updateAutoCap() {
        val wanted = ime.capsModeActive()
        if (wanted && shift == Shift.OFF) {
            shift = Shift.ONCE
            autoShifted = true
            invalidate()
        } else if (!wanted && shift == Shift.ONCE && autoShifted) {
            shift = Shift.OFF
            autoShifted = false
            invalidate()
        }
    }

    // ---- key actions ----

    fun press(key: Key, haptic: Boolean = true) {
        when (key.type) {
            KeyType.CHAR -> {
                val text = if (shift != Shift.OFF) key.shifted ?: key.text.uppercase() else key.text
                ime.commit(text)
                if (shift == Shift.ONCE) {
                    shift = Shift.OFF
                    autoShifted = false
                }
                updateAutoCap()
            }
            KeyType.SPACE -> {
                ime.commit(" ")
                updateAutoCap()
            }
            KeyType.BACKSPACE -> {
                ime.backspace()
                updateAutoCap()
            }
            KeyType.ENTER -> {
                ime.enter()
                updateAutoCap()
            }
            KeyType.VOICE -> ime.toggleVoice()
            KeyType.SHIFT -> toggleShift()
            KeyType.LAYER -> {
                symbols = !symbols
                sticky.fill(null)
                lastAimed.fill(null)
                if (prefs.trackpadMode) for (s in 0..1) applyTrackpad(s)
                if (prefs.cursorMode == Prefs.CursorMode.CONSOLE) for (s in 0..1) snapToKey(s)
            }
        }
        if (haptic) ime.haptic()
        invalidate()
    }

    private fun toggleShift() {
        val now = SystemClock.uptimeMillis()
        shift = when {
            shift == Shift.ONCE && !autoShifted && now - lastShiftTap < DOUBLE_TAP_MS -> Shift.LOCK
            shift == Shift.OFF -> Shift.ONCE
            else -> Shift.OFF
        }
        autoShifted = false
        lastShiftTap = now
    }

    /** Types the key under one side's cursor. */
    private fun typeSide(side: Int) {
        activeSide = side
        cursorsVisible = true
        val key = aimedKey(side) ?: return
        flashed[side] = key
        handler.removeCallbacks(clearFlash)
        handler.postDelayed(clearFlash, FLASH_MS)
        press(key)
    }

    private fun pressType(type: KeyType) {
        val key = Key("", type, text = if (type == KeyType.SPACE) " " else "")
        press(key)
    }

    fun hapticOnly() = ime.haptic()

    fun onTouchStart() {
        if (cursorsVisible) {
            cursorsVisible = false
            invalidate()
        }
    }

    // ---- gamepad ----

    private fun gamepadConnected(): Boolean = InputDevice.getDeviceIds().any { id ->
        val d = InputDevice.getDevice(id) ?: return@any false
        d.supportsSource(InputDevice.SOURCE_GAMEPAD) || d.supportsSource(InputDevice.SOURCE_JOYSTICK)
    }

    private fun markController() {
        controllerPresent = true
        if (!cursorsVisible) {
            cursorsVisible = true
            invalidate()
        }
    }

    /** Returns true if the key was handled. Only called for keys coming from a gamepad. */
    fun onGamepadKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val repeat = event.repeatCount > 0
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2 -> if (!repeat && triggers[0].keyDown(event.deviceId)) trigger(0)
            KeyEvent.KEYCODE_BUTTON_R2 -> if (!repeat && triggers[1].keyDown(event.deviceId)) trigger(1)
            KeyEvent.KEYCODE_BUTTON_L1 -> if (!repeat) shoulder(0)
            KeyEvent.KEYCODE_BUTTON_R1 -> if (!repeat) shoulder(1)
            KeyEvent.KEYCODE_BUTTON_THUMBL -> if (!repeat) typeSide(0)
            KeyEvent.KEYCODE_BUTTON_THUMBR -> if (!repeat) {
                talkingOn = event.deviceId
                ime.haptic()
                ime.startVoice(handsFree = false)
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> if (!repeat) typeSide(activeSide)
            KeyEvent.KEYCODE_BUTTON_X -> pressType(KeyType.BACKSPACE)
            KeyEvent.KEYCODE_BUTTON_Y -> pressType(KeyType.SPACE)
            KeyEvent.KEYCODE_BUTTON_START -> if (!repeat) pressType(KeyType.ENTER)
            KeyEvent.KEYCODE_BUTTON_B -> if (!repeat) ime.hideKeyboard()
            KeyEvent.KEYCODE_BUTTON_SELECT -> if (!repeat) ime.onSelectButton()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                // Android repeats a held key; leave that to the axis if it is already repeating.
                val moves = if (repeat) keyCode != repeatingArrow else dpad.getValue(keyCode).keyDown(event.deviceId)
                if (moves) ime.sendArrow(keyCode)
            }
            else -> return false
        }
        markController()
        return true
    }

    fun onGamepadKeyUp(keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2 -> triggers[0].keyUp()
            KeyEvent.KEYCODE_BUTTON_R2 -> triggers[1].keyUp()
            KeyEvent.KEYCODE_BUTTON_THUMBR -> stopTalking()
            else -> dpad[keyCode]?.keyUp()
        }
    }

    /** The controller on which the talk button is held. */
    private var talkingOn: Int? = null

    private fun stopTalking() {
        if (talkingOn == null) return
        talkingOn = null
        ime.finishVoice()
    }

    /** Voice typing: what the keyboard should say about it, and whether the microphone is on. */
    val voiceBanner get() = ime.voiceBanner
    val listening get() = ime.listening

    // Sticks, triggers and D-pad as last reported. Axes are those of axisDevice, the last one to report any.
    private var axisDevice = 0
    private val stickX = FloatArray(2)
    private val stickY = FloatArray(2)
    private val triggers = Array(2) { HeldButton() }
    private val dpad = listOf(
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
    ).associateWith { HeldButton() }

    /** D-pad directions held on the axis. */
    private var hat = emptySet<Int>()

    fun onJoystickMotion(ev: MotionEvent): Boolean {
        if (ev.actionMasked != MotionEvent.ACTION_MOVE) return false
        val dev = ev.device
        val zRz = dev == null ||
            (dev.getMotionRange(MotionEvent.AXIS_Z) != null && dev.getMotionRange(MotionEvent.AXIS_RZ) != null)
        axisDevice = ev.deviceId
        stickX[0] = ev.getAxisValue(MotionEvent.AXIS_X)
        stickY[0] = ev.getAxisValue(MotionEvent.AXIS_Y)
        stickX[1] = ev.getAxisValue(if (zRz) MotionEvent.AXIS_Z else MotionEvent.AXIS_RX)
        stickY[1] = ev.getAxisValue(if (zRz) MotionEvent.AXIS_RZ else MotionEvent.AXIS_RY)

        axisTrigger(0, maxOf(ev.getAxisValue(MotionEvent.AXIS_LTRIGGER), ev.getAxisValue(MotionEvent.AXIS_BRAKE)))
        axisTrigger(1, maxOf(ev.getAxisValue(MotionEvent.AXIS_RTRIGGER), ev.getAxisValue(MotionEvent.AXIS_GAS)))
        axisDpad(ev.getAxisValue(MotionEvent.AXIS_HAT_X), ev.getAxisValue(MotionEvent.AXIS_HAT_Y))

        val mag = FloatArray(2) { hypot(stickX[it], stickY[it]) }
        if (mag[0] > DEADZONE || mag[1] > DEADZONE) {
            markController()
            activeSide = if (mag[0] >= mag[1]) 0 else 1
        }
        when (prefs.cursorMode) {
            Prefs.CursorMode.TRACKPAD -> {
                for (s in 0..1) applyTrackpad(s)
                invalidate()
            }
            Prefs.CursorMode.CONSOLE -> {
                // Step on the event itself for the quickest response; the frame loop handles repeats.
                consoleTick()
                if (console.anyHeld()) startTicking()
            }
            Prefs.CursorMode.RELATIVE -> startTicking()
        }
        return true
    }

    /** Whether to draw the stick cursor dots. Console mode shows only the selected key. */
    val showCursorDots get() = prefs.cursorMode != Prefs.CursorMode.CONSOLE

    // Console mode: discrete steps between keys (see ConsoleNavigator).
    private val console = ConsoleNavigator()
    private val center = FloatArray(2)

    /** Applies any steps due now. Returns true while a stick is still held in a direction. */
    private fun consoleTick(): Boolean {
        val now = SystemClock.uptimeMillis()
        val delay = prefs.consoleDelayMs.toLong()
        val interval = (1000 / prefs.consoleRate.coerceAtLeast(1)).toLong()
        var stepped = false
        for (s in 0..1) {
            val dir = console.update(s, stickX[s], stickY[s], now, delay, interval)
            if (dir >= 0) {
                consoleStep(s, ConsoleNavigator.DX[dir], ConsoleNavigator.DY[dir])
                stepped = true
            }
        }
        if (stepped) invalidate()
        return console.anyHeld()
    }

    private fun consoleStep(side: Int, dx: Int, dy: Int) {
        val half = layout.half(side)
        val key = half.keyAt(cursorX[side], cursorY[side]) ?: return
        val (row0, index0) = half.positionOf(key) ?: return
        val row = (row0 + dy).coerceIn(0, half.rows.lastIndex)
        // Changing rows lands on the key under the goal column, so passing through a wide key
        // (like space) and back returns to the same column.
        var index = if (row == row0) index0 else half.indexAt(row, console.goalX[side])
        if (dx != 0) index = (index + dx).coerceIn(0, half.rows[row].lastIndex)
        if (row == row0 && index == index0) return
        half.centerOf(row, index, center)
        cursorX[side] = center[0]
        cursorY[side] = center[1]
        if (dx != 0) console.goalX[side] = center[0]
    }

    /** Puts the selection on the home key (f / j), or the middle if this layer has none. */
    private fun selectHome(side: Int) {
        val half = layout.half(side)
        val home = half.keyLabeled(HOME_KEYS[side])
        if (home != null) {
            val (r, i) = half.positionOf(home)!!
            half.centerOf(r, i, center)
            cursorX[side] = center[0]
            cursorY[side] = center[1]
        } else {
            cursorX[side] = 0.5f
            cursorY[side] = 0.5f
            snapToKey(side)
        }
        console.goalX[side] = cursorX[side]
    }

    /** Centers the selection on whatever key is under it, e.g. after switching layers. */
    private fun snapToKey(side: Int) {
        val half = layout.half(side)
        val key = half.keyAt(cursorX[side], cursorY[side]) ?: return
        val (r, i) = half.positionOf(key) ?: return
        half.centerOf(r, i, center)
        cursorX[side] = center[0]
        cursorY[side] = center[1]
        console.goalX[side] = center[0]
    }

    // Trackpad mode: the stick's position is the cursor's position (see TrackpadMapping).
    private val mapped = FloatArray(2)
    private val sticky = arrayOfNulls<Key>(2)
    private val lastAimed = arrayOfNulls<Key>(2)
    private val lastAimedAt = LongArray(2)

    private fun applyTrackpad(side: Int) {
        val half = layout.half(side)
        TrackpadMapping.map(stickX[side], stickY[side], half.trackpadReach, mapped)
        cursorX[side] = mapped[0]
        cursorY[side] = mapped[1]

        // Hysteresis: keep the current key until the cursor is clearly into a neighbor, so stick
        // noise on a border doesn't flicker between two keys.
        val current = sticky[side]
        val b = current?.let { half.boundsOf(it) }
        val keep = b != null && run {
            val mx = (b[2] - b[0]) * STICKY_MARGIN
            val my = (b[3] - b[1]) * STICKY_MARGIN
            mapped[0] >= b[0] - mx && mapped[0] <= b[2] + mx && mapped[1] >= b[1] - my && mapped[1] <= b[3] + my
        }
        if (!keep) sticky[side] = half.keyAt(mapped[0], mapped[1])

        if (!TrackpadMapping.isResting(stickX[side], stickY[side])) {
            lastAimed[side] = sticky[side]
            lastAimedAt[side] = SystemClock.uptimeMillis()
        }
    }

    // Relative mode: integrate stick deflection into cursor velocity once per frame.
    private var ticking = false
    private var lastFrameNanos = 0L
    private val frameCallback = Choreographer.FrameCallback { onFrame(it) }

    private fun startTicking() {
        if (ticking) return
        ticking = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun onFrame(now: Long) {
        val keepGoing = if (prefs.cursorMode == Prefs.CursorMode.CONSOLE) consoleTick() else relativeFrame(now)
        invalidate()
        if (keepGoing) {
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } else {
            ticking = false
        }
    }

    /** Relative mode: moves each cursor by its stick's velocity. Returns true while a stick is held. */
    private fun relativeFrame(now: Long): Boolean {
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((now - lastFrameNanos) / 1e9f).coerceAtMost(0.05f)
        lastFrameNanos = now
        var moving = false
        for (s in 0..1) {
            val mag = hypot(stickX[s], stickY[s])
            if (mag <= DEADZONE) continue
            moving = true
            val n = ((mag - DEADZONE) / (1f - DEADZONE)).coerceIn(0f, 1f)
            val speed = prefs.cursorSpeed * n.pow(CURVE)
            cursorX[s] = (cursorX[s] + stickX[s] / mag * speed * dt).coerceIn(0f, Half.MAX_COORD)
            cursorY[s] = (cursorY[s] + stickY[s] / mag * speed * dt * halfAspect).coerceIn(0f, Half.MAX_COORD)
        }
        return moving
    }

    fun stop() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        ticking = false
        handler.removeCallbacks(clearFlash)
        repeatArrow(KeyEvent.KEYCODE_UNKNOWN)
    }

    /**
     * The keyboard left the screen. Buttons that come up from here on go unseen, so count them all
     * as released. Not for a move to another field: a trigger that typed the enter key is often
     * still on its way down then, and must not type again there.
     */
    fun onHidden() {
        stop()
        triggers.forEach { it.release() }
        dpad.values.forEach { it.release() }
        hat = emptySet()
        talkingOn = null
    }

    /**
     * A controller disconnected. It never reports the release of what it held, so let go of that here:
     * its sticks go to rest and its buttons come up. What another controller holds stays held.
     */
    fun onControllerGone(id: Int) {
        triggers.forEach { it.keyGone(id) }
        dpad.values.forEach { it.keyGone(id) }
        if (id == talkingOn) stopTalking()
        if (id != axisDevice) return
        stickX.fill(0f)
        stickY.fill(0f)
        console.reset()
        for (s in 0..1) axisTrigger(s, 0f)
        axisDpad(0f, 0f)
        // The key aimed at last stays current for a moment after a release, but here nothing would redraw it later.
        sticky.fill(null)
        lastAimed.fill(null)
        if (prefs.trackpadMode) for (s in 0..1) applyTrackpad(s)
        invalidate()
    }

    private fun axisTrigger(side: Int, v: Float) {
        if (v > TRIGGER_PRESS) {
            if (triggers[side].axisDown()) trigger(side)
        } else if (v < TRIGGER_RELEASE) {
            triggers[side].axisUp()
        }
    }

    private fun axisDpad(x: Float, y: Float) {
        val held = buildSet {
            if (x < -HAT_PRESS) add(KeyEvent.KEYCODE_DPAD_LEFT)
            if (x > HAT_PRESS) add(KeyEvent.KEYCODE_DPAD_RIGHT)
            if (y < -HAT_PRESS) add(KeyEvent.KEYCODE_DPAD_UP)
            if (y > HAT_PRESS) add(KeyEvent.KEYCODE_DPAD_DOWN)
        }
        if (held == hat) return
        for (code in hat - held) dpad.getValue(code).axisUp()
        for (code in held - hat) {
            if (dpad.getValue(code).axisDown()) {
                ime.sendArrow(code)
                repeatArrow(code)
            }
        }
        hat = held
        // When the thumb rolls back from a diagonal, go on with the direction that is still held.
        if (repeatingArrow != KeyEvent.KEYCODE_UNKNOWN && repeatingArrow !in held) {
            repeatArrow(held.firstOrNull() ?: KeyEvent.KEYCODE_UNKNOWN)
        }
    }

    /** The direction this class repeats while the axis holds it. Android itself repeats held keys. */
    private var repeatingArrow = KeyEvent.KEYCODE_UNKNOWN
    private val arrowRepeat = object : Runnable {
        override fun run() {
            ime.sendArrow(repeatingArrow)
            handler.postDelayed(this, ViewConfiguration.getKeyRepeatDelay().toLong())
        }
    }

    /** Starts repeating [keyCode] after the delay of a held key, or stops for KEYCODE_UNKNOWN. */
    private fun repeatArrow(keyCode: Int) {
        repeatingArrow = keyCode
        handler.removeCallbacks(arrowRepeat)
        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
            handler.postDelayed(arrowRepeat, ViewConfiguration.getKeyRepeatTimeout().toLong())
        }
    }

    /** A trigger press. Types, unless shoulders and triggers are swapped. */
    private fun trigger(side: Int) {
        if (prefs.swapShoulders) modifier(side) else typeSide(side)
    }

    /** A shoulder press. Shift / symbols, unless shoulders and triggers are swapped. */
    private fun shoulder(side: Int) {
        if (prefs.swapShoulders) typeSide(side) else modifier(side)
    }

    private fun modifier(side: Int) = pressType(if (side == 0) KeyType.SHIFT else KeyType.LAYER)

    /** Legend names for the typing buttons and the shift / symbols buttons. */
    val typeButtons get() = if (prefs.swapShoulders) "L1 / R1" else "L2 / R2"
    val shiftButton get() = if (prefs.swapShoulders) "L2" else "L1"
    val layerButton get() = if (prefs.swapShoulders) "R2" else "R1"

    companion object {
        private val HOME_X = floatArrayOf(0.7f, 0.3f) // 'f' and 'j'
        private val HOME_KEYS = arrayOf("f", "j")
        private const val DEADZONE = 0.2f
        private const val CURVE = 1.6f
        /** How far past its border a key stays selected, as a share of its size. */
        internal const val STICKY_MARGIN = 0.2f
        private const val RELEASE_GRACE_MS = 90L
        private const val TRIGGER_PRESS = 0.55f
        private const val TRIGGER_RELEASE = 0.25f
        private const val HAT_PRESS = 0.5f
        private const val DOUBLE_TAP_MS = 400L
        private const val FLASH_MS = 140L
    }
}
