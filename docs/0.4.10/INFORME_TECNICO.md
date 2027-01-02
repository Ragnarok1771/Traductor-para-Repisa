# Informe técnico de la 0.4.10

Versión para dejarle sitio al juego. **Nada de esto se ha medido en la AYN Thor.** Hay cuatro clases de datos, y no se mezclan:
- **Simulación:** el código real con escenas dibujadas y un reloj simulado. Compara versiones con las mismas escenas.
- **Servidor:** los modelos reales en un procesador de servidor. Comparan acierto, no tiempos de la consola.
- **Emulador:** la app en Android simulado, sin juego. Sus tiempos no valen.
- **AYN Thor:** solo los datos de la 0.4.9 que diste.

## 1. El orden de apertura
Lo que mediste: primero el juego, 30 FPS; primero Traductor, 24–25 al empezar y 15–20 después, con Adaptativo y con Rápido.

**La causa exacta no está demostrada.** Hace falta el juego y la consola para verla. Esto es lo que se encontró en el código y lo que se hizo:

| Se revisó | Qué había en la 0.4.9 | Qué hay ahora |
|---|---|---|
| Hilos de lectura | Con la misma prioridad que el juego. Con cuatro hilos, los cuatro ocupan procesador durante toda la lectura, también mientras esperan | Tres hilos con prioridad 5, que ceden el paso al juego |
| Traducir (Bergamot) | Prioridad del juego | Prioridad 5, en su propio hilo |
| Al detener | Los modelos seguían en memoria hasta que Android los pedía | Se sueltan al minuto |
| Cambiar de lector | El anterior seguía cargado | Se suelta cuando lleva 20 s sin leer |
| Pantalla de Traductor en marcha | Se redibujaba con cada lectura, aunque no cambiara nada o estuviera tapada | Solo si hay algo nuevo y se ve |
| Servicio de captura | Se crea al abrir la app | **Igual, a propósito.** De él dependen los atajos del mando, el editor de regiones y el permiso. Sin sesión no captura, no carga modelos y no deja tareas repitiéndose: hay una prueba que lo vigila |
| Modelos al abrir | No se cargaban | Igual |
| Captura al abrir o tras detener | No había | Igual |
| Superposiciones | Ninguna sin sesión | Igual |

**Qué puede quedar fuera de nuestro alcance:** cómo reparte Android los núcleos y la memoria cuando el emulador arranca con otra app activa. No se tocan frecuencias, ventiladores ni otros procesos.

**Cómo se sabrá:** solo con los FPS que enseña el propio juego o el emulador, abriendo en los dos órdenes.

> **Corrección (0.4.11).** Aquí se decía que las imágenes por segundo de Diagnóstico servían para saberlo. No es así: cuentan las imágenes de pantalla que Android entrega a Traductor, no los FPS del juego. Que salgan iguales durante la lectura y fuera de ella no demuestra que la lectura no frene al juego. Las 37,6 y 37,6 de la prueba de la 0.4.10 solo dicen que Android siguió entregando imágenes al mismo ritmo.

No se ha puesto el aviso «Abre primero el juego»: sería reconocer que no se arregló sin haberlo comprobado.

## 2. Lector automático
- **Inglés: Rápido.** Datos tuyos en la consola: 118 ms y 352 ms de procesador por lectura, frente a 310 y 918 de Adaptativo, y 258 de 268 palabras frente a 254.
- **Una elección manual se respeta**, general o de un perfil. La app solo guarda un lector cuando alguien lo elige; el automático nunca se guardó, así que no hay confusión posible.
- **Hilos: tres para todos.** El motor tiene un solo grupo de hilos por proceso. Diagnóstico enseña cuántos hay. No garantiza un núcleo libre para el juego.
- **Japonés: sigue Adaptativo.** Rápido va igual de bien en el servidor, y es candidato para la próxima versión si tu consola lo confirma:

| Servidor, 24 textos por fila: letras bien y textos exactos | Rápido | Adaptativo (primera búsqueda) | Preciso |
|---|---|---|---|
| Hiragana | 100 % · 24 | 100 % · 24 | 100 % · 24 |
| Katakana | 100 % · 24 | 100 % · 24 | 100 % · 24 |
| Kanji | 97 % · 21 | 97 % · 21 | 97 % · 21 |
| Mezcla, normal | 98 % · 21 | 98 % · 21 | 98 % · 21 |
| Pequeña, 16 px | 98 % · 21 | 98 % · 21 | 98 % · 21 |
| Diminuta, 13 px | 98 % · 21 | 98 % · 21 | 98 % · 21 |
| Vertical, 28 px | 99 % · 22 | 99 % · 22 | 97 % · 18 |
| Vertical, 18 px | 98 % · 21 | 98 % · 21 | 98 % · 20 |
| Decorativa, 28 px | 98 % · 21 | 98 % · 21 | 99 % · 23 |
| Decorativa, 18 px | 99 % · 22 | 99 % · 23 | 98 % · 21 |
| Retro ampliada | 98 % · 21 | 98 % · 21 | 98 % · 21 |
| Retro, 16 px | 99 % · 22 | 100 % · 24 | 99 % · 23 |
| Cuadro transparente | 98 % · 21 | 96 % · 21 | 97 % · 19 |
| Sobre paisaje | 98 % · 21 | 98 % · 21 | 98 % · 20 |
| **Total** | **98,5 % · 303 de 336** | 98,6 % · 306 | 98,3 % · 297 |

Límites: son textos inventados con tres fondos por fila, la prueba del servidor es una copia del proceso de lectura y no la app, y no usa la media precisión que Rápido usa en la consola. ML Kit ya se midió en la 0.4.9 (89 % en japonés).

## 3. Leer menos
Las «lecturas sin nada nuevo» y las «sin texto» se contaban cada una por su lado y se solapaban. Ahora la segunda es siempre una parte de la primera.

Mismas escenas, 0.4.9 → 0.4.10, en la forma de captura que usa tu consola. «Trabajo» son lecturas equivalentes a una pantalla entera; «en verse», mediana / peor en milisegundos.

| Escena (simulación) | Lecturas (enteras) | Trabajo | En verse |
|---|---|---|---|
| Avisos entre golpes, 60 s | 155 (22) → 36 (16) | 31,5 → 16,3 | 1.600 / 34.850 → 700 / 35.200 |
| Hablar al pararse, 56 s | 63 (8) → 27 (7) | 13,2 → 10,1 | 1.150 / 42.450 → 1.200 / 41.550 |
| Mundo con rótulos, 90 s | 207 (25) → 36 (18) | 40,9 → 22,2 | 4.700 / 61.950 → 4.500 / 29.950 |
| Partida de cuatro minutos, 240 s | 59 (23) → 38 (19) | 16,4 → 14,2 | 900 / 1.700 → 900 / 1.250 |
| Andar despacio, 40 s | 8 (5) → 4 (4) | 3,1 → 2,2 | — |
| Avisos fundidos, 72 s | 29 (5) → 21 (7) | 4,5 → 5,3 | 700 / 1.150 → 650 / 1.550 |
| Combate, 40 s | 13 (3) → 10 (4) | 2,5 → 3,0 | 500 / 900 → 500 / 700 |
| Conversación, 25 s | 9 (2) → 8 (2) | 2,1 → 2,0 | 700 / 1.250 → 800 / 1.650 |
| Cuadro transparente, 24 s | 6 (2) → 6 (2) | 1,5 → 1,6 | 450 / 1.200 → 650 / 1.600 |
| Explorar sin texto nuevo, 60 s | 8 (8) → 9 (7) | 4,4 → 4,0 | — |
| Inventario en marcha, 30 s | 5 (3) → 4 (3) | 2,8 → 2,7 | 750 / 750 → 750 / 750 |
| Letra a letra lenta, 19 s | 31 (0) → 22 (0) | 2,8 → 1,9 | 400 / 500 → 500 / 2.500 |
| Letra a letra, con pausa, 6 s | 2 (0) → 2 (0) | 0,2 → 0,2 | 350 / 350 → 350 / 350 |
| Letra a letra, con punto, 14 s | 7 (0) → 7 (0) | 0,5 → 0,5 | 400 / 850 → 400 / 850 |
| Letra a letra, en marcha, 14 s | 15 (1) → 6 (1) | 1,9 → 1,2 | 550 / 1.250 → 550 / 650 |
| Letra a letra, sin punto, 14 s | 6 (0) → 6 (0) | 0,5 → 0,5 | 400 / 850 → 400 / 850 |
| Luz que cambia, 40 s | 10 (5) → 14 (5) | 3,0 → 3,1 | 0 / 1.100 → 0 / 1.100 |
| Opciones con tiempo, 25 s | 12 (2) → 6 (2) | 2,3 → 2,0 | 600 / 650 → 600 / 650 |
| Recoger objetos, 40 s | 22 (3) → 15 (4) | 2,8 → 3,2 | 300 / 1.200 → 300 / 1.600 |
| Subtítulos, 36 s | 16 (2) → 10 (4) | 2,2 → 3,0 | 650 / 700 → 600 / 1.100 |
| **Todas juntas** | **683 (119) → 287 (105)** | **139,1 → 99,2** | |

**Un 58 % menos de lecturas y un 29 % menos de trabajo.** Las tres primeras escenas son nuevas y se hicieron para no favorecer a nadie: golpes, avisos en sitios antes vacíos, y un mundo lleno de rótulos. En la otra forma de captura, «una aplicación»: 808 (138) → 338 (108) lecturas y 181 → 119 de trabajo.

**Textos perdidos:** ninguno de los avisos, diálogos, menús ni subtítulos. En «avisos entre golpes» dejó de traducirse «vVlI l1», un rótulo sin sentido que se puso como ruido y pasa de largo.

Lo que no mejora o empeora:
- **Las lecturas enteras solo bajan un 12 %** en total. Suben un poco en las escenas cortas (de 3 a 4, de 5 a 7).
- **El trabajo sube algo** con subtítulos (2,2 → 3,0), avisos que se funden (4,5 → 5,3), combate (2,5 → 3,0) y al recoger objetos (2,8 → 3,2).
- **Los parpadeos no bajan:** 86 → 92 en total, casi todos en las tres escenas nuevas.
- **La peor espera** sube unos 400 ms en varias escenas cortas, y hasta 2,5 s en un diálogo que se escribe muy despacio.
- Las esperas de 20 a 40 s de las tres primeras escenas son **rótulos que pasan de largo**: el tiempo cuenta desde que asoman por primera vez hasta que coinciden con una parada. Pasaba igual en la 0.4.9. Los diálogos de esas escenas, medidos aparte, salen en 750–1.250 ms, igual que antes, y los avisos entre golpes en 500–850 (antes, 450–1.650).

Cambios:
| Cambio | Cómo |
|---|---|
| Presupuesto según lo que cuesta | El descanso crece con lo que tardó la lectura y con las que no encuentran nada. Si el juego frena la lectura, se lee menos. La temperatura que da Android ya entraba en la cuenta. Un texto nuevo y quieto no espera |
| Memoria de zonas vacías | Zona por zona. Hallar texto en una no borra las demás. Se olvida si allí aparecen trazos fijos |
| Andar y pararse | Lo que se fue con la escena no se relee, y pararse no cuenta como pantalla nueva |
| Quitar una traducción | Ya no obliga a leer si la escena sigue en marcha |
| Cambio de luz | Solo se lee lo que cambió de verdad. En «una aplicación», de 13 lecturas enteras a 4 |
| Motivos | Diagnóstico separa primera pantalla, menú nuevo, cambio de escena, pérdida de referencias, repaso, empezar a moverse, pararse y parciales descartadas |

El simulador medía mal en una máquina cargada: contaba como tardanza el trabajo de los hilos de fondo. Se corrigió, y las dos versiones se midieron otra vez con él. Las escenas nuevas todavía varían un poco de una pasada a otra.

## 4. Segundas lecturas
Tu sesión tuvo 922. Ahora un renglón solo se repite si parece texto de verdad y falla en parte, y no se repite si ya se sabe el resultado.

| Servidor, con el lector real | Repeticiones | Textos exactos |
|---|---|---|
| Inglés normal, 270 renglones | 27 → 27 | 265 → 265 |
| Japonés normal, 270 | 20 → 20 | 250 → 250 |
| Inglés pequeño y con ruido, 252 | 72 → 64 | 219 → 219 (217 sin repetir) |
| Japonés pequeño y con ruido, 261 | 85 → 73 | 197 → 197 (194 sin repetir) |

- Repetir solo salva un 1 % de los renglones difíciles.
- **El objetivo del 60 % menos no está demostrado.** El ahorro grande debe venir de no repetir un renglón ya resuelto, y eso solo se ve jugando. Diagnóstico cuenta las evitadas, las que mejoraron, las iguales, las descartadas y su tiempo.

## 5. Memoria
Emulador, con los modelos reales y textos de prueba. Sin juego, sin captura y sin traducir, así que las cifras son menores que las de una partida:

| Momento | Memoria | Modelos |
|---|---|---|
| Abierto, sin cargar nada | 47 MB | ninguno |
| Leyendo con Rápido | 132 MB | Rápido |
| Tras cambiar a Adaptativo | 140 MB | solo Adaptativo |
| Tras cambiar a ML Kit | 96 MB | PaddleOCR ya suelto |
| De vuelta a Rápido | 163 MB | Rápido |
| Todo suelto, como un minuto después de detener | 82 MB | ninguno |

- Pedir que se suelte todo a media lectura no la corta: la lectura termina bien y la siguiente vuelve a cargar el lector.
- No vuelve a los 47 MB: quedan piezas de Android y de ML Kit que no se pueden descargar.
- Son cuatro cambios de lector. **Que no crezca tras muchos más no está demostrado.**
- Las últimas cuatro lecturas se hicieron en modo avión.
- Los menos de 450 MB en una partida solo se pueden ver en la consola. Diagnóstico da ya las cuatro cifras.

## 6. Traducciones quitadas
De las 324 de tu sesión no se puede saber cuántas sobraron: la 0.4.9 no lo medía. Ahora se cuentan las que vuelven iguales en menos de 3 s. En las tres escenas nuevas fueron 3 de 215.

## 7. Diálogos
En tus diagnósticos, 14 de 34 frases salían sin motivo anotado. Era un caso sin cubrir: una frase corta después de una larga se tomaba por un trozo de la anterior y esperaba hasta 2 s. Ahora se reconoce como otra frase y sale en cuanto termina o se lee dos veces igual. No enseña frases a medias. Las medianas de los diálogos simulados quedan igual (350–500 ms).

## 8. Selectores
- Un solo componente para los seis: tarjetas con 7 dp entre ellas, opción de 14–15 sp, descripción de 12–13 sp y al menos 48 dp para el dedo. «Cancelar» va junto al título para que quepan más opciones, y la barra de la lista está siempre a la vista.
- La activa lleva morado y una marca. El foco del mando es un borde blanco, distinto de la selección.
- Probados con la letra normal y la más grande de Android, y con la cruceta.
- Capturas del emulador a 1240×1080 en [`capturas/`](capturas/). Esa imagen de Android no dibuja en pantalla, así que las dibuja la propia app con el Android del emulador, a partir de sus ventanas reales. **La proporción es la de la pantalla inferior; el tamaño exacto en tu consola hay que verlo.**

## 9. Diagnóstico
Nuevo: hora en que se abrió Traductor, inicio y fin de la traducción, tiempo abierto sin traducir y procesador en ese rato, memoria antes, al detener y tras descansar, lector, motor e hilos de verdad, modelos cargados, imágenes por segundo recibidas de Android mientras se lee y mientras no, y el motivo original del final.
- Guarda las cinco últimas sesiones, solo con números, en la consola. Se copian y se borran por separado.
- No dice en qué orden se abrieron el juego y Traductor: solo conoce la hora de Traductor.

## 10. Objetivos
| Objetivo | Resultado | Estado |
|---|---|---|
| Igual rendimiento abriendo Traductor antes o después | Corregido lo que aportaba Traductor | **Sin demostrar.** Falta la consola |
| Lecturas de 84 a 40–55 por minuto | Simulación: 58 % menos. Sobre 84, serían unas 35 | Es un cálculo, no una medida |
| Enteras de 15,3 a 10 o menos | Simulación: 12 % menos | **Probablemente no se cumple** si la consola repite esa proporción |
| OCR del 22 % al 12–18 % | Simulación: 29 % menos trabajo. Sobre 22, un 16 % | Es un cálculo |
| Procesador del 74 % al 50–60 % | **Sin dato** | Falta la consola |
| Traducciones tardías a menos de 30 por minuto | **Sin dato** | Falta la consola |
| Primera traducción: mediana < 500 ms y p95 < 1.500 | Escenas cortas: 300–750 ms | Falta la consola |
| 60 % menos segundas lecturas | Ver el apartado 4 | **Sin demostrar** |
| Menos de 450 MB al traducir | Ver el apartado 5 | Falta la consola |

## 11. Batería de pruebas
| Situación | Dónde |
|---|---|
| Abrir sin traducir, en reposo, empezar y detener 20 veces | Prueba automática (`RestTest`) |
| Cambiar de lector, soltar mientras se lee, soltar todo | Emulador con los modelos reales (`ModelMemoryTest`) y prueba automática (`ModelsTest`) |
| Explorar, andar y parar, combate, recoger objetos, avisos donde no había nada, diálogos solos, partida de 4 minutos, inventario | Simulación |
| Inglés, japonés, letra diminuta, retro | Servidor, con los modelos reales |
| Menús con dos tamaños de letra y con mando | Prueba automática, y emulador con la letra normal |
| Cambiar de motor de traducción en marcha | **Solo por código.** No se probó con una sesión en marcha |
| Modo avión, sesión larga de verdad, FPS, temperatura | **Pendiente en la consola** |

- **Automáticas:** 1.610 pruebas, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la anterior y conservó ajustes, glosario y modelos. Lectura con Rápido, Adaptativo y ML Kit, cambio de lector, soltar los modelos y lectura en modo avión. Selectores abiertos y recorridos con la cruceta. **Sin juego, sin captura y sin traducción en pantalla.**
- **AYN Thor:** ninguna.

## 12. Límites
- La simulación da el texto por bien leído: mide cuándo y cuánto se lee, no el acierto.
- Un cambio de texto muy leve justo durante un cambio de luz puede esperar al repaso.
- Nada nuevo usa Internet. Sin modelos, permisos ni dependencias nuevos. Firma, identificador, traspaso y secretos: sin cambios.
- Para Repisa: [`DESACOPLE.md`](DESACOPLE.md). No se ha empezado nada.

## 13. Entrega
[Pre-release v0.4.10](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.10), `Traductor-0.4.10-arm64.apk`, 70.111.021 bytes, SHA-256 `86b73952b50a8669d5b4ad87d049aee8ac25cfe088c200693ccdd64d34fc5058`, confirmación `738fbaf`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52827290092).
Firma permanente y traspaso comprobados después de descargarlo. 20.536 bytes más que la 0.4.9. Mismos permisos.
