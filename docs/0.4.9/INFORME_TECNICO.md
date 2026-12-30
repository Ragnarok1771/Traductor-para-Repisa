# Informe técnico de la 0.4.9

Versión centrada en jugar de verdad: andar, pelear, recoger objetos y hablar. **Nada de esto se ha medido en la AYN Thor.** Hay cuatro clases de datos, y no se mezclan:
- **Simulación:** el código real con escenas dibujadas y un reloj simulado (470 ms por lectura entera, como en la consola). Compara versiones con las mismas escenas.
- **Servidor:** los modelos reales en un procesador de servidor. Comparan acierto. Sus tiempos no son los de la consola.
- **Emulador:** la app en Android simulado. Sus tiempos no valen.
- **AYN Thor:** solo los datos de la 0.4.8 que diste.

## 1. Objetivos
| Objetivo | Resultado | Estado |
|---|---|---|
| De 46 a 23 lecturas enteras por minuto o menos | Partida simulada de 4 minutos: de 13,8 a 6,3 | Baja a menos de la mitad. Falta la consola |
| Tiempo de OCR del 42 % al 20–25 % | Trabajo de lectura simulado: de 42,1 a 17,6 pantallas en 4 minutos, un 58 % menos | Si la consola repite esa proporción, quedaría cerca del 18 %. Es un cálculo, no una medida |
| Superficie media del 92 % a menos del 50 % | Partida simulada: del 76 al 45 % | Cumplido en simulación, salvo al explorar sin texto (74–90 %): ahí apenas se lee, pero lo poco que se lee es entero |
| Traducciones obsoletas, la mitad por minuto | Texto a la vista sin su original: de 4.550 a 2.550 ms en 4 minutos | **Se queda en un 44 %**, y con otra medida. Diagnóstico da ya la de la consola |
| Mucho menos procesador | **Sin dato** | Falta la consola |
| 10–15 °C más, como máximo | **Sin dato** | Falta la consola |
| OCR de 250 ms de mediana | **Sin dato.** El motor no es más rápido; lee menos superficie | Falta la consola |
| Primera traducción en 500–750 ms | Avisos, combate, subtítulos y opciones: 300–750 ms de costumbre; menús nuevos, 750–900 | Casi siempre en simulación |
| Diálogo sencillo completo en 300–500 ms | Escena quieta: 350–850 ms. En marcha: 350–1.000 | **No cumplido del todo** |
| Menú conocido en 100–200 ms | 250 ms | **No cumplido.** Igual que en la 0.4.8 |
| p95 menor de 2 s | Partida de 4 minutos: de 3.000 a 1.700 ms | Cumplido por poco en simulación |

## 2. Qué gastaba al jugar
Al andar cambia toda la pantalla, y para la 0.4.8 eso era «había cambiado casi todo»: 208 de las 209 lecturas enteras de tu sesión.

| Cambio | Cómo |
|---|---|
| Distinguir interfaz de paisaje | Los trazos que no se mueven mientras la escena se mueve son la interfaz. Se usan los puntos que ya se comparaban: sin modelo nuevo |
| Leer solo eso | Lectura parcial de esas zonas; lo ya leído que sigue igual no se repite |
| No perder nada | Repaso entero cada cierto tiempo, y una pista de «parece letra» en una sola imagen |
| Presupuesto de trabajo | Cada lectura sin nada nuevo alarga la siguiente espera por 1,5 y se reserva un descanso cuatro veces mayor que lo que costó. Un texto nuevo no espera. No depende del aviso de calor de Android, que sigue actuando igual |
| Cambio de luz | Los mismos bordes, todos más fuertes o más débiles a la vez, son la misma pantalla |

La clasificación por contenido del encargo (diálogo, misión, objeto…) no se hizo con nombres. La prioridad sale de tres señales: texto nuevo y quieto primero, menús después, paisaje al final. Una etiqueta equivocada podría esconder un aviso; estas señales, no.

## 3. Mismas escenas, 0.4.8 y 0.4.9 (simulación, pantalla entera)
«Trabajo» son lecturas equivalentes a una pantalla entera. «En verse» va de cuando aparece el texto a cuando se ve su traducción.

| Escena | Lecturas (enteras) | Trabajo | En verse | Parpadeos |
|---|---|---|---|---|
| **Partida de 4 minutos, todo mezclado** | 95 (55) → 62 (25) | 42,1 → 17,6 | 800 / 3.000 → 900 / 1.950 | 8 → 5 |
| Explorar girando la cámara, 60 s | 21 (13) → 9 (8) | 9,8 → 4,5 | — | 0 → 2 |
| Andar y saltar, 40 s | 20 (10) → 7 (5) | 8,3 → 2,9 | — | 2 → 1 |
| Combate con efectos, 40 s | 45 (9) → 13 (3) | 9,4 → 2,5 | 1.250 / 2.250 → 550 / 900 | 8 → 1 |
| Recoger objetos, 40 s | 28 (12) → 22 (3) | 11,5 → 2,8 | 650 / 1.800 → 300 / 1.200 | 7 → 0 |
| Avisos que aparecen y se van poco a poco, 72 s | 39 (9) → 33 (5) | 15,0 → 4,8 | 1.500 / 2.400 → 700 / 1.150 | 2 → 1 |
| Luz que cambia, 40 s | 28 (14) → 19 (5) | 10,1 → 3,2 | 1.100 / 1.100 → 1.100 / 1.100 | 1 → 0 |
| Cuadro transparente en marcha, 24 s | 14 (6) → 7 (2) | 4,3 → 1,6 | 850 / 1.550 → 500 / 1.200 | 0 → 1 |
| Conversación en marcha, 25 s | 19 (7) → 9 (2) | 6,5 → 2,0 | 2.450 / 2.800 → 750 / 1.250 | 5 → 1 |
| Subtítulos en marcha, 36 s | 18 (12) → 15 (4) | 8,0 → 3,1 | 1.300 / 1.450 → 700 / 1.350 | 0 → 0 |
| Opciones que duran 3 s, 25 s | 15 (2) → 12 (2) | 6,0 → 2,3 | 1.100 / 1.750 → 600 / 650 | 4 → 0 |
| Abrir y cerrar inventario, 30 s | 9 (6) → 5 (3) | 5,5 → 2,8 | 2.050 / 3.450 → 750 / 750 | 1 → 0 |
| Letra a letra, quieto, 14 s | 7 (0) → 7 (0) | 0,5 → 0,5 | 1.750 / 1.800 → 800 / 850 | 0 → 0 |
| Igual, sin punto final | 6 (0) → 6 (0) | 0,5 → 0,5 | 450 / 1.800 → 450 / 850 | 0 → 0 |
| Igual, con una pausa en la coma, 6 s | 2 (0) → 2 (0) | 0,2 → 0,2 | 350 / 350 → 350 / 350 | 0 → 0 |
| Letra a letra en marcha, 14 s | 13 (5) → 14 (1) | 4,3 → 1,8 | 1.050 / 2.450 → 800 / 1.000 | 0 → 0 |
| Letra a letra despacio, 19 s | 15 (0) → 31 (0) | 1,2 → 2,8 | 450 / 1.600 → 450 / 500 | 0 → 0 |

«En verse» es mediana / peor, en milisegundos.

Ningún texto que estuviera 1,5 s o más se perdió en ninguna de las dos versiones.
Lo que no mejora o empeora:
- El diálogo que se escribe despacio se lee el doble de veces, siempre un 5 % de la pantalla.
- En la partida larga la mediana sube de 800 a 900 ms: es el menú que se abre justo después de un combate. La peor espera baja un tercio.
- Al explorar sin texto nuevo, un rótulo fijo parpadeó dos veces en un minuto; en la 0.4.8, ninguna.

## 4. Parpadeo
Causas encontradas y corregidas:
- Letras sueltas sobre una escena en marcha: se daban por idas al cambiar el paisaje de detrás. Ahora se miran los trazos fijos.
- El nombre de quien habla se quitaba en cada frase por si la frase era su continuación. Ahora se comprueba una vez y se recuerda.
- Encontrados con las pruebas nuevas y corregidos antes de entregar: un aviso en un sitio que se había dado por vacío, o leído cuando apenas asomaba, podía quedarse sin traducir.

## 5. Menús
- Las opciones que se leyeron por separado siguen separadas al releer solo una parte.
- Una traducción que no cabía se quedaba sin dibujar para siempre. Ahora se vuelve a intentar.
- Mover la selección cuando solo cambia el color: 0 lecturas en el menú de prueba (antes, una por movimiento). Si la fila además se desplaza, se leen trozos.

## 6. Lectura
| Prueba en servidor, letras mal | 0.4.8 | Con margen | Y segunda lectura |
|---|---|---|---|
| Inglés, letra normal (540) | 15 | 1 | 1 |
| Japonés horizontal (162) | 5 | 3 | 0 |
| Japonés vertical (132) | 11 | 6 | 6 |
| Inglés pequeño, borroso o de poco contraste (243) | 26 | 21 | 18 |
| Japonés pequeño, borroso o de poco contraste (71) | 24 | 21 | 20 |

- La segunda lectura alcanza al 5–20 % de los renglones, una vez cada uno, y solo vale si es más segura en todo.
- «クエスト一覧» se leía siempre con una raya en lugar de «一». Corregido.
- Las muestras son pequeñas.

## 7. Vocabulario
- «Ashen Sand» → «Arena cenicienta», «Snake Slough» → «Muda de serpiente», «Wasser Wheat» → «Trigo de Wasser». Los otros cinco del encargo ya salían bien y tienen prueba.
- Los nombres que el motor deja igual conservan su forma: «Trigo de Wasser».
- Una letra perdida se corrige solo en inglés, con un único candidato, longitud suficiente y lectura dudosa. Nunca nombres protegidos, cifras, siglas ni palabras cortas.
- «Aite Ore» perdió varias letras: no se inventa. Con los márgenes nuevos, «Amatite Ore» se leyó bien en las pruebas de servidor. No se ha comprobado con tu juego.
- «Kurken» sigue abierto.

## 8. Lectores
**Híbrido.** Busca a tamaño completo y a media precisión donde el procesador puede; reconoce a precisión completa. Probado con el procesador de la consola imitado en el servidor, en pantallas inventadas de 18 textos:

| Búsqueda / reconocimiento | Textos exactos en inglés | Cajas |
|---|---|---|
| Completa / completa | 83 de 90 | 89 |
| Media / completa | 85 de 90 | 89 |
| Media / media | 68 de 72 (la completa, 66 en esas mismas) | 71 |

En japonés, 54 de 54 con completa y 36 de 36 con media en las pantallas que acabaron. La media precisión no pierde nada en esta muestra. **Su tiempo no se sabe**: solo «Comparar motores» en la consola lo dirá. Por eso no es el automático.

**ML Kit.** Probado con el comparador nuevo en el emulador, dos vueltas:

| Pantalla | Inglés | Japonés |
|---|---|---|
| Diálogos y menús normales | 100 % | 96–100 % |
| Letra pequeña y de fantasía | 100 % | 100 % |
| Cuadro transparente y subtítulo sobre paisaje | 100 % | 95–100 % |
| Menú de dos columnas | 99 % | 71 %: se deja las cifras |
| Retro ampliado | **72 %** | **83 %** |
| Vertical | — | 89 % |
| Letras bien en total | 98 % | 89 % |

En textos retro parecidos, PaddleOCR acertó el 98 % de las letras en el servidor (4 mal de 212). ML Kit es rápido (108 ms en tu consola) y sirve como opción en inglés con letra normal. **No se hace automático**: pierde en retro y en japonés. La comparación con PaddleOCR es orientativa: las imágenes retro las dibujaron dos programas distintos.

**Lector según la pantalla.** No se hace. Tener dos abiertos gasta memoria y abrir otro cuesta más que leer. Adaptativo sigue siendo el mejor equilibrio demostrado.

**Hilos.** Siguen siendo tres. En tu comparación, cuatro hilos ganaron 7 ms y gastaron un 4 % menos de procesador, en una sola vuelta y con la consola caliente. El comparador nuevo hace dos vueltas en orden inverso: si se repite, se cambia.

## 9. Diagnóstico y comparador
- El método de captura es el usado en la sesión y se conserva al detenerla.
- Nuevo: lecturas con la escena en marcha y quieta, por minuto, sin texto, sin nada nuevo y evitadas; tiempo de buscar, de repasar letra diminuta y de reconocer; renglones leídos dos veces; espera desde que el texto está completo, y por qué se dio por completo.
- «Un botón del juego» salía como causa de ocultar los cuadros. No lo era: ahora es «último botón notado».
- El coste real de las 675 zonas de letra diminuta de tu sesión no se conoce: la 0.4.8 no lo medía. La 0.4.9 sí.
- Comparador: 14 pantallas en japonés y 12 en inglés, con menú de dos columnas, cuadro transparente, subtítulo sobre paisaje, retro, fantasía y vertical.

## 10. Batería de pruebas
| Situación | Dónde |
|---|---|
| Explorar, girar la cámara, andar y saltar, combate, recoger objetos, avisos cortos y fundidos, luz que cambia, cuadro transparente, conversación automática, subtítulos, opciones con tiempo, abrir y cerrar inventario, letra a letra con y sin punto, con pausa y despacio, partida de 4 minutos | Simulación (`PlayTest.kt`) |
| Desplazarse deprisa, cambiar la selección, menús que entran, captura que se pierde y vuelve, OCR que falla y se recupera | Simulación (`TransitionTest`, `PlayMenuTest`) |
| Inglés, japonés horizontal y vertical, retro, letra pequeña | Servidor, con los modelos reales |
| Menú de dos columnas, cuadro transparente, retro con ML Kit | Emulador |
| Modo avión, sesión larga de verdad, temperatura, FPS | **Pendiente en la consola** |

- **Automáticas:** 1.595, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló y «Comparar motores» terminó las dos vueltas con ML Kit en inglés y japonés. Con PaddleOCR no llegó a terminar: el procesador simulado es demasiado lento. **Sin juego ni traducción en pantalla**, y la actualización sobre la 0.4.8 no se ensayó ahí.
- **AYN Thor:** ninguna.

## 11. Límites
- Un menú animado de menos de un segundo no se distingue de una escena en marcha, así que un aviso que sale justo al echar a andar espera hasta un segundo más.
- La simulación da el texto por bien leído: mide cuándo y cuánto se lee, no el acierto.
- Modo avión: ninguna parte nueva usa Internet.
- Sin modelos, permisos ni dependencias nuevos. Firma, identificador, traspaso y secretos: sin cambios.

## 12. Entrega
[Pre-release v0.4.9](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.9), `Traductor-0.4.9-arm64.apk`, 70.090.485 bytes, SHA-256 `76a68bc22a95a2dc7b73aebe27f719f32786ac56b98738f7739d6b604e2e1d8a`, confirmación `a6120f6`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52650710740).
Firma permanente y traspaso comprobados después de descargarlo. 32.768 bytes más que la 0.4.8. Mismos permisos. El primer intento de compilación se detuvo porque GitHub no pudo descargar una pieza de las pruebas; el segundo, con el mismo código, pasó entero.
