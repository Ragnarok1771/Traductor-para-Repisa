# Pruebas en la AYN Thor — Traductor 0.4.7

Nada de esta versión se ha probado en tu consola. Hazlas en orden. Si falla la 1 o la 2, para ahí.

**Si algo falla, anota:** número de prueba, juego, perfil, qué hiciste y qué viste. Después, sin tocar nada más:
*Ajustes → Rendimiento → Diagnóstico → Copiar las medidas*. Si la app se cerró: *Ajustes → Acerca de → Último error → Compartir*.

## A. Lo de siempre sigue bien
1. **Actualizar encima**, sin desinstalar. Deben seguir idiomas, modelos, glosarios, perfiles, historial y regiones.
2. **Abrir Rendimiento.** Tenías 9.000 ms: debe avisar de que volvió al recomendado. Deja **Equilibrado** (1.000 ms).
3. **Iniciar y detener** cinco veces. Al detener desaparecen el indicador de captura y la notificación.
4. **Regiones:** crear una y una excluida, y eliminarlas. Debe volver sola a toda la pantalla.

## B. Textos flotantes (lo principal)
5. **Atelier Ryza, los mismos menús de la otra vez.** Entra y sale de varios seguidos. No debe quedar ninguna traducción donde ya no está su texto.
6. **Cambia de pantalla y no toques nada.** Lo viejo debe irse solo.
7. **Un texto claro sobre fondo claro** (o apagado) que desaparece: su traducción debe irse, como mucho en unos 3 s.
8. **El icono donde salía «nosotros».** Ya no debe salir nada. Si sale otra palabra suelta, haz una **Captura comparativa**.

## C. Rapidez
9. **Volver a un menú que acabas de ver:** casi al momento.
10. **Mover el cursor por una lista con descripción al lado:** solo debe cambiar la descripción, sin parpadeo del resto.
11. **Inventario largo, bajando rápido:** al parar salen las del final, sin restos.
12. **Diálogos automáticos** con *Diálogos rápidos*.
13. Copia las medidas. Interesan *Cambio → primer texto*, *Superficie leída* y *una captura cada … ms*.

## D. Traducciones
14. **Repite la lista de objetos raros de tu nota de voz.** Anota los que sigan mal, con el original en inglés.
15. **Kurken Sweets / Sweats:** haz una **Captura comparativa**. Dirá si se leyó mal o se tradujo mal.
16. **Cierra la app, ábrela y vuelve al mismo menú.** Debe salir más rápido. En *Rendimiento → Memoria* se ve lo que ocupa y se puede vaciar.
17. **Corrige una palabra en el glosario** y vuelve al menú: debe verse tu corrección.
18. **Modo avión:** todo lo anterior sigue igual.

## E. Calor: qué lo produce
Mismo juego, misma escena, mismo brillo. Deja enfriar hasta la misma temperatura. Cinco minutos por fila.

| Medida | FPS | Temperatura inicio / final | PWR (W) | Medidas copiadas |
|---|---|---|---|---|
| 1. Traductor detenido | | | | — |
| 2. Equilibrado, pantalla quieta | | | | |
| 3. Igual que la 2, con *Rendimiento → Con fotos sueltas* | | | | |
| 4. Equilibrado, jugando | | | | |
| 5. Igual que la 4, con fotos sueltas | | | | |

- **Si la 3 calienta bastante menos que la 2**, el gasto está en la captura continua. **Si calientan igual**, está en otra parte.
- *Con fotos sueltas* solo aparece si el servicio de accesibilidad está activado. Al cambiarlo se detiene la traducción: vuelve a iniciar.

## F. Motores de lectura
19. *Diagnóstico → Comparar motores*, con la traducción detenida y la consola fría. Tarda unos minutos. Copia el resultado:
    compara Preciso, Rápido y **Adaptativo (en prueba)** con cuatro y con dos hilos, en inglés o japonés según tu idioma de origen.
20. Si el Adaptativo sale con el mismo acierto y menos tiempo, elígelo en el motor de lectura y juega un rato. **Fíjate en si deja sin traducir algún texto muy pequeño.**

## No disponible todavía
- Integración con Repisa.
- Traducir sobre el juego un texto que nunca deja de moverse, como unos créditos que suben.
