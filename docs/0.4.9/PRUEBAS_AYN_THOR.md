# Pruebas de la 0.4.9 en la AYN Thor

Unos 25 minutos. Instala encima de la 0.4.8, sin desinstalar. Usa **Equilibrado**, **PaddleOCR (Adaptativo)** y el mismo juego, zona, brillo y ventilador en todas las pruebas de calor.

1. **Solo el juego (5 min).** Traductor detenido. Anota temperatura al empezar y al terminar, y FPS. Sin esto no se puede saber cuánto calor añade Traductor.
2. **Explorar con Traductor (5 min).** En el mismo sitio: camina, gira la cámara, pelea y recoge objetos. Anota temperatura, FPS y si los objetos recogidos salen traducidos. Pulsa **Detener** y copia **Diagnóstico**.
3. **Parpadeo.** Recoge diez objetos seguidos. Cada nombre debe salir una vez y no parpadear.
4. **Conversación con la cámara en movimiento.** Cinco frases. El nombre de quien habla puede parpadear la primera vez, no en cada frase.
5. **Diálogo letra a letra.** Debe salir entero, poco después de terminar de escribirse.
6. **Menú.** Mueve la selección arriba y abajo por toda la lista. Las opciones no se juntan y ninguna desaparece.
7. **Nombres.** Busca Ashen Sand, Snake Slough, Wasser Wheat, Amatite Ore y Pretty Shell. Anota lo que sale mal, letra por letra.
8. **Comparar motores.** Con la consola fría: Ajustes → Diagnóstico → Comparar motores, en inglés y, si puedes, en japonés. Tarda más que antes: cada motor lee dos veces. Copia el resultado entero.

**Si algo falla:** anota el juego, la hora y qué hacías, y copia Diagnóstico antes de volver a iniciar.

**Todavía no disponible:** traducir texto que no deja de moverse, elegir lector solo según la pantalla, y la integración con Repisa.
