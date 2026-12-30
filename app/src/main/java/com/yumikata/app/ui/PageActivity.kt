package com.yumikata.app.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.yumikata.app.R
import com.yumikata.app.applyEdgeToEdge
import com.yumikata.app.applyTheme
import com.yumikata.app.themeColor

// shortcut: los textos de estas pantallas van en el código porque la app tiene
// un solo idioma de interfaz; moverlos a strings.xml si se añade otro.

/** Pantalla con cabecera y contenido desplazable que se dibuja en [content]. */
abstract class PageActivity : AppCompatActivity() {

    protected lateinit var page: Page
        private set
    private lateinit var scroll: ScrollView

    protected abstract val pageTitle: String
    protected abstract fun content(page: Page)

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme(this)
        applyEdgeToEdge(this)
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        page = Page(this, column)
        scroll = ScrollView(this).apply { addView(column) }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(themeColor(R.attr.ptBg))
                addView(header())
                addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                padForSystemBars(this)
            },
        )
    }

    override fun onResume() {
        super.onResume()
        redraw()
    }

    /** Vuelve a dibujar conservando el desplazamiento y el elemento enfocado. */
    protected fun redraw() {
        // Quitar una fila le cancela el toque, y eso puede pedir otro dibujo: uno dentro de otro deja huecos y cierra la app.
        if (drawing) {
            scroll.post(::redraw)
            return
        }
        drawing = true
        try { draw() } finally { drawing = false }
    }

    private var drawing = false

    private fun draw() {
        val y = scroll.scrollY
        val focused = page.focusedIndex()
        page.clear()
        content(page)
        scroll.post {
            page.restoreFocus(focused)
            scroll.scrollTo(0, y)
        }
    }

    private fun header() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(4), dp(16), dp(4))
        addView(iconButton(R.drawable.ic_arrow_back, "Volver") { finish() })
        addView(label(pageTitle, 19f, R.attr.ptText, bold = true))
    }
}

/** Constructor de tarjetas y filas de una pantalla. */
class Page(private val ctx: Context, val root: LinearLayout) {

    private var card: LinearLayout? = null
    private val focusables = ArrayList<View>()

    fun clear() {
        root.removeAllViews()
        focusables.clear()
        card = null
    }

    fun focusedIndex() = focusables.indexOfFirst { it.isFocused }

    fun restoreFocus(index: Int) {
        focusables.getOrNull(index)?.requestFocus()
    }

    fun section(title: String) {
        root.addView(
            ctx.label(title.uppercase(), 12f, R.attr.ptAccent, bold = true).apply {
                letterSpacing = 0.06f
                ViewCompat.setAccessibilityHeading(this, true)
            },
            params(top = 18, bottom = 6),
        )
        card = PtGroupCard(ctx).also(root::addView)
    }

    fun note(text: String, attr: Int = R.attr.ptTextMuted) {
        root.addView(ctx.label(text, 13f, attr), params(top = 8))
        card = null
    }

    fun row(
        title: String, subtitle: String? = null, value: String? = null, enabled: Boolean = true,
        onClick: (() -> Unit)? = null,
    ): LinearLayout = rowView(title, subtitle).apply {
        if (value != null) {
            addView(
                ctx.label(value, 14f, R.attr.ptAccent).apply { gravity = Gravity.END; maxWidth = ctx.dp(170) },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = ctx.dp(12) },
            )
        }
        alpha = if (enabled) 1f else 0.45f
        if (onClick != null && enabled) clickable(this, onClick)
    }

    fun switch(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
        val toggle = MaterialSwitch(ctx).apply {
            isChecked = checked
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        rowView(title, subtitle).apply {
            addView(toggle)
            ViewCompat.setStateDescription(this, if (checked) "Activado" else "Desactivado")
            clickable(this) {
                toggle.isChecked = !toggle.isChecked
                ViewCompat.setStateDescription(this, if (toggle.isChecked) "Activado" else "Desactivado")
                onChange(toggle.isChecked)
            }
        }
    }

    /** Botones a la vista debajo de la última fila; [about] dice de qué son a quien usa el lector de pantalla. */
    fun actions(vararg actions: Pair<String, () -> Unit>, about: String) {
        target().addView(LinearLayout(ctx).apply {
            setPadding(ctx.dp(12), 0, ctx.dp(12), ctx.dp(12))
            for ((text, onClick) in actions) {
                val button = ctx.pillButton(text, primary = false, onClick).apply { contentDescription = "$text «$about»" }
                focusables += button
                addView(button, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = ctx.dp(4); marginEnd = ctx.dp(4) })
            }
        })
    }

    fun <T> choice(
        title: String, subtitle: String? = null, options: List<Pair<T, String>>, current: T,
        summary: (T) -> String? = { null }, onPick: (T) -> Unit,
    ) {
        row(title, subtitle, options.firstOrNull { it.first == current }?.second ?: "—") {
            ctx.pick(title, options, current, summary, onPick)
        }
    }

    /** Barra de valores: táctil, o con el mando pulsando A y luego izquierda o derecha. */
    fun slider(
        title: String, subtitle: String? = null, range: IntRange, current: Int,
        format: (Int) -> String, onChange: (Int) -> Unit,
    ) {
        val value = ctx.label(format(current), 14f, R.attr.ptAccent)
        val seek = SeekBar(ctx).apply {
            max = range.last - range.first
            progress = current - range.first
            keyProgressIncrement = 1
            contentDescription = title
            minimumHeight = ctx.dp(44)
            background = focusBackground(ctx)
            // Recorrer la lista con el mando no debe cambiar valores: la barra solo se mueve tras pulsar A sobre ella.
            var editing = false
            fun edit(on: Boolean) {
                editing = on
                value.text = format(range.first + progress).let { if (on) "◀ $it ▶" else it }
            }
            setOnFocusChangeListener { _, focused -> if (!focused && editing) edit(false) }
            setOnKeyListener { _, key, event ->
                when (key) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                        if (event.action == KeyEvent.ACTION_UP) edit(!editing)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> !editing
                    else -> false
                }
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    value.text = format(range.first + progress).let { if (editing) "◀ $it ▶" else it }
                    // Con el mando no hay "soltar": cada paso es definitivo.
                    if (fromUser && !dragging) onChange(range.first + progress)
                }
                private var dragging = false
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    onChange(range.first + bar.progress)
                }
            })
        }
        focusables += seek
        divider()
        target().addView(
            LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(4))
                addView(LinearLayout(ctx).apply {
                    addView(texts(title, subtitle), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(value)
                })
                addView(seek, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            },
        )
    }

    fun button(text: String, primary: Boolean = true, onClick: () -> Unit): TextView {
        val view = ctx.pillButton(text, primary, onClick)
        focusables += view
        root.addView(view, params(top = 12))
        card = null
        return view
    }

    fun add(view: View, top: Int = 12) {
        root.addView(view, params(top = top))
        card = null
    }

    private fun target() = card ?: PtGroupCard(ctx).also {
        root.addView(it, params(top = 12))
        card = it
    }

    private fun divider() {
        if (target().childCount == 0) return
        target().addView(
            View(ctx).apply { setBackgroundColor(ctx.themeColor(R.attr.ptDivider)) },
            LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(1)).apply { marginStart = ctx.dp(16) },
        )
    }

    private fun rowView(title: String, subtitle: String?): LinearLayout {
        divider()
        return LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ctx.dp(56)
            setPadding(ctx.dp(16), ctx.dp(10), ctx.dp(16), ctx.dp(10))
            addView(texts(title, subtitle), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            target().addView(this)
        }
    }

    private fun texts(title: String, subtitle: String?) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(ctx.label(title, 15f, R.attr.ptText))
        if (subtitle != null) addView(ctx.label(subtitle, 12.5f, R.attr.ptTextMuted))
    }

    private fun clickable(view: View, onClick: () -> Unit) {
        view.background = focusBackground(ctx)
        view.isFocusable = true
        view.setOnClickListener { onClick() }
        focusables += view
    }

    private fun params(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = ctx.dp(top)
            bottomMargin = ctx.dp(bottom)
        }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Marco visible al llegar con el mando, onda al tocar. */
fun focusBackground(ctx: Context, fill: Int = Color.TRANSPARENT, radiusDp: Int = 12, stroke: Int? = null): RippleDrawable {
    fun shape(stroke: Int?) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = ctx.dp(radiusDp).toFloat()
        if (stroke != null) setStroke(ctx.dp(2), stroke)
    }
    val states = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(ctx.themeColor(R.attr.ptText)))
        addState(intArrayOf(), shape(stroke))
    }
    return RippleDrawable(
        ColorStateList.valueOf(ctx.themeColor(R.attr.ptDivider)), states,
        GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = ctx.dp(radiusDp).toFloat() },
    )
}

fun Context.label(text: CharSequence, sp: Float, colorAttr: Int, bold: Boolean = false) = TextView(this).apply {
    this.text = text
    textSize = sp
    setTextColor(themeColor(colorAttr))
    if (bold) setTypeface(typeface, Typeface.BOLD)
}

fun Context.pillButton(text: String, primary: Boolean, onClick: () -> Unit) =
    label(text, 15f, if (primary) R.attr.ptAccentOn else R.attr.ptText, bold = true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = focusBackground(this@pillButton, themeColor(if (primary) R.attr.ptAccent else R.attr.ptElevated), 14)
        isFocusable = true
        setOnClickListener { onClick() }
    }

fun Context.iconButton(icon: Int, description: String, onClick: () -> Unit) = ImageButton(this).apply {
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(themeColor(R.attr.ptText))
    contentDescription = description
    background = focusBackground(this@iconButton)
    minimumWidth = dp(48)
    minimumHeight = dp(48)
    setOnClickListener { onClick() }
}

fun padForSystemBars(view: View) {
    ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
        )
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
}

/** Una tarjeta por opción: la activa lleva fondo, borde y marca de acento; la que tiene el foco del mando, borde claro. */
fun <T> Context.pick(
    title: String, options: List<Pair<T, String>>, current: T?, summary: (T) -> String? = { null }, onPick: (T) -> Unit,
) {
    lateinit var dialog: androidx.appcompat.app.AlertDialog
    var active: View? = null
    val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), 0) }
    for ((i, option) in options.withIndex()) {
        val (value, name) = option
        val on = value == current
        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = focusBackground(
                this@pick, themeColor(if (on) R.attr.ptAccentTint else R.attr.ptElevated), stroke = themeColor(if (on) R.attr.ptAccent else R.attr.ptOutline),
            )
            isFocusable = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(name, 14.5f, if (on) R.attr.ptAccent else R.attr.ptText, bold = on))
                summary(value)?.let { addView(label(it, 12.5f, R.attr.ptTextMuted).apply { setPadding(0, dp(2), 0, 0) }) }
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (on) addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                imageTintList = ColorStateList.valueOf(themeColor(R.attr.ptAccent))
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(10) })
            // Para el lector de pantalla es una lista de opciones con una elegida, como la de antes.
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = RadioButton::class.java.name
                    info.isCheckable = current != null
                    info.isChecked = on
                }
            })
            setOnClickListener { dialog.dismiss(); onPick(value) }
        }
        if (on) active = card
        cards.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (i > 0) topMargin = dp(7) })
    }
    // «Cancelar» va junto al título: la pantalla baja de la consola es corta y debajo quitaba el sitio de una opción.
    val head = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(8), dp(12), dp(4))
        addView(label(title, 17.5f, R.attr.ptText, bold = true).apply { ViewCompat.setAccessibilityHeading(this, true) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(label("Cancelar", 14.5f, R.attr.ptAccent).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            background = focusBackground(context)
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        })
    }
    dialog = MaterialAlertDialogBuilder(this)
        .setCustomTitle(head)
        // La barra, siempre a la vista cuando no caben todas las opciones.
        .setView(FrameLayout(this).apply {
            // El margen, fuera de la lista: dentro, al bajar con el mando cortaba la última tarjeta.
            setPadding(0, 0, 0, dp(14))
            addView(ScrollView(context).apply { isScrollbarFadingEnabled = false; addView(cards) })
        })
        .setBackgroundInsetTop(dp(8))
        .setBackgroundInsetBottom(dp(8))
        .show()
    // Pedir el foco también desplaza hasta la opción activa; al usar los dedos no hay foco y se desplaza aparte.
    (active ?: cards.getChildAt(0))?.let { it.post { if (!it.requestFocus()) it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height), true) } }
}

fun Context.confirm(title: String, message: String, action: String, onConfirm: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(action) { _, _ -> onConfirm() }
        .setNegativeButton("Cancelar", null)
        .show()
}

fun Context.askText(title: String, initial: String, multiline: Boolean = false, onSave: (String) -> Unit) {
    val field = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        if (multiline) {
            minLines = 6
            gravity = Gravity.TOP
        }
        setText(initial)
        setSelection(text.length)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) })
        .setPositiveButton("Guardar") { _, _ -> onSave(field.text.toString()) }
        .setNegativeButton("Cancelar", null)
        .show()
}

inline fun <reified T : AppCompatActivity> Context.open() = startActivity(Intent(this, T::class.java))
