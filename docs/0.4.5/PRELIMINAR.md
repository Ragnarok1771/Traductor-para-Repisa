**Versión de prueba.** Todavía no se ha probado en la AYN Thor. Se instala encima de la versión anterior, sin desinstalar.

Para descargarla, toca `Traductor-0.4.5-arm64.apk` en «Assets». Los archivos «Source code» no hacen falta.

## Notas del parche

**La traducción no se queda muerta**
- Si una lectura falla o se interrumpe, la siguiente se programa siempre.
- El panel y Diagnóstico dicen el estado real de la sesión.
- Al borrar la última región se vuelve a traducir toda la pantalla.
- Si las zonas excluidas lo tapan todo, se avisa.
- Una región dañada se repara o se descarta sin afectar a las demás.

**Editor de regiones nuevo**
- El recuadro se dibuja sobre el juego: blanco traduce, rojo con rayas excluye.
- Dos listas con Editar, Renombrar y Eliminar a la vista.
- «Volver a pantalla completa» apaga las regiones sin borrarlas.
- La sesión sigue abierta mientras se edita; cancelar deja todo como estaba.

**Presentación en un solo paso**
- Cada texto aparece una vez, ya traducido y en su sitio.
- Lo que ya se ve no se mueve ni cambia de letra.

**Menús secundarios**
- Columnas rectas, letra pareja entre filas y contorno correcto en el texto gris.

**Consumo**
- Una lectura por cambio en lugar de dos.
- Equilibrado descansa más si la escena se mueve sin traer texto.

## Problemas conocidos
- La causa del cierre del editor en la 0.4.4 no está demostrada. El editor se ha reemplazado, pero podría repetirse.
- La espera de un diálogo nuevo no baja en la simulación. Falta medir en la consola.
- No se sabe cuánto mejoran la temperatura y la batería.
- En Equilibrado, un diálogo que salte tras un rato largo de movimiento puede tardar hasta 3 s en leerse.
- El recuadro no se mueve con la cruceta: con el mando se ajusta con los deslizadores de la pantalla inferior.

## Estado de las pruebas
- **Automáticas:** 1.485, 0 fallos, 1 omitida.
- **Pantallas inventadas:** 38 de 38 sin fallos contados.
- **Emulador, con una compilación de prueba:** instalación sobre la anterior y editor de regiones, sin traducción en marcha.
- **AYN Thor:** pendiente. Guía: [`PRUEBAS_AYN_THOR.md`](https://github.com/Ragnarok1771/Traductor-para-Repisa/blob/claude/gifted-bardeen-hcnz8w/docs/0.4.5/PRUEBAS_AYN_THOR.md).
