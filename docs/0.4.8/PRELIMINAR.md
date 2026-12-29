**Versión de prueba.** Todavía no se ha probado en la AYN Thor. Se instala encima de la versión anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.8-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**Menos trabajo para la consola**
- PaddleOCR Adaptativo, el nuevo lector automático en inglés y japonés, busca el texto a menor tamaño y solo repasa con detalle las zonas de letra diminuta. Si habías elegido un lector, se respeta.
- Si cambia solo una parte de la pantalla, se lee solo esa parte en más casos que antes.
- Un renglón que sale cortado se completa leyendo ese renglón, no la pantalla entera.
- Con una pantalla quieta ya no hay lecturas de repaso.

**Menús rápidos**
- Al bajar deprisa por una lista se espera a que te detengas, con un máximo de 1,5 s.
- Si la pantalla cambia mientras se busca el texto, esa lectura se abandona antes de reconocerlo.

**Calor**
- Si Android avisa de que la consola está caliente, se espacian las lecturas de escenas que no paran. Con calor grave se pasa al ritmo de ahorro. El ritmo vuelve poco a poco, no de golpe.

**Nombres de objetos**
- Los posesivos ingleses se traducen bien: «Reaper's Scythe» es «Guadaña de la Parca», y «Hunter's Bow», «Arco del cazador».
- Más vocabulario general de videojuegos. Tu glosario sigue mandando y ahora se prepara una sola vez.

**Avisos y diagnóstico**
- Si la captura se cierra desde Android, el aviso ya no parece un error.
- Diagnóstico conserva el primer motivo de parada y enseña el tiempo acumulado, el uso de procesador, las lecturas enteras y sus motivos, y el trabajo evitado.
- «Comparar motores» prueba también con tres hilos.

## Problemas conocidos
- No se sabe cuánto bajan la temperatura y la batería: hay que medirlo en la consola.
- El lector Adaptativo lee un poco peor la letra diminuta, de unos 11 a 14 píxeles. Si notas que falta texto, elige PaddleOCR (Preciso).
- Cambiar de menú entero cada medio segundo o más sigue leyendo cada menú.
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- «Kurken» sigue abierto: hace falta una captura comparativa.

## Estado de las pruebas
- **Automáticas:** 1.552, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la 0.4.7 y conservó idénticos los ajustes y los archivos de modelos. Con el lector Adaptativo real completó una lectura, no la repitió con la pantalla quieta y se detuvo sin dejar captura. El cierre de la captura y los diálogos no se probaron ahí. **Sin juego ni traducción en pantalla**, y sus tiempos no valen: el procesador es simulado.
- **AYN Thor:** pendiente. Guía: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.8/PRUEBAS_AYN_THOR.md).
- [Informe técnico y comparación con la 0.4.7](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.8/INFORME_TECNICO.md).
