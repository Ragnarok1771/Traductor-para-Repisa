**Versión de prueba.** Todavía no se ha probado en la AYN Thor. Se instala encima de la versión anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.10-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**El juego, primero**
- Leer y traducir ceden el paso al juego cuando los dos quieren el procesador.
- Traductor abierto sin traducir no captura, no lee y no carga modelos.
- Al detener, los modelos se sueltan de la memoria al minuto. Al cambiar de lector, el anterior se suelta.

**Lectura**
- PaddleOCR (Rápido) pasa a ser el automático en inglés. Si habías elegido otro, se respeta.
- Pararse y seguir andando ya no obliga a leer toda la pantalla cada vez, y donde no hay texto se insiste menos.
- Un cambio de luz o quitar una traducción ya no obligan a leerlo todo.
- Los renglones dudosos solo se leen dos veces si parecen texto.

**Diálogos**
- Una frase corta después de una larga ya no espera hasta dos segundos.

**Menús de Traductor**
- Opciones en tarjetas separadas, letra más pequeña, descripción y opción activa marcada.

**Diagnóstico**
- Imágenes por segundo recibidas de Android mientras Traductor lee y mientras no lee. No son los FPS del juego.
- Horas, memoria, lector e hilos usados de verdad, y por qué se hizo cada lectura.
- Guarda las cinco últimas sesiones, solo con números. Se copian y se borran por separado.

## Problemas conocidos
- No está demostrado que abrir Traductor antes del juego ya rinda igual: se corrigió lo que aportaba Traductor y falta medirlo en la consola.
- Los rótulos pegados al mundo, como el nombre de un personaje mientras andas, suelen salir al pararse, y alguno que pasa rápido puede no salir.
- En la simulación, las lecturas de pantalla entera bajan solo un 12 %.
- Un diálogo que se escribe muy despacio puede tardar hasta 2,5 segundos en salir entero.
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- «Kurken» sigue abierto.

## Estado de las pruebas
- **Automáticas:** 1.610 pruebas, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la anterior y conservó ajustes, glosario y modelos. Lectura con Rápido, Adaptativo y ML Kit, cambio de lector, soltar los modelos y lectura en modo avión. Selectores abiertos y recorridos con la cruceta. **Sin juego, sin captura y sin traducción en pantalla.**
- **AYN Thor:** pendiente. Guía: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.10/PRUEBAS_AYN_THOR.md).
- [Informe técnico y comparación con la 0.4.9](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.10/INFORME_TECNICO.md).
