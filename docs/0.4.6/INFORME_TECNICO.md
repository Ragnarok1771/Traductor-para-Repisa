# Informe técnico — Traductor 0.4.6

versionCode 109. **Nada de esta versión se ha probado en la AYN Thor.** Los tiempos de este informe son de un juego
simulado con reloj propio (lectura de 400 ms, traducción de 60 ms): sirven para comparar versiones con las mismas
entradas, no dicen lo que tarda la consola.

## 1. La doble traducción y la espera
Había tres causas, y las tres se reprodujeron con la 0.4.5:
1. **Se leía a mitad de la animación** y se enseñaba lo leído, ya fuera de sitio.
2. **La traducción no se comprobaba antes de dibujarse.** Entre leer y dibujar pasa cerca de medio segundo.
3. **Cada botón imponía 1 s fijo** y cancelaba lo que estaba en marcha.

Ahora cada captura se compara con la anterior por zonas, sin OCR (`LookGate`, `Relief`: unos 200 KB por imagen). Se
lee cuando lo nuevo se queda quieto, con un máximo de 1,5 / 1 / 0,6 s según el modo. Lo que lleva 1,6 s moviéndose se
toma por fondo. Con la traducción lista se vuelve a mirar, y el grupo cuyo texto ya no está no se enseña. Las 8 últimas
pantallas leídas se recuerdan en memoria durante la sesión.

### 0.4.5 y 0.4.6 con las mismas entradas
Primero pantalla entera, después una aplicación.

| Situación | | 0.4.5 | 0.4.6 |
|---|---|---|---|
| Menú que entra en 0,8 s | traducciones fuera de sitio | 4.900 / 0 ms | 0 / 0 ms |
| | recolocaciones a la vista | 6 / 0 | 0 / 0 |
| | lecturas | 4 / 2 | 1 / 1 |
| | definitiva | no se corrigió en 6 s / 1.900 ms | 1.450 / 1.450 ms |
| El mismo, tras un botón | recolocaciones | 0 / 6 | 0 / 0 |
| | definitiva | 1.500 / 1.750 ms | 1.500 / 1.450 ms |
| Menú sin animación, tras un botón | definitiva | 1.500 / 1.100 ms | 800 / 650 ms |
| Lista que se desplaza 1 s | recolocaciones | 12 / 11 | 0 / 0 |
| | lecturas | 5 / 2 | 1 / 1 |
| | definitiva | 3.950 / 2.000 ms | 1.700 / 1.650 ms |
| Cuatro menús en 1 s | de otra pantalla | 0 / 1.250 ms | 50 / 50 ms |
| | definitiva | 2.400 / 2.000 ms | 1.550 / 1.850 ms |
| Volver a un menú ya leído | definitiva | 1.450 / 1.050 ms | 250 / 100 ms |
| Subtítulos que cambian solos (media de 4) | definitiva | 1.600 / 960 ms | 900 / 890 ms |
| 14 diálogos letra a letra, Equilibrado | sin traducir a los 5 s | 8 / 2 | 0 / 0 |
| | desde que acaban (media de los traducidos) | 1.515 / 985 ms | 973 / 1.241 ms |
| 14 diálogos letra a letra, Diálogos rápidos | sin traducir a los 5 s | 5 / 0 | 0 / 0 |
| | desde que acaban (media de los traducidos) | 1.408 / 737 ms | 937 / 952 ms |
| Un minuto con el fondo animado | lecturas | 22 / 18 | 20 / 20 |
| 20 s pulsando sin parar | lecturas | 0 / 0 | 6 / 7 |
| Tres minutos quieta | lecturas | 0 / 0 | 0 / 0 |

**Donde la 0.4.6 sale peor:**
- Al pulsar sin parar lee 6 o 7 veces en 20 s; la 0.4.5 no leía, porque cada botón la aplazaba.
- Compartiendo una sola aplicación, un diálogo letra a letra tarda de media unos 0,2 s más en quedar completo.
- Tras un botón, la traducción anterior aguanta unos 50 ms: antes se borraba al pulsar, también si nada cambiaba.

**Objetivos orientativos.** En la simulación, un menú simple ronda los 650–800 ms y un diálogo ya escrito, menos de 1 s; un
menú conocido, 100–250 ms. No se alcanzan los 300–500 ms de un diálogo ni siempre los 100 ms de lo ya conocido: la
lectura simulada ya cuesta 400 ms. Lo que tarda la consola hay que medirlo en ella.

## 2. Barras de botones
La barra se cortaba solo si reconocía los botones. Ahora se separa por los huecos entre letras y por los botones leídos,
en inglés y japonés; PaddleOCR da la celda de cada letra sin comerse el hueco. Una frase con puntuación, artículos o
partículas no se corta nunca. En la barra apretada de prueba: 1 acción de 7 en la 0.4.5, 7 de 7 ahora. Si no cabe se usa la
forma breve («Registro» por «Registro de eventos») y, si tampoco, queda el original y la traducción va a la pantalla
inferior.

## 3. Vocabulario
Los nombres compuestos se arman con reglas y las palabras de varios sentidos se deciden por lo demás que hay en pantalla.
Todo lo de esta tabla se comprobó con los modelos reales de Bergamot y con el código nuevo:

| Original | Solo el motor | 0.4.6 |
|---|---|---|
| Handmade Staff | Personal hecho a mano | Bastón hecho a mano |
| Iron Axe | Chila de Hierro | Hacha de hierro |
| Fishing Rod | Varilla de pescar | Caña de pescar |
| Gathering Tools | Herramientas de reunión | Herramientas de recolección |

Orden de prioridad: corrección del juego, glosario general, nombres protegidos, vocabulario según la pantalla, motor.
**«Kurken» / «sudores» sigue abierto**: no se puso ningún arreglo a medida; hace falta la captura comparativa.

## 4. Consumo y calor
Auditado: capturas, comparación, OCR, repeticiones, memoria temporal, traducción y dibujo.
- Un renglón con los mismos píxeles no se reconoce otra vez (hasta 128 en memoria).
- Un menú que entra cuesta una lectura en vez de dos a cinco.
- **Android avisa del calor** (`PowerManager`, sin permisos). Desde «grave» se trabaja a ritmo de Ahorro hasta que baje. Se ve en
  Diagnóstico. Si la consola no lo informa, no hace nada.
- Lecturas por minuto en una escena que nunca para: 16 en Ahorro, 30 en Equilibrado y 61 en Diálogos rápidos, si trae texto nuevo.

**No se afirma ninguna mejora de temperatura, batería ni FPS.** La memoria usada tampoco se comparó con la 0.4.5; por cálculo,
las copias para comparar y las 8 pantallas recordadas suman unos 2,5 MB. La tabla para medirlo
está en `PRUEBAS_AYN_THOR.md`, bloque F.

## 5. Tamaño

| Contenido del APK (bytes) | 0.4.5 | 0.4.6 | Cambio |
|---|---|---|---|
| `libopencv_java4.so` (imagen) | 23.972.544 | 8.063.648 | −15.908.896 |
| `libtranslate_jni.so` (ML Kit Translation) | 16.361.032 | 16.361.032 | 0 |
| Modelos de PaddleOCR | 12.595.448 | 12.595.448 | 0 |
| `libmlkit_google_ocr_pipeline.so` y sus modelos | 14.748.276 | 14.748.276 | 0 |
| `libbergamot_jni.so` | 3.063.480 | 3.063.480 | 0 |
| MNN (`libMNN`, `libMNN_Express`, `libllm`, `libmnn-chat`) | 5.121.760 | 5.121.760 | 0 |
| `libc++_shared.so` y `liblanguage_id_l2c_jni.so` | 2.312.456 | 2.312.456 | 0 |
| Código (`classes.dex`) | 3.581.652 | 3.614.444 | +32.792 |
| **APK firmado** | **85.868.277** | **69.992.181** | **−15.876.096** |

- **Instalada:** las bibliotecas van sin comprimir y Android las usa desde el propio APK, así que ocupa lo del APK más lo que
  Android compile al instalar, que cambia con cada consola. No se ha medido en la Thor: se ve en *Ajustes de Android →
  Aplicaciones → Traductor*.
- **Modelos descargables, aparte y sin cambios:** Bergamot 35–55 MB por dirección, ML Kit unos 30 MB por idioma, Meiki 47 MB,
  MangaOCR 70 MB, HY-MT2 1 GB, Qwen 1,4 GB y Gemma 2,9 GB.

### OpenCV
Se compila la misma versión 4.13.0 solo con `core` e `imgproc` (`scripts/opencv/compilar.sh`), que cubren lo que usan PaddleOCR,
Meiki y MangaOCR: cambio de color, tamaño, giros, perspectiva, umbral, contornos, rectángulo mínimo, relleno y enfoque.
Salen vídeo, cámara, redes neuronales, calibración y el resto. Ningún motor se retira.
- **Funciones:** las 40 llamadas nativas que quedan en el APK existen en la biblioteca reducida.
- **Precisión:** en la misma captura de prueba, la completa y la reducida dan los mismos 28.215.603 bytes de resultados. Se
  comprueba en cada compilación de GitHub (`scripts/opencv/comparar.sh`) con el código ARM de la entrega y el cargador de
  Android en un procesador simulado; si algo difiere, no se publica.
- **Velocidad:** conserva las aceleraciones de ARM de la oficial (Carotene y KleidiCV 0.7.0). La oficial reparte trabajo entre
  núcleos con TBB y la reducida con el sistema de Android. En el simulador los tiempos quedan parejos, salvo `warpAffine` (16 ms frente a 9), que solo usan Meiki y MangaOCR; pero eso **no vale como
  medida de velocidad**: hay que verla en la consola (Diagnóstico, «Reconocer el texto»).
- **Símbolos:** la biblioteca va sin símbolos, como la oficial. Se puede reconstruir igual desde el script.

## 6. Medidas en Diagnóstico
Botón → primera mirada, imagen leída, primer texto y traducción completa; lo mismo para los cambios sin tocar nada; espera a
que la pantalla se pare; comprobación previa; traducciones no enseñadas; pantallas y renglones que no se releyeron. Primera,
mediana y p95. Si algo no se ha medido, lo dice.

## 7. Pruebas
- **Unitarias y de simulación (servidor):** 1.507, 0 fallos, 1 omitida
- **Pantallas inventadas:** 41 de 41 sin fallos contados (`COMPATIBILIDAD.md`).
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la 0.4.5 y conservó idioma, motor, modo de lectura y rendimiento;
  abrió sin cierres. PaddleOCR, con el OpenCV reducido, leyó sin errores una frase japonesa inclinada. Una comparación más
  larga de motores se detuvo sin terminar tras 18 minutos: el procesador es simulado. **Sin juego ni traducción en marcha.**
- **AYN Thor:** ninguna. Tampoco se ha probado con un juego real.

Las 25 situaciones pedidas están en `TransitionTest`, `RegionsWhileLiveTest`, `GameTermsTest`, `ControlBarTest` y `CompatibilityTest`, salvo lo que solo existe en un
aparato: consumo, temperatura, mando y doble pantalla.

## 8. Límites y pendientes
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- No se añadió una segunda lectura de los fragmentos dudosos ni lectura a varias escalas: sin capturas reales no hay cómo saber
  si mejoran, y las dos gastan más.
- El cierre del editor de regiones de la 0.4.4 sigue sin causa demostrada.
- Firma, identificador, traspaso y secretos: sin cambios.
