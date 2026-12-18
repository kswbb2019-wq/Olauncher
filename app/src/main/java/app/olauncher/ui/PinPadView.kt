package app.olauncher.ui

import android.animation.ObjectAnimator
import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.olauncher.R
import app.olauncher.data.SecretPin
import app.olauncher.helper.dpToPx

/**
 * Number pad for the secret page password: a title, one dot per digit and keys 0-9, delete
 * and OK. Calls [onEnter] on OK, or by itself once [autoLength] digits are in.
 */
class PinPadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {

    var onEnter: (String) -> Unit = {}

    /** Digits after which it enters without OK, 0 to wait for OK. */
    var autoLength = 0
        set(value) {
            field = value
            showDots()
        }

    var title: CharSequence
        get() = titleView.text
        set(value) {
            titleView.text = value
        }

    private val entered = StringBuilder()
    private val titleView = text(R.style.TextMedium)
    private val dotsView = text(R.style.TextLarge).apply {
        letterSpacing = 0.3f
        setPadding(0, 12.dpToPx(), 0, 16.dpToPx())
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(titleView)
        addView(dotsView)
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", DELETE, "0", OK).chunked(3).forEach { keys ->
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                keys.forEach { addView(key(it)) }
            })
        }
        showDots()
    }

    fun clear() {
        entered.clear()
        showDots()
    }

    /** Shows [message], empties the dots and shakes them. */
    fun reject(message: CharSequence) {
        title = message
        clear()
        ObjectAnimator.ofFloat(dotsView, View.TRANSLATION_X, 0f, 24f, -24f, 16f, -16f, 8f, -8f, 0f)
            .setDuration(400)
            .start()
    }

    private fun press(key: String) {
        when (key) {
            DELETE -> if (entered.isNotEmpty()) entered.deleteCharAt(entered.length - 1)
            OK -> return onEnter(entered.toString())
            else -> if (entered.length < SecretPin.MAX_LENGTH) entered.append(key)
        }
        showDots()
        if (key != DELETE && autoLength > 0 && entered.length == autoLength) onEnter(entered.toString())
    }

    private fun showDots() {
        dotsView.text = "●".repeat(entered.length) + "○".repeat((autoLength - entered.length).coerceAtLeast(0))
    }

    private fun text(style: Int) = TextView(context).apply {
        setTextAppearance(style)
        gravity = Gravity.CENTER
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    }

    private fun key(key: String) = text(R.style.TextLarge).apply {
        text = key
        contentDescription = when (key) {
            DELETE -> context.getString(R.string.secret_pin_delete)
            OK -> context.getString(R.string.okay)
            else -> key
        }
        layoutParams = LayoutParams(KEY_SIZE.dpToPx(), KEY_SIZE.dpToPx())
        val ripple = TypedValue()
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true))
            setBackgroundResource(ripple.resourceId)
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            press(key)
        }
    }

    private companion object {
        const val DELETE = "⌫"
        const val OK = "✓"
        const val KEY_SIZE = 68
    }
}
