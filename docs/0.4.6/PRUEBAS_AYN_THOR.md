# Pruebas en la AYN Thor — Traductor 0.4.6

Nada de esta versión se ha probado en tu consola. Hazlas en orden. Si falla la 1 o la 2, para ahí.

**Si algo falla, anota:** número de prueba, juego, modo de rendimiento, qué hiciste y qué viste. Después, sin tocar
nada más: *Ajustes → Rendimiento → Diagnóstico → Copiar las medidas*. Si la app se cerró: *Ajustes → Acerca de →
Último error → Compartir*.

## A. Lo de siempre sigue bien
1. **Actualizar encima**, sin desinstalar. Deben seguir idiomas, modelos, glosarios, perfiles y regiones.
2. **Iniciar y detener.** Al detener desaparecen el indicador de captura y la notificación.
3. **Regiones:** crear una, moverla, confirmar, y eliminarla. Debe volver sola a traducir toda la pantalla. Repítelo
   mientras el menú del juego se está abriendo.

## B. Cambios de menú (lo principal de esta versión)
4. **Abrir un menú que entra con animación.** La traducción debe salir **una sola vez**, ya en su sitio. Nada debe
   aparecer torcido y luego corregirse.
5. **Pasar cuatro o cinco menús seguidos sin esperar.** Al parar, solo debe verse la traducción del último.
6. **Volver a un menú que acabas de ver.** Debe salir casi al momento.
7. **Bajar por una lista larga.** Mientras se mueve no debe haber traducciones flotando; al parar, salen.
8. **Mover la selección en Ajustes** sin cambiar de página. Las demás filas no deben parpadear.
9. **Un menú con un personaje o un fondo animado detrás.** Debe traducirse igual, sin esperar a que se quede quieto.
10. **Un diálogo que se escribe letra a letra**, y **subtítulos que cambian solos** (modo Diálogos rápidos).

## C. Barras de botones
11. **La barra de Atelier Ryza que viste mal.** Cada acción debe ir junto a su botón y los botones deben quedar a la
    vista. Si una traducción no cabe, se deja el original en el juego y la traducción sale en la pantalla inferior.
    Haz una **Captura comparativa**.
12. **Otra barra**, si puedes en un juego en japonés o con botones de Xbox o PlayStation.

## D. Traducciones
13. **Inventario con objetos:** «Iron Axe», «Fishing Rod», «Healing Potion», «Staff» y parecidos.
14. **«Kurken» / «sudores»:** haz una **Captura comparativa** en ese punto. Sin ella no puedo saber de dónde sale.

## E. Rapidez
15. Juega unos minutos normal y copia las medidas. Interesan *Botón o toque → primer texto*, *Cambio detectado →
    traducción completa*, *Traducciones no enseñadas* y *Líneas que no se volvieron a reconocer*.

## F. Calor y consumo: comparación
Mismo juego, misma escena, mismo brillo, mismo perfil de la consola y del emulador. Deja que se enfríe entre medidas
hasta la misma temperatura de partida. Cinco minutos cada una, y anota al final:

| Medida | FPS | Temperatura inicio / final | PWR (W) | Lecturas con OCR | Temperatura según Android |
|---|---|---|---|---|---|
| Traductor detenido | | | | — | — |
| Ahorro de batería | | | | | |
| Equilibrado | | | | | |
| Diálogos rápidos | | | | | |
| Equilibrado, con una región pequeña | | | | | |

Haz una con la escena quieta y otra andando, si tienes tiempo. Con una sola pasada no se distinguen diferencias
pequeñas: repite la que te sorprenda.

## No disponible todavía
- Integración con Repisa.
- Traducir sobre el juego un texto que nunca deja de moverse, como unos créditos que suben.
- Mover el recuadro de una región con la cruceta: con el mando se ajusta con los deslizadores de la pantalla inferior.
