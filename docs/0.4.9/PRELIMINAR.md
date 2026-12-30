**Versión de prueba.** Todavía no se ha probado en la AYN Thor. Se instala encima de la versión anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.9-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**Jugar, no solo mirar menús**
- Con la cámara o el personaje en movimiento solo se lee lo que el juego escribe encima, no el paisaje.
- Los avisos cortos, los subtítulos, las opciones con tiempo limitado y los avisos que aparecen poco a poco salen antes.
- Un cambio de luz ya no obliga a leer toda la pantalla otra vez.
- Si una lectura no encuentra nada nuevo, la siguiente espera más. Un texto nuevo no espera.

**Diálogos**
- Una frase que termina de escribirse se lee sin esperar al siguiente repaso.
- El nombre de quien habla ya no parpadea en cada frase.

**Menús**
- Mover la selección no junta dos opciones, no borra las vecinas y, si solo cambia el color, no vuelve a leer nada.

**Mejor lectura y vocabulario**
- Las primeras y últimas letras de cada renglón se leen mejor, y las letras dudosas se leen dos veces.
- Si se pierde una sola letra de un nombre conocido y no hay duda, se corrige.
- Vocabulario nuevo: «Arena cenicienta», «Muda de serpiente», «Trigo de Wasser» y otros.

**Diagnóstico y comparación**
- Diagnóstico conserva con qué se capturó y dice cuánto se leyó con la escena en marcha, cuánto se evitó y qué lecturas no sirvieron.
- «Comparar motores» usa más imágenes, hace dos vueltas y separa letras, palabras, signos, cifras y nombres.
- Nuevo lector «PaddleOCR (Híbrido, en pruebas)». No es el automático.

## Problemas conocidos
- No se sabe cuánto bajan la temperatura y la batería: hay que medirlo en la consola.
- Un aviso que sale justo al echar a andar puede tardar cerca de 2 segundos.
- El nombre de quien habla puede parpadear una vez, la primera.
- Un diálogo que se escribe muy despacio se lee más veces que antes, siempre en una zona pequeña.
- Si se pierden varias letras de un nombre, como «Aite Ore», no se adivina: depende de que la lectura mejorada lo vea bien.
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- «Kurken» sigue abierto.

## Estado de las pruebas
- **Automáticas:** 1.595, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló y «Comparar motores» terminó las dos vueltas con ML Kit en inglés y japonés. Con PaddleOCR no llegó a terminar: el procesador simulado es demasiado lento. **Sin juego ni traducción en pantalla**, y la actualización sobre la 0.4.8 no se ensayó ahí.
- **AYN Thor:** pendiente. Guía: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.9/PRUEBAS_AYN_THOR.md).
- [Informe técnico y comparación con la 0.4.8](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.9/INFORME_TECNICO.md).
