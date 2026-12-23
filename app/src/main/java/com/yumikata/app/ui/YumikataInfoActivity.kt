package com.yumikata.app.ui

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.yumikata.app.BuildConfig
import com.yumikata.app.R
import com.yumikata.app.themeColor

/**
 * Traductor 0.3.0: small explanatory pages reached from the settings hub:
 * General, Doble pantalla, Rendimiento y almacenamiento, Privacidad y
 * permisos, Acerca de. Only real information is shown here (no fictitious
 * toggles); the pages that own controls are the existing sub-pages.
 */
class YumikataInfoActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PAGE = "page"
        fun intent(ctx: android.content.Context, page: String): Intent =
            Intent(ctx, YumikataInfoActivity::class.java).putExtra(EXTRA_PAGE, page)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val page = intent?.getStringExtra(EXTRA_PAGE) ?: "general"
        val (title, body) = when (page) {
            "dualscreen" -> "Doble pantalla" to
                "Traductor está pensada para la AYN Thor: el juego en la pantalla superior y los controles en la inferior.\\n\\n" +
                "• Pantalla de captura: elige qué pantalla se analiza en Inicio → Pantalla o en Ajustes → Captura.\\n" +
                "• Pantalla de resultados: la ventana de resultado aparece en la pantalla donde abres Traductor.\\n" +
                "• Superposición: activa «Mostrar en pantalla» en el resultado para pintar la traducción sobre el juego.\\n" +
                "• Controles: el panel de Inicio y los atajos controlan la captura. No hay botón flotante sobre el juego: la pantalla superior queda limpia para el juego y la traducción.\\n\\n" +
                "Este comportamiento viene de la versión base de PlayTranslate y falta confirmarlo en una AYN Thor física."
            "storage" -> "Rendimiento y almacenamiento" to
                "• La traducción y el OCR usan modelos locales (ML Kit) que se descargan una sola vez y funcionan sin internet.\\n" +
                "• «Preparar para viajar» (en Inicio) descarga solo los recursos que faltan para el par de idiomas elegido y comprueba que cargan.\\n" +
                "• El historial y la caché de traducciones se pueden borrar desde la app o desde Ajustes del sistema.\\n" +
                "• La captura automática analiza la pantalla solo cuando hay cambios; una frecuencia mayor consume más batería.\\n" +
                "• Esta versión usa los motores locales de ML Kit para OCR y traducción. Los motores nativos (PaddleOCR, Bergamot, MNN) no están incluidos en este APK.\\n\\n" +
                "Para ver el espacio usado o borrar datos, usa el botón de abajo."
            "privacy" -> "Privacidad y permisos" to
                "Traductor procesa todo en el teléfono por defecto («Solo dispositivo»). Ningún texto ni captura sale del equipo salvo que tú actives expresamente un servicio online (Lingva), y en ese caso solo se envía el texto reconocido, nunca la imagen.\\n\\n" +
                "Permisos que usa la app:\\n" +
                "• Notificaciones: muestra el aviso de la sesión de captura activa y permite detenerla.\\n" +
                "• Mostrar sobre otras apps: dibuja la traducción sobre el juego.\\n" +
                "• Servicio de accesibilidad: captura la pantalla superior en la AYN Thor y detecta los botones del mando. Solo se usa para la captura cuando tú la inicias.\\n" +
                "• Captura de pantalla (MediaProjection): alternativa para capturar la pantalla con tu consentimiento explícito cada vez.\\n" +
                "• Internet: solo se usa para descargar modelos o si activas un servicio online.\\n\\n" +
                "No hay cuentas, publicidad, suscripciones ni telemetría propia. La app no elude protecciones de contenido (FLAG_SECURE).\\n" +
                "El historial de traducciones está desactivado de fábrica."
            "about" -> "Ayuda y créditos" to
                "Traductor ${BuildConfig.VERSION_NAME} (compilación ${BuildConfig.VERSION_CODE})\\n\\n" +
                "Traductor de videojuegos en tiempo real para Android, optimizado para la AYN Thor.\\n\\n" +
                "Licencia: GPL-3.0. Traductor es una obra derivada de PlayTranslate v4.1.1 (https://github.com/dominostars/playtranslate), también bajo GPL-3.0. Se conservan sus avisos de licencia y créditos.\\n\\n" +
                "Traducción automática local: Google ML Kit (OCR y traducción), modelos descargables de idioma.\\n" +
                "Detección de idioma: ML Kit Language ID (modelo incluido, funciona sin conexión).\\n" +
                "Traducción online opcional y gratuita: Lingva (solo si la activas).\\n" +
                "Componentes de interfaz: AndroidX y Material Components.\\n\\n" +
                "Créditos: PlayTranslate (https://github.com/dominostars/playtranslate), proyecto base bajo GPL-3.0."
            else -> "Ayuda y créditos" to
                "Traductor abre directamente en la pantalla principal, sin asistentes de configuración ni permisos anticipados.\\n\\n" +
                "• Idioma de destino inicial: español.\\n" +
                "• Idioma de origen: el que elijas en Inicio → Origen. Puedes activar «Detectar auto» para que ML Kit identifique el idioma del texto ya reconocido; el resultado ambiguo mantiene el idioma manual.\\n" +
                "• Panel de control inferior: estado de sesión, idioma, intercambio, motor, pantalla, región, presentación, captura puntual, iniciar automático, detener, «Preparar para viajar», filtros y ajustes.\\n" +
                "• La pantalla superior queda libre para el juego y la traducción; el icono flotante se retiró en la versión 0.3.0.\\n" +
                "• Ajustes separados: Captura, Reconocimiento de texto, Traducción, Superposición, Controles y atajos, Descargas y rendimiento, Apariencia, Privacidad y Ayuda y créditos.\\n" +
                "• El mosaico de Ajustes rápidos «Traductor» es opcional y se añade desde Ajustes → Controles y atajos.\\n\\n" +
                "La detección automática y la traducción locales no son perfectas: pueden fallar con texto muy corto, cifras o escenas mixtas."
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(R.attr.ptBg))
            fitsSystemWindows = true
        }

        // Header row with title
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        val titleView = TextView(this).apply {
            text = title
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = TextView(this).apply {
            text = "Cerrar"
            setTextColor(themeColor(R.attr.ptAccent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { finish() }
        }
        header.addView(titleView)
        header.addView(close)
        root.addView(header)

        val scroll = ScrollView(this)
        val bodyLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(24))
        }
        val bodyView = TextView(this).apply {
            text = body
            setTextColor(themeColor(R.attr.ptText))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        bodyLayout.addView(bodyView)

        if (page == "storage") {
            val btn = TextView(this).apply {
                text = "Abrir ajustes de la app"
                setTextColor(themeColor(R.attr.ptAccentOn))
                setBackgroundColor(themeColor(R.attr.ptAccent))
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setOnClickListener {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(Uri.fromParts("package", packageName, null))
                    )
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
            bodyLayout.addView(btn, lp)
        }
        scroll.addView(bodyLayout)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(root)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    @Suppress("unused")
    private fun unusedViewRef(v: View?) = v
}
