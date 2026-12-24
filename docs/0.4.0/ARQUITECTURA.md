# Arquitectura de Traductor (al día de la 0.4.4)

## Recorrido de un texto

```
pantalla del juego
  → captura      capture/  (accesibilidad o proyección de pantalla)
  → ¿cambió?     LookGate (si no, se descarta sin leer)
  → recorte      regiones activas menos las zonas excluidas
  → lectura      ocr/      (motor del idioma)
  → agrupado     ocr/core/FlowGraphStrategy (líneas → frases, sin mezclar columnas)
  → filtro       filter/   (lo que no hay que traducir se queda fuera)
  → traducción   translation/GroupTranslator (glosario → caché → motores)
  → recuadros    ui/TranslationOverlayView, o solo el panel inferior
```

Todo ocurre en el aparato. El único paso que puede salir a la red es la
traducción, y solo si la persona eligió el motor en línea.

## Piezas principales

| Pieza | Qué hace |
|---|---|
| `CaptureService` | Dueño de la sesión: la abre, la cierra y publica `SessionState`. |
| `MainActivity` | Panel de control (pantalla inferior). |
| `capture/CaptureBackendResolver` | Elige accesibilidad o proyección según lo concedido. |
| `LiveCycleEngine` | Encadena las lecturas: una a la vez por pantalla, y toda salida, también un fallo, programa la siguiente (0.4.5). |
| `ReconcilerLiveMode` | Modo en vivo cuando la captura no incluye nuestros recuadros. |
| `PinholeOverlayMode` | Modo en vivo cuando sí los incluye: detecta cambios por agujeros mínimos en el recuadro. |
| `LookGate` | Decide si una captura merece otra lectura y espacia las de escenas que no paran. |
| `Performance` | Los tres modos: pausa entre miradas y mínimo entre lecturas de una escena animada. |
| `diagnostics/LiveStats`, `EngineTrial` | Medidas de la sesión y comparación de motores en la consola. |
| `diagnostics/Comparison` | Captura comparativa: original, traducción reconstruida, diagnóstico e informe en Descargas. |
| `ReadingMode` | Modos de lectura: conjuntos de ajustes de agrupación y letra. |
| `SourceLayout` | Mide letra, alineación, marcos y sitio libre del original. |
| `filter/OcrFilter` | Iconos, restos, nombres por contexto y botones de mando, antes de traducir. |
| `OneShotManager` | «Una captura» y el atajo de mantener pulsado. |
| `OverlayUiController` | Única clase que pone ventanas sobre el juego. |
| `translation/TranslationBackendRegistry` | Orden de motores y paso al siguiente si uno falla. |
| `recursos/ResourceManager` | Catálogo, descargas, borrado, huellas y prueba real del par. |
| `Prefs` | Ajustes, y los que cambian con el juego activo. |

## Sesión: qué significa «Detener»

`CaptureService.stopCaptureSession()` es la única salida. En este orden:

1. Cancela captura, lectura y traducción; las peticiones de red se cortan. Los
   recuadros solo se pintan desde esas tareas, así que una traducción tardía ya
   no tiene quién la dibuje.
2. Suelta la proyección y sus superficies (el indicador del sistema se apaga).
3. Quita recuadros, avisos y editor de zonas.
4. Retira la notificación y publica `STOPPED`: panel, mosaico y atajos se enteran
   por el mismo flujo.

Llegan ahí: Detener, Detener y salir, la notificación, el mosaico, los atajos,
apagar la pantalla, desconectar la pantalla del juego, quitar la app de
recientes, que el sistema revoque la captura y que Android impida mostrar la
notificación. El servicio no se reinicia solo (`START_NOT_STICKY`).

## Orden de los motores de traducción

- **Recomendado:** Bergamot → ML Kit, aunque haya Internet.
- **Uno elegido a mano:** ese primero; si falla o no conoce el par, los locales. El panel dice cuál contesta.
- **Google en línea** solo entra si se elige.
- Los modelos grandes solo entran si se eligen: ocupan más de 1 GB de memoria y
  compiten con el juego.

ML Kit nunca descarga por su cuenta: si falta el modelo, se dice.

## Filtro de texto

`TextFilter` decide por línea: traducir, dejar igual o sustituir por el
glosario. Números, horas, FPS, rangos y nombres protegidos no llegan a ningún
motor. Dentro de una frase no se toca nada: «I am…» se traduce entera. Tras el
motor, `applyGlossary` corrige términos y nombres deformados.

El filtro actúa **antes** de crear los recuadros. En 0.3.0 actuaba después y
desplazaba los índices: una traducción podía acabar sobre otro texto.

## Módulos nativos

| Módulo | Contiene | Licencia |
|---|---|---|
| `:mnn` | MNN: lectura (Paddle, Meiki, MangaOCR) y modelos grandes | Apache-2.0 |
| `:bergamot` | slimt: modelos de traducción de Firefox | GPL-2.0 o posterior |

`:app` comprueba al compilar que ninguna biblioteca use TLS de ELF, porque falla
en los traductores de ARM de algunos emuladores.

## Identificadores que no hay que cambiar

`com.yumikata.app` (sin él la app no actualiza), `yumikata_prefs`,
`PlayTranslateAccessibilityService` (cambiarlo desactiva el permiso ya
concedido) y los paquetes `com.playtranslate.mnn` y `.bergamot` (los nombres
están dentro de las bibliotecas nativas).
