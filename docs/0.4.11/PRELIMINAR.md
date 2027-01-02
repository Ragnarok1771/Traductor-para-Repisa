**Versión de prueba, candidata a definitiva.** Todavía no se ha probado en la AYN Thor. Se instala encima de la anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.11-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**Traducciones más estables**
- Los nombres pequeños sobre un paisaje en movimiento pierden menos veces su traducción.
- Recoger dos objetos iguales, volver a un menú o repetir un diálogo ya no hace que las siguientes se retiren con retraso.
- Una traducción que no se puede comprobar se retira en 12 segundos como mucho. Antes podían ser 96.

**Vocabulario**
- «Dash» ya no sale como «Sal», sino «Correr». Unas 80 etiquetas corrientes más de movimiento, acciones, mando, cámara e inventario.

**Diagnóstico**
- Cada sesión se guarda por separado, también al pausar o cambiar de idioma, y aunque empieces otra enseguida.
- Las imágenes por segundo dicen ya lo que son: las que Android entrega a Traductor, no los FPS del juego.
- Distingue las traducciones quitadas de más de las que se fueron y volvieron.

**Seguridad y limpieza**
- Descargar ML Kit sin red avisa enseguida. Antes se quedaba esperando y bloqueaba las demás descargas.
- Traductor ya no puede usar conexiones sin cifrar.
- En Android 10 y 11, pulsar un botón podía cerrar la app. A la AYN Thor no le afecta.

No hay motores, permisos ni ajustes nuevos.

## Problemas conocidos
- No está confirmado que abrir Traductor antes que el juego rinda igual.
- La velocidad es la de la 0.4.10 en las escenas simuladas.
- Los rótulos pegados al mundo suelen salir al pararse, y alguno que pasa rápido puede no salir.
- Un texto que nunca deja de moverse, como unos créditos, no se traduce sobre el juego.
- Un diálogo que se escribe muy despacio puede tardar hasta 2,5 segundos en salir entero.
- «Kurken» sigue abierto.

## Estado de las pruebas
- **Automáticas:** 1.611 pruebas, 0 fallos, 1 omitida.
- **Emulador:** actualización sobre la 0.4.10, seis sesiones seguidas con Bergamot en dos idiomas y cambio de lector. Sin juego.
- **AYN Thor:** pendiente. Guía de 5 a 10 minutos: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.11/PRUEBAS_AYN_THOR.md).
- [Informe técnico y comparación con la 0.4.10](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.11/INFORME_TECNICO.md) · [Auditoría](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.11/AUDITORIA.md) · [Preparar Repisa](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.11/DESACOPLE.md)
