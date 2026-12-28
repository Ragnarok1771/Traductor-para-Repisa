# Informe técnico — Traductor 0.4.7

versionCode 110. **Nada de esta versión se ha probado en la AYN Thor.** Cada dato dice de dónde sale:
- **Simulación:** un juego dibujado con reloj propio; leer cuesta siempre 400 ms y traducir 60. Compara versiones con las mismas entradas.
- **Servidor:** los modelos reales de PaddleOCR en un procesador x86. Sirve para comparar entre sí, no para saber cuánto tarda la consola.
- **Consola:** las medidas que copiaste de la 0.4.6.

## 1. Qué decían las medidas de la 0.4.6 en la consola
| Dato | Explicación |
|---|---|
| Equilibrado, pero 9.000 ms de intervalo | Valor heredado de una versión anterior. Un cambio sin botón podía esperar hasta 9 s. **Corregido.** |
| Leer con OCR, 665 ms de mediana | Siempre se leía la pantalla entera. Ahora, solo lo que cambió. |
| 534 traducciones reutilizadas y 0 pantallas | La memoria de pantallas exigía una imagen idéntica y sin ninguna caja nuestra: casi nunca se daba. **Rehecha.** |
| 109 traducciones no enseñadas | Son las que se comprobaron justo antes de dibujar y ya no coincidían. No se sabe cuántas eran necesarias: ahora Diagnóstico separa las que ya no tenían texto debajo de las que seguían ahí. |
| Cambio → primer texto, 1.736 ms | Suma de esperar a que la pantalla se pare, leer, esperar la letra a letra (1.019 ms de mediana cuando actuó) y traducir. |
| 50 °C sin Traductor, 74–75 °C con él | El OCR ocupó cerca del 13 % del tiempo. Queda sospechosa la copia permanente de cada fotograma. **Sin demostrar.** |

## 2. 0.4.6 y 0.4.7 con las mismas entradas (simulación)
Pantalla entera, que es como captura la Thor. Las pruebas nuevas se ejecutaron también sobre el código de la 0.4.6.

| Situación | 0.4.6 | 0.4.7 |
|---|---|---|
| Menú nuevo sin animación, completo | 750 ms | 750 ms |
| Menú que entra en 0,8 s, completo | 1.450 ms | 1.450 ms |
| Menú ya conocido | 250 ms, 0 lecturas | 250 ms, 0 lecturas |
| Cinco cambios rápidos y parar (cinco cadencias) | 600–1.200 ms; restos viejos 1.300 ms en total | 550–950 ms; 550 ms |
| 14 diálogos letra a letra, desde que acaban | media 1.545 ms, peor 2.750 | media 1.109 ms, peor 1.560 |
| Diálogo que se escribe en 1,5 s | 4.300 ms | 2.800 ms |
| Subtítulos que cambian solos (cuatro) | 800–1.600 ms | 800–1.000 ms |
| Menú nuevo tras 9 s de pausa, sin botones | 2.900 ms, con lo viejo a la vista 2.250 ms | 750 ms, sin nada viejo |
| Texto de poco contraste que desaparece | no se quita | se quita en 600 ms o menos |
| Cambia solo la descripción | se lee toda la pantalla | se lee solo esa zona |
| Un minuto con el fondo animado | 19 lecturas | 18 lecturas |
| Tres minutos quieta | 0 lecturas | 0 lecturas |
| 20 s pulsando sin parar | 7 lecturas | 7 lecturas |

**Donde no mejora:** un menú nuevo entero tarda lo mismo, porque hay que leerlo entero. Volver a una pestaña ya vista tarda 650 ms en
vez de 600, con una lectura menos. Dos de los cuatro subtítulos salen 200 ms antes o después según dónde caiga la mirada.

La simulación cobra siempre 400 ms por lectura, así que **no refleja** el ahorro de leer solo una parte. Ese ahorro, en el servidor con el modelo real:

| Qué se lee (Preciso, 2 hilos) | Tiempo | Procesador |
|---|---|---|
| La pantalla entera, 10 textos | 1.350 ms | 2.539 ms |
| Media pantalla, 5 textos | 596 ms | 1.131 ms |
| Solo una descripción de 700×200 | 84 ms | 161 ms |

## 3. Objetivos del encargo
| Objetivo | Estado |
|---|---|
| Menú conocido, 100–200 ms | 100–250 ms en simulación. |
| Diálogo nuevo, 300–500 ms | **No se alcanza en simulación** (la lectura simulada ya cuesta 400). Depende de lo que tarde en la consola leer solo la caja del diálogo. |
| Menú nuevo simple, menos de 1 s | 750 ms en simulación, si no entra con animación. |
| Pantalla quieta sin repetir OCR | 0 lecturas en tres minutos de simulación. |
| Quitar lo obsoleto en menos de 200 ms desde que se detecta | En la simulación se quita en la misma mirada que ve el cambio. Si el contraste no deja comprobarlo, hasta 3 s. |
| 10–15 °C como mucho, y sin perder FPS | **Sin medir.** Bloque E de la guía. |

## 4. Textos flotantes
El comprobador usaba un umbral fijo: con poco contraste, un texto que ya no estaba «seguía» para siempre. Ahora el umbral sale del
contraste de cada texto y hay tres respuestas: sigue, se fue o no se sabe. «Se fue» quita solo esa caja; «no se sabe» tiene un límite de 3 s.
Si se quitó de más y al releer sigue ahí, la siguiente vez espera más: no hay parpadeo ni bucle.

## 5. Lectura
### Navegación rápida
Nunca hay más de una lectura a la vez y ninguna se acumula. No se añadió una espera fija. No se corta a la mitad una lectura ya empezada: el
menú definitivo se lee al acabar esa, y ese retraso ya está en los tiempos de arriba.

### Preciso, Rápido y Adaptativo (servidor, 15 escenas de 1920×1080 con 10 textos)
| | Acierto | Detectar | Reconocer | Procesador | Memoria del proceso |
|---|---|---|---|---|---|
| Preciso (1920), 4 hilos | 98 % | 473 ms | 204 ms | 2.143 ms | 528 MB |
| Preciso, 2 hilos | 98 % | 681 ms | 310 ms | 1.862 ms | 529 MB |
| Rápido (960), 4 hilos | 96 % | 115 ms | 193 ms | 1.118 ms | 243 MB |
| Rápido, 2 hilos | 96 % | 163 ms | 295 ms | 887 ms | 237 MB |

- **Rápido pierde letra diminuta:** a 13 px en inglés baja de 98 a 76 %, y a 14 px en japonés, de 97 a 88 %. Con letra normal, de fantasía,
  tenue, sobre dibujos y vertical, igualan. En japonés retro los dos fallan (92 y 88 %).
- **No probado:** Rápido usa además media precisión (fp16), que este procesador no tiene. En la consola puede ser más rápido y cambiar alguna letra.
- **Dos hilos:** entre 13 y 20 % menos procesador y entre 45 y 50 % más de tiempo. Se quedan cuatro.
- **Adaptativo:** busca a 960 y repite a 1920 si ve letra de menos de 24 px o algo que descartó. Con solo la primera señal perdió 5 de 24
  textos diminutos aislados entre letra grande; con las dos, 2 de 36. Preciso no perdió ninguno en las 24 escenas comunes. **Se ofrece para probarlo, no viene elegido.**
- Repetir solo los renglones dudosos no sirve: el recorte que se reconoce sale siempre de la imagen original; lo que Rápido pierde son textos que ni encuentra.

*Diagnóstico → Comparar motores* repite esta comparación en la consola: tres niveles, cuatro y dos hilos, letra pequeña, de fantasía, retro y
vertical, con acierto, tiempo, procesador y memoria.

## 6. Calor: dónde se gasta
| Etapa | Cuándo | Coste conocido |
|---|---|---|
| Copia de cada fotograma (permiso de captura) | Siempre que hay sesión, a los FPS del juego y a resolución completa | **Desconocido en la consola.** No se puede pedir a Android menos fotogramas. Se cuenta en Diagnóstico. |
| Copiar la imagen a memoria | Solo al mirar | 6 ms en la consola (0.4.6) |
| Comparar con la anterior | Solo al mirar, unos 200 KB por imagen | un par de ms |
| OCR | Solo si hay algo nuevo y quieto | 665 ms en la consola con pantalla entera |
| Traducir | Solo texto que no esté guardado | 79 ms |
| Dibujar | Solo si cambia algo | 12 ms |
| Nuestras propias cajas | Se tapan antes de comparar | no provocan lecturas |

Apagar la copia con la pantalla quieta exigiría desconectar la pantalla virtual, y el firmware AYN tiene un bloqueo conocido ahí: se descartó.
En su lugar, **«Con fotos sueltas»** mira con el servicio de accesibilidad y no copia nada entre medias. En simulación, un menú nuevo queda
completo entre 900 y 1.100 ms en vez de 750. Es la prueba que dirá si el calor viene de la captura.

## 7. Traducción
Orden: corrección del juego, glosario general, nombres protegidos, vocabulario según la pantalla, vocabulario general y motor. Con 80 objetos inventados que
no se usaron para escribirlo, 65 quedaron resueltos sin motor. Bergamot solo dejaba unos 22 claramente mal («Champiñosos», «Pelfo de lobo»).
**Kurken Sweets / Sweats:** el vocabulario traduce bien «Sweets»; si el OCR lee «Sweats», el error es de lectura. Falta una captura para saberlo.

## 8. Diagnóstico
Añade duración, forma y tamaño de captura, imágenes entregadas y miradas, intervalo real, lecturas parciales, superficie leída, motores que tradujeron de
verdad, aciertos del glosario, traducciones no enseñadas por motivo y margen térmico de Android. **Límite:** si la pantalla cambia sola entre dos miradas, no
se sabe cuándo empezó. La línea «Margen» dice cuánto pudo ser; con un botón sí se sabe.

## 9. Limpieza y memoria
- Tras 130 menús distintos la memoria de la simulación no crece (94,7 → 94,1 MB). Las pantallas recordadas son 12 como mucho.
- Veinte arranques y paradas seguidos no dejan captura, permiso ni estado activo.
- Al detener, el motor de lectura sigue cargado para volver a empezar rápido; Android lo recupera si necesita memoria. No trabaja mientras tanto.
- No se retira ninguna biblioteca más: las que quedan se usan. El tamaño del APK está en la Pre-release; la 0.4.6 medía 69.992.181 bytes.
- Lectura, traducción y presentación siguen separadas de las pantallas, que es lo que hará falta para Repisa. No se empezó esa integración.

### Un cierre encontrado y corregido
En el emulador, la app se cerró cuando el servicio de accesibilidad se desconectó mientras Android hacía una foto: la imagen llegaba a una cola ya
cerrada. El fallo venía de antes, pero «Con fotos sueltas» usa ese camino todo el rato. Ahora la foto se descarta. Tiene su prueba.

## 10. Pruebas pedidas
| | Situación | Dónde |
|---|---|---|
| 1–3 | Menús seguidos, cambios sin botón, listas | Simulación (`TransitionTest`) |
| 4–5 | Poco contraste; texto que desaparece | Simulación y unitarias |
| 6–8 | Fondos animados, diálogos automáticos y letra a letra | Simulación |
| 9–11 | Cajas viejas, lectura parcial, regiones durante la traducción | Simulación |
| 12–13 | Caché entre sesiones y glosario cambiado | Unitarias (`StoredTranslationsTest`, `GroupTranslatorTest`) |
| 14–15 | 9 s heredados y perfiles | Unitarias |
| 16 | Inglés y japonés | Unitarias y 41 pantallas inventadas con el modelo real |
| 17 | Sin Internet | Emulador: inicio y lectura sin conexión. Traducir sin conexión, en la consola |
| 18–19 | Arranques repetidos; fallos de captura y OCR | Simulación |
| 20 | Sesión larga | Simulación |

- **Automáticas:** 1.538, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la 0.4.6 con una pausa de 9 s puesta a propósito: conservó ajustes, color, glosario y los 15 archivos de modelos, corrigió la pausa y avisó. Se inició y detuvo varias veces seguidas sin dejar captura ni notificación. Sin conexión y con fotos sueltas, el lector Adaptativo terminó una lectura completa. Ahí apareció un cierre, ya corregido; con el arreglo no se repitió. **Sin juego ni traducción sobre la pantalla**, y los tiempos no valen: el procesador es simulado.
- **AYN Thor:** ninguna. Tampoco con un juego real.

## 11. Pendiente
- Temperatura, FPS, consumo y tiempos en la consola.
- «Kurken» y el cierre del editor de la 0.4.4 (editor ya retirado).
- Un texto que nunca deja de moverse no se traduce sobre el juego.
- Firma, identificador, traspaso y secretos: sin cambios.
