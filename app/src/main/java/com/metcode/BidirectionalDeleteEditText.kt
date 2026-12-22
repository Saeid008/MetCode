package com.metcode

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import androidx.appcompat.widget.AppCompatAutoCompleteTextView
import androidx.appcompat.widget.AppCompatEditText

/**
 * Lets Backspace work from either visual edge of an LTR entry:
 * at the logical start it removes the first character; elsewhere Android's
 * normal InputConnection behavior is preserved.
 */
private class BidirectionalDeleteInputConnection(
    target: InputConnection,
    private val field: EditText
) : InputConnectionWrapper(target, true) {

    private var consumedBackspaceKeyUp = false

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        if (beforeLength > 0 && afterLength == 0 && deleteFirstCharacterAtStart()) {
            return true
        }
        return super.deleteSurroundingText(beforeLength, afterLength)
    }

    @androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.N)
    override fun deleteSurroundingTextInCodePoints(
        beforeLength: Int,
        afterLength: Int
    ): Boolean {
        if (beforeLength > 0 && afterLength == 0 && deleteFirstCharacterAtStart()) {
            return true
        }
        return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_DEL) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val handled = deleteFirstCharacterAtStart()
                consumedBackspaceKeyUp = handled
                if (handled) return true
            } else if (event.action == KeyEvent.ACTION_UP && consumedBackspaceKeyUp) {
                consumedBackspaceKeyUp = false
                return true
            }
        }
        return super.sendKeyEvent(event)
    }

    private fun deleteFirstCharacterAtStart(): Boolean {
        // The station-name search keeps its normal language-aware behavior.
        if (field.textDirection != View.TEXT_DIRECTION_LTR) return false

        val value = field.text ?: return false
        if (field.selectionStart != 0 || field.selectionEnd != 0 || value.isEmpty()) {
            return false
        }

        // Delete one Unicode code point rather than one UTF-16 code unit.
        val firstCharacterLength = Character.charCount(Character.codePointAt(value, 0))
        value.delete(0, firstCharacterLength)
        field.setSelection(0)
        return true
    }
}

/** EditText that supports Backspace at both the left and right edge of LTR text. */
class BidirectionalDeleteEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        return BidirectionalDeleteInputConnection(connection, this)
    }
}

/** AutoCompleteTextView variant with the same two-edge Backspace behavior. */
class BidirectionalDeleteAutoCompleteTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatAutoCompleteTextView(context, attrs) {

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        return BidirectionalDeleteInputConnection(connection, this)
    }
}
