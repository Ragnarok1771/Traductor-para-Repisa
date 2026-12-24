# Compatibilidad general — 0.4.5

A las 32 pantallas inventadas de la 0.4.4 (`docs/0.4.4/COMPATIBILIDAD.md`) se suman seis de menús
secundarios. Se dibujan por ordenador, se leen con el PaddleOCR de la app y las traducciones son fijas:
mide la presentación, no la traducción. **No son juegos reales ni la AYN Thor.**

**38 de 38 sin fallos contados.** Las seis nuevas ya salían sin fallos contados a la primera, pero al
mirarlas se veían tres defectos que la prueba no contaba: letra desigual entre filas, columnas corridas
unos 12 px y contorno blanco en texto gris. Se corrigieron con reglas generales, así que ya no sirven
para medir lo desconocido.

Queda un defecto a la vista: en la 35 no hay sitio para «Velocidad del texto» entre su columna y su
valor, y empieza un poco antes que las demás.

| N.º | Escenario | Traducido bien | Conservado | Tamaño frente al original | Fallos |
|---|---|---|---|---|---|
| 1 | Menú de RPG con fichas de personajes | 7/7 | 14/14 | 79–118 % | ninguno |
| 2 | Menú retro con letra pixelada | 6/6 | 1/1 | 85–90 % | ninguno |
| 3 | Conversación japonesa horizontal | 1/1 | 1/1 | 100–100 % | ninguno |
| 4 | Conversación japonesa vertical | 1/1 | 0/0 | — | ninguno |
| 5 | Novela visual con retrato y nombre | 1/1 | 1/1 | 100–100 % | ninguno |
| 6 | Subtítulos sobre fondo con dibujo | 2/2 | 0/0 | 100–121 % | ninguno |
| 7 | Inventario con varias columnas | 14/14 | 14/14 | 100–104 % | ninguno |
| 8 | Tabla de estadísticas | 6/6 | 15/15 | 97–103 % | ninguno |
| 9 | Menú ornamental | 5/5 | 0/0 | 94–133 % | ninguno |
| 10 | Letra estilizada | 5/5 | 0/0 | 95–102 % | ninguno |
| 11 | Indicadores circulares de nivel | 0/0 | 16/16 | — | ninguno |
| 12 | Iconos junto a palabras | 6/6 | 0/0 | 97–103 % | ninguno |
| 13 | Pantalla con idiomas mezclados | 5/5 | 0/0 | 91–98 % | ninguno |
| 14 | Texto progresivo a medio escribir | 1/1 | 0/0 | 103–103 % | ninguno |
| 15 | Opciones de diálogo | 3/3 | 0/0 | 103–104 % | ninguno |
| 16 | Interfaz con textos pequeños | 6/6 | 6/6 | 94–100 % | ninguno |
| 17 | Elementos inclinados | 2/2 | 0/0 | — | ninguno |
| 18 | Carteles del escenario | 2/2 | 0/0 | 62–77 % | ninguno |
| 19 | Pantalla con zonas excluidas | 1/1 | 2/2 | 103–103 % | ninguno |
| 20 | Otra resolución y formato | 1/1 | 0/0 | 100–100 % | ninguno |
| 21 | grupo de combate (reserva) | 2/2 | 12/12 | 100–103 % | ninguno |
| 22 | tienda (reserva) | 5/5 | 4/4 | 92–129 % | ninguno |
| 23 | aventura con acertijos (reserva) | 2/2 | 1/1 | 100–106 % | ninguno |
| 24 | juego en primera persona (reserva) | 3/3 | 1/1 | 84–95 % | ninguno |
| 25 | portátil antigua ampliada (reserva) | 1/1 | 3/3 | 100–100 % | ninguno |
| 26 | controles al pie (reserva) | 6/6 | 5/5 | 79–100 % | ninguno |
| 27 | diario de misiones (reserva) | 7/7 | 1/1 | 94–103 % | ninguno |
| 28 | ajustes con valores a la derecha (reserva) | 10/10 | 1/1 | 96–105 % | ninguno |
| 29 | menú japonés de combate (reserva) | 5/5 | 2/2 | 94–100 % | ninguno |
| 30 | mapa con lugares y aviso (reserva) | 5/5 | 0/0 | 89–103 % | ninguno |
| 31 | ficha de estado de un personaje (reserva) | 7/7 | 6/6 | 95–104 % | ninguno |
| 32 | novela visual japonesa con opciones (reserva) | 3/3 | 0/0 | 97–107 % | ninguno |
| 33 | Ajustes con categorías, valores entre flechas y descripción | 15/15 | 1/1 | 93–105 % | ninguno |
| 34 | Ajustes con deslizadores e interruptores | 8/8 | 4/4 | 100–105 % | ninguno |
| 35 | Opciones con el valor pegado a la etiqueta | 11/11 | 0/0 | 86–122 % | ninguno |
| 36 | Ajustes en dos columnas con pestañas | 20/20 | 4/4 | 93–104 % | ninguno |
| 37 | Ajustes en japonés | 11/11 | 0/0 | 97–106 % | ninguno |
| 38 | Menú de opciones con iconos entre los textos | 10/10 | 2/2 | 97–103 % | ninguno |

Leída dos veces, la segunda con ruido, cada pantalla conserva textos, sitio y tamaño (margen: 6 píxeles
y un 10 % de letra). Excepción: en la 2, «GOLD 1250» se une o no a su cifra; se ve igual.
