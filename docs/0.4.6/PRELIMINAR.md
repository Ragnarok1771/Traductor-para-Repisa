**Versión de prueba.** Todavía no se ha probado en la AYN Thor. Se instala encima de la versión anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.6-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**Una sola traducción por menú**
- La traducción espera a que el menú termine de entrar y sale una vez, en su sitio. Ya no hay una espera fija tras cada botón.
- Si pasas varios menús deprisa, solo se traduce el último.
- Un menú que acabas de ver vuelve casi al momento.
- Un diálogo que se escribe mientras pulsas botones ya no se queda sin traducir.

**Barras de botones**
- Cada acción se traduce junto a su botón, sin taparlo. En inglés y japonés.
- Si no cabe, se deja el original y la traducción sale en la pantalla inferior.

**Vocabulario de juegos**
- Objetos compuestos bien ordenados: «Bastón hecho a mano», «Hacha de hierro», «Caña de pescar».
- Palabras de varios sentidos, según lo que haya en pantalla. Tus correcciones mandan siempre.

**Consumo y tamaño**
- El APK ocupa unos 17 MB menos, con los mismos motores.
- Si Android avisa de calor excesivo, Traductor trabaja más despacio hasta que se enfríe la consola.

## Problemas conocidos
- No se sabe cuánto cambian la temperatura, la batería ni los FPS. La guía trae una tabla para medirlo.
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- Pulsando botones sin parar se lee más que en la 0.4.5.
- Compartiendo una sola aplicación, un diálogo que se escribe letra a letra puede tardar algo más que en la 0.4.5.
- «Kurken» / «sudores» sigue abierto: hace falta una captura comparativa.
- La causa del cierre del editor de regiones en la 0.4.4 no está demostrada.

## Estado de las pruebas
- **Automáticas:** 1.507, 0 fallos, 1 omitida.
- **Pantallas inventadas:** 41 de 41 sin fallos contados.
- **Emulador:** se actualizó sobre la 0.4.5 conservando los ajustes y abrió sin cierres; PaddleOCR leyó bien una frase japonesa inclinada con el OpenCV reducido. Sin juego ni traducción en marcha.
- **AYN Thor:** pendiente. Guía: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.6/PRUEBAS_AYN_THOR.md).
- [Informe técnico y comparación con la 0.4.5](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.6/INFORME_TECNICO.md).
