# Pruebas en la AYN Thor — Traductor 0.4.5

Nada de esta versión se ha probado en tu consola. Hazlas en orden. Si falla una del bloque A, para ahí.

**Si algo falla, anota:** número de prueba, juego, hora y qué viste. Después, sin tocar nada más:
*Ajustes → Rendimiento → Diagnóstico → Copiar las medidas*. Si la app se cerró:
*Ajustes → Acerca de → Último error → Compartir*.

**Antes de actualizar, si puedes:** en la 0.4.4, comparte ese *Último error*. Es lo único que
puede decir por qué se cerró el editor.

## A. Que no se pierda la traducción

1. **Actualizar encima**, sin desinstalar. Debe conservar idiomas, modelos, ajustes y regiones.
   Traduce antes unas frases en la 0.4.4: el historial también debe seguir ahí.
2. **Abrir el editor con la traducción en marcha.** Panel → **Regiones** → *Añadir una región*.
   Debe aparecer un recuadro blanco sobre el juego y ocultarse las traducciones. La app no se cierra.
3. **Mover y ajustar.** Arrastra desde dentro, desde un lado y desde una esquina.
   Debe seguir al dedo sin salirse de la pantalla y sin que el juego reciba el toque.
4. **Confirmar con ✓.** Debe desaparecer el recuadro y traducirse solo esa zona, sin tocar Iniciar.
5. **Editar y cancelar con ✕.** Debe quedar todo como estaba.
6. **Segunda región.** Deben traducirse las dos.
7. **Región excluida** dentro de una de ellas: recuadro rojo con rayas. Lo de dentro no se traduce.
8. **Eliminar una por una** con el botón *Eliminar* de cada una. Al quitar la última de traducción,
   debe volver sola a traducir toda la pantalla. **Es la prueba más importante.**
9. **Volver a pantalla completa.** Las regiones quedan apagadas en la lista, sin borrarse. Enciende una.
10. **Eliminar todas.** Debe pedir confirmación y no tocar la otra lista.
11. **Excluir toda la pantalla.** El panel debe decir que no queda nada que leer. Bórrala: vuelve a traducir.
12. **Editar en mitad de un diálogo** que se está traduciendo, y con el juego en movimiento.
13. **Detener con el editor abierto.** Debe cerrarse todo. Inicia otra vez.
14. **Cerrar la app y volver**, y **dos perfiles de juego** con regiones distintas.

## B. Lo que se ve

15. **Un diálogo nuevo.** Debe aparecer una vez, ya en su sitio. Mientras traduce se ve el original.
16. **Lo que ya estaba** no se mueve ni cambia de letra al llegar otro texto.
17. **El menú de Ajustes que viste mal.** Haz una **Captura comparativa** y dime qué sigue mal.
18. **Otros menús:** dos columnas, deslizadores, interruptores y la opción resaltada.

## C. Rapidez y calor

19. **Cinco minutos en Equilibrado**, mismo juego y sitio que la otra vez. Anota PWR, temperatura y
    FPS, y copia las medidas. Repite con Traductor detenido.
20. **Pantalla quieta un minuto.** En Diagnóstico, «Lecturas con OCR» no debe subir.
21. **Diálogos rápidos**, dos minutos de conversación. Copia las medidas: ahí salen mediana y p95.
22. **Andar un rato sin texto** y que salte un diálogo solo. En Equilibrado puede tardar hasta 3 s.

## D. Pendiente de otras veces
Descarga de un idioma nuevo, preparar sin conexión, motores avanzados, idioma automático y otros
juegos: pruebas 13 a 16, 21, 24 y 26 de `docs/0.4.4/PRUEBAS_AYN_THOR.md`.

## No disponible todavía
- Integración con Repisa.
- Mover el recuadro con la cruceta sobre el juego: con el mando se ajusta con los deslizadores de la pantalla inferior.
- Medir la temperatura o la batería desde la app.
