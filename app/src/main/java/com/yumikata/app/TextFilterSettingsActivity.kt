package com.yumikata.app

import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Traductor 0.3.0: adjustable local context filters and editable glossary.
 */
class TextFilterSettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(R.attr.ptBg))
            fitsSystemWindows = true
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        header.addView(TextView(this).apply {
            text = "Filtros de texto y glosario"
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "Cerrar"
            setTextColor(themeColor(R.attr.ptAccent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { finish() }
        })
        root.addView(header)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(24))
        }
        body.addView(TextView(this).apply {
            text = "Los filtros protegen etiquetas de estadísticas (Nivel 13, HP 120/120), horas y fechas (AM 6, 06:00 PM), FPS, números, porcentajes, nombres protegidos y texto que ya está en español. Esas líneas no se envían al traductor ni se pintan con un recuadro."
            setTextColor(themeColor(R.attr.ptTextMuted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(dp(3).toFloat(), 1f)
        })

        val swRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(8))
        }
        swRow.addView(TextView(this).apply {
            text = "Activar filtros de contexto"
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val sw = MaterialSwitch(this).apply { isChecked = prefs.textFilterEnabled }
        sw.setOnCheckedChangeListener { _, checked -> prefs.textFilterEnabled = checked }
        swRow.addView(sw)
        body.addView(swRow)

        body.addView(TextView(this).apply {
            text = "Glosario local"
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(6))
        })
        body.addView(TextView(this).apply {
            text = "Una regla por línea, con coincidencia de palabra completa:\n• Ryza=Ryza conserva el nombre sin repintarlo.\n• HP=PS convierte la etiqueta de vida (nunca CV).\n• Attacker=Atacante traduce la etiqueta.\nLas líneas que empiezan con # se ignoran. No adivines nombres: escribe solo los que quieras proteger."
            setTextColor(themeColor(R.attr.ptTextMuted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
        })
        val edit = EditText(this).apply {
            text.clear(); setText(prefs.textGlossary)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setTextColor(themeColor(R.attr.ptText))
            setHintTextColor(themeColor(R.attr.ptTextHint))
            setBackgroundColor(themeColor(R.attr.ptCard))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minLines = 5
            gravity = Gravity.TOP or Gravity.START
        }
        body.addView(edit)

        val save = Button(this).apply {
            text = "Guardar glosario"
            isAllCaps = false
            setOnClickListener {
                prefs.textGlossary = edit.text.toString()
                android.widget.Toast.makeText(this@TextFilterSettingsActivity, "Glosario guardado", android.widget.Toast.LENGTH_SHORT).show()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        body.addView(save)

        val scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }
}
