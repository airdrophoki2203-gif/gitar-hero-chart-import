package com.example

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pengendali input terpadu rendah latensi:
 * 1. Multi-touch 5 jalur (mendukung chord & slide)
 * 2. Keyboard Bluetooth/USB (mapping kustom di SettingsManager + preset 1-5 / Z-B / A-L)
 * 3. Controller Gamepad Bluetooth/USB (tombol face, bumpers, triggers, D-pad)
 */
class InputController(
    context: Context,
    private val settingsManager: SettingsManager,
) {
    private val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager

    private val _connectedControllerName = MutableStateFlow<String?>(null)
    val connectedControllerName: StateFlow<String?> = _connectedControllerName.asStateFlow()

    var onLaneDown: ((lane: Int) -> Unit)? = null
    var onLaneUp: ((lane: Int) -> Unit)? = null
    var onPausePressed: (() -> Unit)? = null
    var onKeyCaptureListener: ((keyCode: Int) -> Boolean)? = null

    private val lanePressedByKey = BooleanArray(NoteChart.LANE_COUNT)
    private val lanePressedByTouch = BooleanArray(NoteChart.LANE_COUNT)
    private val lanePressedByAxis = BooleanArray(NoteChart.LANE_COUNT)
    private val activeKeyMap = HashMap<Int, Int>()

    private val deviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshConnectedDevices()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshConnectedDevices()
        override fun onInputDeviceChanged(deviceId: Int) = refreshConnectedDevices()
    }

    init {
        rebuildKeyMap()
        refreshConnectedDevices()
        try {
            inputManager?.registerInputDeviceListener(deviceListener, null)
        } catch (_: Exception) {
        }
    }

    fun release() {
        try {
            inputManager?.unregisterInputDeviceListener(deviceListener)
        } catch (_: Exception) {
        }
    }

    fun rebuildKeyMap() {
        activeKeyMap.clear()
        // Binding utama sesuai pilihan pengguna di SettingsManager
        for (lane in 0 until NoteChart.LANE_COUNT) {
            val code = settingsManager.getLaneKeyCode(lane)
            if (code != KeyEvent.KEYCODE_UNKNOWN) {
                activeKeyMap[code] = lane
            }
        }
        // Fallback nyaman agar keyboard & gamepad populer langsung bekerja tanpa konfigurasi
        val fallbacks = listOf(
            // Angka 1-5
            KeyEvent.KEYCODE_1 to 0,
            KeyEvent.KEYCODE_2 to 1,
            KeyEvent.KEYCODE_3 to 2,
            KeyEvent.KEYCODE_4 to 3,
            KeyEvent.KEYCODE_5 to 4,
            // Baris bawah Z-B
            KeyEvent.KEYCODE_Z to 0,
            KeyEvent.KEYCODE_X to 1,
            KeyEvent.KEYCODE_C to 2,
            KeyEvent.KEYCODE_V to 3,
            KeyEvent.KEYCODE_B to 4,
            // Gamepad standar (fret ergonomis: L2/L1/X/R1/R2 & D-pad/face)
            KeyEvent.KEYCODE_BUTTON_L2 to 0,
            KeyEvent.KEYCODE_BUTTON_L1 to 1,
            KeyEvent.KEYCODE_BUTTON_X to 2,
            KeyEvent.KEYCODE_BUTTON_R1 to 3,
            KeyEvent.KEYCODE_BUTTON_R2 to 4,
            KeyEvent.KEYCODE_DPAD_LEFT to 0,
            KeyEvent.KEYCODE_DPAD_DOWN to 1,
            KeyEvent.KEYCODE_DPAD_UP to 2,
            KeyEvent.KEYCODE_DPAD_RIGHT to 3,
            KeyEvent.KEYCODE_BUTTON_A to 0,
            KeyEvent.KEYCODE_BUTTON_B to 1,
            KeyEvent.KEYCODE_BUTTON_Y to 3,
        )
        for ((k, lane) in fallbacks) {
            activeKeyMap.putIfAbsent(k, lane)
        }
    }

    fun refreshConnectedDevices() {
        var found: String? = null
        try {
            val ids = InputDevice.getDeviceIds()
            for (id in ids) {
                val dev = InputDevice.getDevice(id) ?: continue
                if (dev.isVirtual) continue
                val src = dev.sources
                val isGamepad = (src and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                    (src and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                val isExternalKeyboard = dev.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC &&
                    (src and InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD
                if (isGamepad) {
                    found = dev.name.ifBlank { "Gamepad BT/USB" }
                    break
                } else if (isExternalKeyboard && found == null) {
                    found = dev.name.ifBlank { "Keyboard BT/USB" }
                }
            }
        } catch (_: Exception) {
        }
        _connectedControllerName.value = found
    }

    fun handleKeyDown(event: KeyEvent): Boolean {
        if (event.repeatCount > 0) return true

        val capture = onKeyCaptureListener
        if (capture != null && event.keyCode != KeyEvent.KEYCODE_BACK) {
            return capture(event.keyCode)
        }

        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_START ||
            event.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT ||
            event.keyCode == KeyEvent.KEYCODE_ESCAPE ||
            event.keyCode == KeyEvent.KEYCODE_P
        ) {
            onPausePressed?.invoke()
            return true
        }

        val lane = activeKeyMap[event.keyCode] ?: return false
        if (!lanePressedByKey[lane]) {
            lanePressedByKey[lane] = true
            onLaneDown?.invoke(lane)
        }
        return true
    }

    fun handleKeyUp(event: KeyEvent): Boolean {
        val lane = activeKeyMap[event.keyCode] ?: return false
        if (lanePressedByKey[lane]) {
            lanePressedByKey[lane] = false
            if (!isLaneStillHeld(lane)) {
                onLaneUp?.invoke(lane)
            }
        }
        return true
    }

    /**
     * Mendukung trigger analog L2/R2 dan D-pad HAT pada controller Bluetooth/USB.
     */
    fun handleGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return false

        val lTrigger = maxOf(
            event.getAxisValue(MotionEvent.AXIS_LTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_BRAKE),
        )
        val rTrigger = maxOf(
            event.getAxisValue(MotionEvent.AXIS_RTRIGGER),
            event.getAxisValue(MotionEvent.AXIS_GAS),
        )
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)

        setAxisLane(0, lTrigger > 0.55f || hatX < -0.5f)
        setAxisLane(1, hatY > 0.5f)
        setAxisLane(2, hatY < -0.5f)
        setAxisLane(3, hatX > 0.5f)
        setAxisLane(4, rTrigger > 0.55f)
        return true
    }

    private fun setAxisLane(lane: Int, down: Boolean) {
        if (down && !lanePressedByAxis[lane]) {
            lanePressedByAxis[lane] = true
            onLaneDown?.invoke(lane)
        } else if (!down && lanePressedByAxis[lane]) {
            lanePressedByAxis[lane] = false
            if (!isLaneStillHeld(lane)) {
                onLaneUp?.invoke(lane)
            }
        }
    }

    fun setTouchLanes(heldMask: Int) {
        for (lane in 0 until NoteChart.LANE_COUNT) {
            val down = (heldMask and (1 shl lane)) != 0
            if (down && !lanePressedByTouch[lane]) {
                lanePressedByTouch[lane] = true
                onLaneDown?.invoke(lane)
            } else if (!down && lanePressedByTouch[lane]) {
                lanePressedByTouch[lane] = false
                if (!isLaneStillHeld(lane)) {
                    onLaneUp?.invoke(lane)
                }
            }
        }
    }

    fun clearAllPressed() {
        for (lane in 0 until NoteChart.LANE_COUNT) {
            lanePressedByKey[lane] = false
            lanePressedByTouch[lane] = false
            lanePressedByAxis[lane] = false
        }
    }

    private fun isLaneStillHeld(lane: Int): Boolean =
        lanePressedByKey[lane] || lanePressedByTouch[lane] || lanePressedByAxis[lane]
}
