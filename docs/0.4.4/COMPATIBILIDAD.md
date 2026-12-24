# Compatibilidad general — 0.4.4

## Qué mide y qué no

32 pantallas **inventadas**, dibujadas por ordenador y leídas con el mismo PaddleOCR de la app.
Pasan por el agrupado, el filtro y el dibujo reales de Traductor en pruebas unitarias. Las
traducciones son fijas: aquí se mide la presentación, no la calidad del motor.

**No es una prueba con juegos reales ni en la AYN Thor.** Un juego de verdad tiene fondos,
letras y animaciones que un dibujo no imita. Las dos fotos privadas del propietario sirvieron
para ver los problemas; no están en el repositorio ni se usan en las pruebas.

Se cuenta como fallo: texto sin traducir o mal unido, nombre, cifra o botón tapado, icono
tapado, marco tapado y lectura falsa.

## Pantallas que el código no conocía

- **21 a 26:** dibujadas antes de cambiar nada, para no ajustarse a ellas. La 24 acabó
  sirviendo para ajustar el crecimiento sobre un escenario.
- **27 a 32:** dibujadas con el código ya terminado y pasadas **una vez** sin tocar nada.
  Resultado de esa pasada: 5 de 6 sin fallos contados. La 30 tapaba en parte los iconos del mapa.
  Al mirar las imágenes se vieron además tres defectos que la prueba no contaba: valores sin
  alinear a la derecha (28), una sangría perdida (31) y un cambio de tamaño entre lecturas (27).
- Los cuatro se corrigieron con reglas generales. Por eso 27, 28, 30 y 31 ya no cuentan como
  pantallas desconocidas; 29 y 32 salieron bien a la primera.

Lectura honrada: ante una pantalla nueva todavía hay que esperar algún defecto de presentación.

## Ahora: 32 de 32 sin fallos contados

| N.º | Escenario | Traducido bien | Conservado | Tamaño frente al original | Fallos |
|---|---|---|---|---|---|
| 1 | Menú de RPG con fichas de personajes | 7/7 | 14/14 | 79–118 % | ninguno |
| 2 | Menú retro con letra pixelada | 6/6 | 1/1 | 85–90 % | ninguno |
| 3 | Conversación japonesa horizontal | 1/1 | 1/1 | 100–100 % | ninguno |
| 4 | Conversación japonesa vertical | 1/1 | 0/0 | — | ninguno |
| 5 | Novela visual con retrato y nombre | 1/1 | 1/1 | 100–100 % | ninguno |
| 6 | Subtítulos sobre fondo con dibujo | 2/2 | 0/0 | 100–121 % | ninguno |
| 7 | Inventario con varias columnas | 14/14 | 14/14 | 97–100 % | ninguno |
| 8 | Tabla de estadísticas | 6/6 | 15/15 | 95–100 % | ninguno |
| 9 | Menú ornamental | 5/5 | 0/0 | 94–133 % | ninguno |
| 10 | Letra estilizada | 5/5 | 0/0 | 95–98 % | ninguno |
| 11 | Indicadores circulares de nivel | 0/0 | 16/16 | — | ninguno |
| 12 | Iconos junto a palabras | 6/6 | 0/0 | 97–100 % | ninguno |
| 13 | Pantalla con idiomas mezclados | 5/5 | 0/0 | 91–98 % | ninguno |
| 14 | Texto progresivo a medio escribir | 1/1 | 0/0 | 103–103 % | ninguno |
| 15 | Opciones de diálogo | 3/3 | 0/0 | 103–104 % | ninguno |
| 16 | Interfaz con textos pequeños | 6/6 | 6/6 | 89–94 % | ninguno |
| 17 | Elementos inclinados | 2/2 | 0/0 | — | ninguno |
| 18 | Carteles del escenario | 2/2 | 0/0 | 62–79 % | ninguno |
| 19 | Pantalla con zonas excluidas | 1/1 | 2/2 | 103–103 % | ninguno |
| 20 | Otra resolución y formato | 1/1 | 0/0 | 100–100 % | ninguno |
| 21 | grupo de combate (reserva) | 2/2 | 12/12 | 100–103 % | ninguno |
| 22 | tienda (reserva) | 5/5 | 4/4 | 90–129 % | ninguno |
| 23 | aventura con acertijos (reserva) | 2/2 | 1/1 | 100–106 % | ninguno |
| 24 | juego en primera persona (reserva) | 3/3 | 1/1 | 84–95 % | ninguno |
| 25 | portátil antigua ampliada (reserva) | 1/1 | 3/3 | 100–100 % | ninguno |
| 26 | controles al pie (reserva) | 6/6 | 5/5 | 79–100 % | ninguno |
| 27 | diario de misiones (reserva) | 7/7 | 1/1 | 94–103 % | ninguno |
| 28 | ajustes con valores a la derecha (reserva) | 10/10 | 1/1 | 96–105 % | ninguno |
| 29 | menú japonés de combate (reserva) | 5/5 | 2/2 | 92–100 % | ninguno |
| 30 | mapa con lugares y aviso (reserva) | 5/5 | 0/0 | 89–103 % | ninguno |
| 31 | ficha de estado de un personaje (reserva) | 7/7 | 6/6 | 90–103 % | ninguno |
| 32 | novela visual japonesa con opciones (reserva) | 3/3 | 0/0 | 97–107 % | ninguno |

La misma pantalla leída dos veces, la segunda con ruido, conserva textos, sitio y tamaño (margen:
6 píxeles y un 10 % de letra). Excepción: en la 2, «GOLD 1250» se une o no a su cifra; se ve igual.

## Antes de esta ampliación: 8 de 26 sin fallos contados

La medida de entonces contaba como no traducido el texto vertical o inclinado (4 y 17), así que
esos dos no eran fallos reales.

| N.º | Escenario | Traducido bien | Conservado | Tamaño frente al original | Fallos |
|---|---|---|---|---|---|
| 1 | Menú de RPG con fichas de personajes | 5/7 | 11/14 | 79–135 % | nombre «Lent» tapado por «Cuaresma»; control «B» tapado por «Volver Confirmar»; «Back» sale como «Volver Confirmar»; control «A» tapado por «Volver Confirmar»; «Confirm» sale como «Volver Confirmar» |
| 2 | Menú retro con letra pixelada | 5/6 | 0/1 | 88–88 % | «SAVE» sale como «Guardar»; cifra «LV 12» tapado por ««LY 12»» |
| 3 | Conversación japonesa horizontal | 1/1 | 0/1 | 102–102 % | nombre «ライザ» tapado por «Raiza» |
| 4 | Conversación japonesa vertical | 0/1 | 0/0 | — | sin traducir «この先は危険だから近づかないほうがいい» |
| 5 | Novela visual con retrato y nombre | 1/1 | 0/1 | 100–100 % | nombre «Rose» tapado por «Rosa» |
| 6 | Subtítulos sobre fondo con dibujo | 2/2 | 0/0 | 98–121 % | ninguno |
| 7 | Inventario con varias columnas | 14/14 | 14/14 | 100–104 % | icono espadas tapado por ««X»»; lectura falsa «X» |
| 8 | Tabla de estadísticas | 6/6 | 15/15 | 97–103 % | ninguno |
| 9 | Menú ornamental | 2/5 | 0/0 | 42–106 % | «Recipe Book» sale como ««Libro »»; «World Map» sale como ««MAP»»; «Save Data» sale como ««Datos g»» |
| 10 | Letra estilizada | 5/5 | 0/0 | 95–102 % | ninguno |
| 11 | Indicadores circulares de nivel | 0/0 | 15/16 | — | nombre «Hope» tapado por «Esperanza» |
| 12 | Iconos junto a palabras | 5/6 | 0/0 | 100–103 % | «Supporter» sale como «Apoyo» |
| 13 | Pantalla con idiomas mezclados | 5/5 | 0/0 | 97–100 % | ninguno |
| 14 | Texto progresivo a medio escribir | 1/1 | 0/0 | 103–103 % | ninguno |
| 15 | Opciones de diálogo | 1/3 | 0/0 | 96–104 % | «I need some time to think.» sale como «Necesito tiempo para pensarlo. No.»; «No.» sale como «Necesito tiempo para pensarlo. No.» |
| 16 | Interfaz con textos pequeños | 6/6 | 1/6 | 89–111 % | control «Q» tapado por «Guardado rápido»; control «R» tapado por «Agacharse»; control «C» tapado por «Abrir el diario»; control «J» tapado por «Soltar objeto»; control «F» tapado por «Lanzar hechizo» |
| 17 | Elementos inclinados | 0/2 | 0/0 | — | sin traducir «All-Out Attack»; sin traducir «Critical Hit» |
| 18 | Carteles del escenario | 2/2 | 0/0 | 60–100 % | ninguno |
| 19 | Pantalla con zonas excluidas | 1/1 | 2/2 | 103–103 % | ninguno |
| 20 | Otra resolución y formato | 1/1 | 0/0 | 100–100 % | ninguno |
| 21 | Reserva: grupo de combate | 2/2 | 10/12 | 100–103 % | nombre «Grace» tapado por «Gracia»; nombre «Dawn» tapado por «Amanecer» |
| 22 | Reserva: tienda | 5/5 | 4/4 | 76–129 % | icono bota tapado por «Llave de puerta» |
| 23 | Reserva: aventura con acertijos | 2/2 | 0/1 | 103–104 % | nombre «ルーク» tapado por «Ruku» |
| 24 | Reserva: juego en primera persona | 3/3 | 0/1 | 85–100 % | control «E» tapado por «Hablar» |
| 25 | Reserva: portátil antigua ampliada | 1/1 | 2/3 | 100–100 % | nombre «SPARKY» tapado por «CHISPA» |
| 26 | Reserva: controles al pie | 4/6 | 1/5 | 67–183 % | control «L1» tapado por «L1 Anterior»; «Previous» sale como «L1 Anterior»; control «R1» tapado por «R1 Siguiente»; «Next» sale como «R1 Siguiente»; control «X» tapado por «Detalles»; control «B» tapado por «Cerrar» |

## Cómo repetirlo

`scripts/compatibilidad/README.md`.
