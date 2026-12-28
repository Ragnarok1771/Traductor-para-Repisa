**Versión de prueba.** Todavía no se ha probado en la AYN Thor. Se instala encima de la versión anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.7-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**Más rápido y sin esperas largas**
- Si tenías una pausa heredada, como 9 segundos, vuelve al valor recomendado con un aviso. Puedes recuperarla.
- Los cambios de pantalla se notan sin tocar ningún botón.
- Solo se lee la parte de la pantalla que cambió. Un menú ya visto no se lee otra vez.
- Si ajustas la pausa a mano, el perfil pasa a «Personalizado» y se puede restaurar.

**Sin traducciones flotando**
- Cada traducción se comprueba según el contraste de su texto y se quita si el texto ya no está.
- Si no se puede comprobar, no se queda más de unos 3 segundos.

**Mejores nombres de objetos**
- Vocabulario general de videojuegos en inglés y japonés, mucho más amplio. Tus correcciones mandan siempre.
- Una palabra suelta leída por error en un icono, como «nosotros», ya no se traduce.

**Memoria entre sesiones**
- Las traducciones ya hechas se recuerdan al volver a abrir. Solo textos, solo en la consola. Se ven, se vacían y se desactivan en Rendimiento.

**Estabilidad**
- La app ya no se cierra si Android desconecta el servicio de accesibilidad mientras se hace una captura.

**Para medir**
- Diagnóstico explica mucho más: duración, capturas, lecturas parciales, motores usados y motivos.
- «Comparar motores» prueba Preciso, Rápido y un nuevo Adaptativo, con cuatro y dos hilos.
- «Con fotos sueltas» (experimental): otra forma de mirar la pantalla, para averiguar de dónde viene el calor.

## Problemas conocidos
- No se sabe cuánto cambian la temperatura, la batería ni los FPS.
- Un menú nuevo entero tarda lo mismo que antes: hay que leerlo entero.
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- El lector Adaptativo puede saltarse algún texto diminuto aislado. No viene elegido.
- «Kurken» sigue abierto: hace falta una captura comparativa.

## Estado de las pruebas
- **Automáticas:** 1.538, 0 fallos, 1 omitida.
- **Pantallas inventadas:** 41 de 41 sin fallos contados.
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la 0.4.6 con una pausa de 9 s puesta a propósito: conservó ajustes, color, glosario y los 15 archivos de modelos, corrigió la pausa y avisó. Se inició y detuvo varias veces seguidas sin dejar captura ni notificación. Sin conexión y con fotos sueltas, el lector Adaptativo terminó una lectura completa. Ahí apareció un cierre, ya corregido; con el arreglo no se repitió. **Sin juego ni traducción sobre la pantalla**, y los tiempos no valen: el procesador es simulado.
- **AYN Thor:** pendiente. Guía: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.7/PRUEBAS_AYN_THOR.md).
- [Informe técnico y comparación con la 0.4.6](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.7/INFORME_TECNICO.md).
