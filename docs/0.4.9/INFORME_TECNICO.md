# Informe técnico de la 0.4.9

Versión centrada en jugar de verdad: andar, pelear, recoger objetos y hablar. **Nada de esto se ha medido en la AYN Thor.** Hay cuatro clases de datos, y no se mezclan:
- **Simulación:** el código real con escenas dibujadas y un reloj simulado (470 ms por lectura entera, como en la consola). Compara versiones con las mismas escenas.
- **Servidor:** los modelos reales en un procesador de servidor. Comparan acierto. Sus tiempos no son los de la consola.
- **Emulador:** la app en Android simulado. Sus tiempos no valen.
- **AYN Thor:** solo los datos de la 0.4.8 que diste.

## 1. Objetivos
| Objetivo | Resultado | Estado |
|---|---|---|
| De 46 a 23 lecturas enteras por minuto o menos | Partida simulada de 4 minutos: de 13,8 a @@FULLMIN@@ | Baja a menos de la mitad. Falta la consola |
| Tiempo de OCR del 42 % al 20–25 % | Trabajo de lectura simulado: @@WORK@@ | Si la consola repite esa proporción, quedaría cerca del 17 %. Es un cálculo, no una medida |
| Superficie media del 92 % a menos del 50 % | Partida simulada: del 76 al @@SURF@@ | Cumplido en simulación, salvo al explorar sin texto (74–90 %): ahí apenas se lee, pero lo poco que se lee es entero |
| Traducciones obsoletas, la mitad por minuto | Texto a la vista sin su original: de 4.550 a @@STALE@@ ms en 4 minutos | Cumplido en simulación con otra medida; Diagnóstico ya da la de la consola |
| Mucho menos procesador | **Sin dato** | Falta la consola |
| 10–15 °C más, como máximo | **Sin dato** | Falta la consola |
| OCR de 250 ms de mediana | **Sin dato.** El motor no es más rápido; lee menos superficie | Falta la consola |
| Primera traducción en 500–750 ms | Avisos, combate, subtítulos y opciones: 300–750 ms de costumbre; menús nuevos, 750–900 | Casi siempre en simulación |
| Diálogo sencillo completo en 300–500 ms | Escena quieta: 350–850 ms. En marcha: 350–1.000 | **No cumplido del todo** |
| Menú conocido en 100–200 ms | 250 ms | **No cumplido.** Igual que en la 0.4.8 |
| p95 menor de 2 s | @@P95@@ | Cumplido por poco en simulación |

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
«Trabajo» son lecturas equivalentes a una pantalla entera. «En verse», de cuando aparece el texto a cuando se ve su traducción.

@@TABLE@@

Ningún texto que estuviera 1,5 s o más se perdió en ninguna de las dos versiones.
- Peor que antes: el diálogo que se escribe despacio (más lecturas, siempre de un 5 % de la pantalla).

## 4. Parpadeo
Causas encontradas y corregidas:
- Letras sueltas sobre una escena en marcha: se daban por idas al cambiar el paisaje de detrás. Ahora se miran los trazos fijos.
- El nombre de quien habla se quitaba en cada frase por si la frase era su continuación. Ahora se comprueba una vez y se recuerda.
- Un aviso en un sitio donde antes no había nada que leer podía no leerse. Encontrado con las pruebas nuevas.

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

| Búsqueda / reconocimiento | Textos exactos en inglés (6 pantallas) | Cajas |
|---|---|---|
| Completa / completa | 101 de 108 | 107 |
| Media / completa | 103 de 108 | 107 |
| Media / media | @@HH@@ | 107 |

En japonés, 54 de 54 con completa y 36 de 36 con media en las pantallas que acabaron. La media precisión no pierde nada en esta muestra. **Su tiempo no se sabe**: solo «Comparar motores» en la consola lo dirá. Por eso no es el automático.

**ML Kit.** @@MLKIT@@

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

- **Automáticas:** @@N@@, 0 fallos, 1 omitida.
- **Emulador:** @@EMU@@
- **AYN Thor:** ninguna.

## 11. Límites
- Un menú animado de menos de un segundo no se distingue de una escena en marcha, así que un aviso que sale justo al echar a andar espera hasta un segundo más.
- La simulación da el texto por bien leído: mide cuándo y cuánto se lee, no el acierto.
- Modo avión: ninguna parte nueva usa Internet.
- Sin modelos, permisos ni dependencias nuevos. Firma, identificador, traspaso y secretos: sin cambios.
