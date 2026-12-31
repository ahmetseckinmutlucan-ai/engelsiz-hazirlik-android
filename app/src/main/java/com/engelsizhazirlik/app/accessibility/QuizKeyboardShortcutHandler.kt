package com.engelsizhazirlik.app.accessibility

import android.view.KeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex

fun Modifier.traversalOrder(index: Float): Modifier = semantics {
    traversalIndex = index
}

/**
 * Handles Bluetooth keyboard and HID Braille display shortcuts for the Quiz screen
 * (A–E or 1–5/NumPad1–5 option selection, Left/Right navigation, F flag toggle, G question map).
 */
object QuizKeyboardShortcutHandler {
    fun handleKeyEvent(
        nativeKeyEvent: KeyEvent,
        ignoreShortcuts: Boolean,
        onSelectOption: (Int) -> Unit,
        onPrevQuestion: () -> Unit,
        onNextQuestion: () -> Unit,
        onToggleFlag: () -> Unit,
        onOpenQuestionMap: () -> Unit
    ): Boolean {
        if (ignoreShortcuts || nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
            return false
        }
        return when (nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_1,
            KeyEvent.KEYCODE_NUMPAD_1 -> { onSelectOption(0); true }
            KeyEvent.KEYCODE_B,
            KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_NUMPAD_2 -> { onSelectOption(1); true }
            KeyEvent.KEYCODE_C,
            KeyEvent.KEYCODE_3,
            KeyEvent.KEYCODE_NUMPAD_3 -> { onSelectOption(2); true }
            KeyEvent.KEYCODE_D,
            KeyEvent.KEYCODE_4,
            KeyEvent.KEYCODE_NUMPAD_4 -> { onSelectOption(3); true }
            KeyEvent.KEYCODE_E,
            KeyEvent.KEYCODE_5,
            KeyEvent.KEYCODE_NUMPAD_5 -> { onSelectOption(4); true }
            KeyEvent.KEYCODE_DPAD_LEFT -> { onPrevQuestion(); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { onNextQuestion(); true }
            KeyEvent.KEYCODE_F -> { onToggleFlag(); true }
            KeyEvent.KEYCODE_G -> { onOpenQuestionMap(); true }
            else -> false
        }
    }
}
