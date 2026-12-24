# Informe técnico — Traductor 0.4.5

versionCode 108. Solo correcciones de la prueba física de la 0.4.4 en la AYN Thor.
**Nada de esta versión se ha probado en la consola.**

## 1. Causas: qué está demostrado y qué no

| Problema visto en la Thor | Causa | Estado |
|---|---|---|
| La sesión sigue «activa» y no traduce más | Una cancelación inesperada dentro de un ciclo de lectura terminaba la cadena sin programar el siguiente y sin aviso | **Demostrado** en la 0.4.4 con el juego simulado: 40 s después, con texto nuevo en pantalla, no se leía. Que fuera justo lo ocurrido en la Thor es **hipótesis** |
| Lo mismo, tras crear regiones | Unas exclusiones que lo tapan todo dejan la sesión activa sin nada que leer, y no se decía | **Demostrado** en la 0.4.4 |
| Lo mismo, con una región pegada arriba | Una región entera bajo la barra de estado daba un recorte invertido y un error en cada lectura | **Demostrado** con una prueba; se recuperaba al borrarla |
| Lo mismo, por la doble actualización | `regionsChanged()` avisaba dos veces | Existía y se ha quitado. Con 25 secuencias al azar por modo **no** detuvo la traducción: no es la causa |
| Cierre al abrir el editor | — | **Sin causa demostrada.** Ver abajo |
| El texto sale mal colocado y luego se recoloca | Se dibujaban recuadros provisionales y, al llegar cada texto, se recalculaba el tamaño de todos | **Demostrado**: en la 0.4.4 un diálogo nuevo cambia de letra dos veces lo que ya se veía |
| Menús secundarios | Tres reglas de dibujo: una nota pequeña encogía todas las filas, la traducción empezaba unos 12 px antes que el original y el texto gris salía con contorno blanco | **Reproducido** en menús dibujados aquí. Sin foto del menú de Ajustes no sé si es todo lo que viste |
| Más lentitud y 70 °C | Dos lecturas por cada cambio en el modo de pantalla entera; lecturas continuas en escenas en movimiento | La doble lectura está **demostrada**. Su peso en la temperatura es **hipótesis** hasta medir en la consola |

### El cierre del editor
Sin el informe de cierre de la consola no puedo señalar la línea. Lo comprobado:
- La hipótesis de que ML Kit se cerrara al leer una imagen ya liberada **no se reprodujo** en el emulador con el código de la 0.4.4 (una prueba, sin señal de cierre).
- El código que intervenía ya no está: el editor de la pantalla inferior, la petición de vista previa y su captura aparte.
- Queda protegido lo que podía cerrar la app en ese camino: la copia de la imagen, los errores de memoria y las respuestas de ML Kit que llegan tarde. Si el editor no se puede abrir, la sesión sigue y el origen queda en Diagnóstico.

Para cerrarlo hace falta: *Ajustes → Acerca de → Último error → Compartir*.

## 2. Qué cambia
- **`LiveCycleEngine`**: toda salida de un ciclo programa el siguiente. Un ciclo nuevo espera a que acabe el anterior (5 s como mucho), así nunca hay dos por pantalla ni resultados de una configuración vieja. Distingue pantalla quieta, sin texto, todo excluido, lectura, traducción pendiente, error del motor y captura perdida.
- **`CaptureService`**: `regionsChanged` es la única puerta de los cambios. `editRegion`, `moveRegionEdit` y `finishRegionEdit` manejan una copia temporal.
- **Editor**: `RegionOverlayController`, `RegionDragView`, `RegionEditorChrome` y `RegionEditorControls`, recuperados de la revisión `0f3f350` de PlayTranslate (GPL-3.0) y adaptados. Se elimina `ZonesView`.
- **`TranslateAsReady`**: muestra cada grupo cuando está completo y abandona si el original ya no está.
- **`TranslationOverlayView`**: guarda la posición de lo que ya se ve.
- **`LiveStats`**: 17 etapas.

## 3. Comparación con la 0.4.4
Mismo juego simulado, mismo reloj: lectura fija de 150 ms y traducción fija de 400 ms. **Sirve para comparar versiones; no son tiempos de la Thor.**

| | 0.4.4 | 0.4.5 |
|---|---|---|
| Diálogo nuevo, pantalla entera: lecturas | 2 | 1 |
| Diálogo nuevo: textos ya visibles que se recolocan | 2 | 0 |
| Diálogo nuevo: hasta verlo (pantalla entera / una aplicación) | 1.100 / 600 ms | 1.100 / 600 ms |
| Texto ya conocido: hasta verlo (pantalla entera / una aplicación) | 200 / 700 ms | 200 / 700 ms |
| Un minuto con la pantalla quieta: lecturas | no medido | 0 |
| Un minuto de escena en movimiento, Equilibrado: lecturas | 31 | 23 |

El tiempo hasta la primera traducción tras Iniciar varía entre repeticiones más que entre versiones, así que no
se compara. La espera de un diálogo nuevo no baja en la simulación. Los objetivos (menos de 500 ms en Diálogos rápidos y 1 s en menús) **no están comprobados**: dependen de cuánto tarda la consola en leer y traducir. La 0.4.1 no se comparó: su código no admite esta simulación.

## 4. Consumo
- Pantalla quieta: ninguna captura ni lectura. Tras Detener: ninguna.
- Escena en movimiento sin texto: Equilibrado baja su ritmo tras ocho lecturas vacías (D-066). Ahorro de batería y Diálogos rápidos no cambian.
- Mientras se edita una región, o si todo está excluido, no se captura.
- No se tocó: resolución de lectura, número de hilos y motores. Sin medidas de la consola sería adivinar.

## 5. Pruebas
- **Pruebas unitarias (servidor):** 1.485, 0 fallos, 1 omitida. Incluyen 20 casos de regiones con la sesión en marcha, cada uno en los dos modos de captura: tras cada operación se comprueba que **vuelve a leer y a traducir** el texto que toca, que hay una sola lectura a la vez y que no reaparece lo borrado.
- **Menús y presentación:** 38 de 38 pantallas inventadas sin fallos contados (`COMPATIBILIDAD.md`).
- **GitHub Actions:** compilación, las mismas pruebas y firma correctas. versionCode 108, certificado permanente `a13c2996…0421` y traspaso desde el antiguo.
- **Notificaciones apagadas:** prueba automática; Iniciar y Una captura no arrancan nada.
- **Emulador:** una compilación de prueba de la 0.4.5 (x86_64, sin optimizar) se instaló sobre la anterior y conservó sus ajustes. El editor se abrió 7 veces sobre otra pantalla y se movió; una vez se confirmó y las demás se canceló, sin cierre de la app. La región quedó guardada, y se eliminó. **Sin traducción en marcha y sin juego**; tampoco probado aquí el APK firmado. Es muy lento: sus tiempos no sirven, y hubo avisos de «no responde» en Traductor y en programas del propio Android, con el hilo principal de Traductor libre.

## 6. Límites
- Los tiempos, la temperatura, el mando, la doble pantalla y los juegos reales solo se pueden comprobar en la consola.
- El editor captura los toques de la pantalla del juego mientras está abierto; al cerrarlo desaparece. El mando sigue llegando al juego.
- El historial al actualizar sigue sin verificar: en tu prueba estaba vacío.
- Firma, identificador, traspaso y secretos de GitHub: sin cambios.
