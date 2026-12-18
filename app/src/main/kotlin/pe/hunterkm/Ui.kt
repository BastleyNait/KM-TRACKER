package pe.hunterkm

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Pequeños ayudantes para armar la interfaz en código (sin XML ni librerías extra). */
object C {
    const val BG = 0xFFF4F5F7.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val TEXT = 0xFF1B1F24.toInt()
    const val MUTED = 0xFF5F6B7A.toInt()
    const val ACCENT = 0xFFB3261E.toInt() // rojo Changan
    const val GOOD = 0xFF1E7B3A.toInt()
    const val BAD = 0xFFB3261E.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.vbox(padding: Int = 0, block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
    block()
}

fun Context.hbox(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    block()
}

fun Context.card(block: LinearLayout.() -> Unit) = vbox(14) {
    background = GradientDrawable().apply { setColor(C.CARD); cornerRadius = dp(14).toFloat() }
    elevation = dp(1).toFloat()
    block()
}.also { it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) } }

fun Context.text(s: CharSequence, size: Float = 15f, color: Int = C.TEXT, bold: Boolean = false) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
    setPadding(0, dp(2), 0, dp(2))
}

fun Context.title(s: String) = text(s, 18f, C.TEXT, bold = true).apply { setPadding(0, 0, 0, dp(6)) }

fun Context.button(label: String, primary: Boolean = true, onClick: () -> Unit) = Button(this).apply {
    text = label
    isAllCaps = false
    setTextColor(if (primary) Color.WHITE else C.ACCENT)
    background = GradientDrawable().apply {
        setColor(if (primary) C.ACCENT else Color.TRANSPARENT)
        setStroke(dp(1), C.ACCENT)
        cornerRadius = dp(10).toFloat()
    }
    setOnClickListener { onClick() }
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(6); rightMargin = dp(8)
    }
}

fun Context.field(hint: String, value: String = "", number: Boolean = false, decimal: Boolean = false) = EditText(this).apply {
    this.hint = hint
    setText(value)
    setSingleLine()
    inputType = when {
        decimal -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        number -> InputType.TYPE_CLASS_NUMBER
        else -> InputType.TYPE_CLASS_TEXT
    }
}

fun Context.labeled(label: String, v: View) = vbox {
    addView(text(label, 13f, C.MUTED))
    addView(v)
    setPadding(0, dp(4), 0, dp(4))
}

/** Fila de tabla: celdas con pesos iguales. */
fun Context.row(vararg cells: CharSequence, header: Boolean = false, colors: List<Int?> = emptyList()) = hbox {
    cells.forEachIndexed { i, c ->
        addView(text(c, if (header) 12f else 15f, colors.getOrNull(i) ?: if (header) C.MUTED else C.TEXT, bold = !header && i == 0).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, if (i == 0) 1.3f else 1f)
            gravity = if (i == 0) Gravity.START else Gravity.END
        })
    }
}

fun EditText.int(): Int? = text.toString().trim().toIntOrNull()
fun EditText.dbl(): Double? = text.toString().trim().replace(',', '.').toDoubleOrNull()
