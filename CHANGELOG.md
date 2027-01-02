# CHANGELOG — Traductor (antes Yumikata)

## 0.4.11 — 2027-01-02
Cierre del desarrollo ordinario. versionCode 114. Comparación con la 0.4.10 en `docs/0.4.11/INFORME_TECNICO.md` y auditoría en
`docs/0.4.11/AUDITORIA.md`.

**Traducciones más estables**
- Un nombre pequeño sobre un paisaje en movimiento pierde menos veces su traducción.
- Una traducción quitada de más cuenta una sola vez. Dos objetos iguales, el mismo menú o la misma frase otra vez no penalizan.
- Una traducción que no se puede comprobar se retira en 12 segundos como mucho. Antes podían ser 96.

**Vocabulario**
- «Dash» es «Correr» y no «Sal». Unas 80 etiquetas más de movimiento, acciones, mando, cámara e inventario, solo como etiqueta completa.

**Diagnóstico**
- Cada sesión se cierra, se copia y se guarda por separado, también al pausar o al cambiar de idioma o de pantalla.
- Las imágenes por segundo dicen que son las recibidas de Android y no los FPS del juego. Corregida también esa conclusión en la 0.4.10.
- Separa las traducciones quitadas de más de las que se fueron y volvieron.

**Seguridad y limpieza**
- Sin red, la descarga de ML Kit avisa en vez de quedarse esperando y bloquear las demás.
- En Android 10 y 11, pulsar un botón podía cerrar la app.
- Ya no se permite tráfico sin cifrar. Fuera el código de los servidores propios y 26 recursos sin uso.

## 0.4.10 — 2026-12-30
Dejar sitio al juego. versionCode 113. Comparación con la 0.4.9 y límites en `docs/0.4.10/INFORME_TECNICO.md`.

**Que el juego vaya primero**
- Traductor abierto sin traducir no captura, no lee, no carga modelos y no se queda dando vueltas.
- Leer y traducir ceden el paso al juego cuando los dos quieren el procesador, y todos los lectores usan tres hilos.
- Al detener, los modelos se sueltan al minuto. Si vuelves a empezar antes, no se recargan. Al cambiar de lector, el anterior se suelta.
- La pantalla de Traductor ya no se redibuja si no hay nada nuevo o si está tapada.

**Leer menos**
- PaddleOCR (Rápido) pasa a ser el automático en inglés. Si habías elegido un lector, también en un perfil de juego, se respeta.
- Pararse un momento y seguir andando ya no lee la pantalla entera cada vez.
- Donde ya se vio que no hay texto no se vuelve a leer enseguida, zona por zona.
- Quitar una traducción o un cambio de brillo ya no obligan a leerlo todo.
- Un renglón dudoso solo se lee dos veces si parece texto de verdad, y no se repite si ya se sabe el resultado.

**Diálogos**
- Una frase corta después de una larga ya no espera hasta dos segundos.

**Menús de Traductor**
- Los selectores muestran cada opción en su tarjeta, con letra más pequeña, una descripción corta y la opción activa marcada.

**Diagnóstico**
- Horas de apertura, inicio y fin, memoria antes y después, lector e hilos usados de verdad, imágenes por segundo recibidas de Android mientras se lee y mientras no (no son los FPS del juego), y por qué se hizo cada lectura.
- Guarda las cinco últimas sesiones en la consola. Se copian y se borran por separado.

## 0.4.9 — 2026-12-30
Leer menos y antes mientras se juega. versionCode 112. Comparación con la 0.4.8 y límites en
`docs/0.4.9/INFORME_TECNICO.md`.

**Jugar, no solo mirar menús**
- Con la cámara o el personaje en movimiento solo se lee lo que el juego escribe encima, no el paisaje.
- Los avisos cortos, los subtítulos, las opciones con tiempo limitado y los avisos que aparecen poco a poco salen antes.
- Un cambio de luz ya no obliga a leer toda la pantalla otra vez.
- Si una lectura no encuentra nada nuevo, la siguiente espera más. Un texto nuevo no espera.

**Diálogos**
- Una frase que termina de escribirse se lee sin esperar al siguiente repaso.
- El nombre de quien habla ya no parpadea en cada frase.

**Menús**
- Mover la selección no junta dos opciones, no borra las vecinas y, si solo cambia el color, no vuelve a leer nada.

**Mejor lectura y vocabulario**
- Las primeras y últimas letras de cada renglón se leen mejor, y las letras dudosas se leen dos veces.
- Si se pierde una sola letra de un nombre conocido y no hay duda, se corrige.
- Vocabulario nuevo: «Arena cenicienta», «Muda de serpiente», «Trigo de Wasser» y otros.

**Diagnóstico y comparación**
- Diagnóstico conserva con qué se capturó y dice cuánto se leyó con la escena en marcha, cuánto se evitó y qué lecturas no sirvieron.
- «Comparar motores» usa más imágenes, hace dos vueltas y separa letras, palabras, signos, cifras y nombres.
- Nuevo lector «PaddleOCR (Híbrido, en pruebas)». No es el automático.

## 0.4.8 — 2026-12-29
Menos trabajo, menos calor posible. versionCode 111. Comparación con la 0.4.7 y límites en
`docs/0.4.8/INFORME_TECNICO.md`.

**Menos trabajo para la consola**
- PaddleOCR Adaptativo, el nuevo lector automático en inglés y japonés, busca el texto a menor tamaño y solo repasa con detalle las zonas de letra diminuta. Si habías elegido un lector, se respeta.
- Si cambia solo una parte de la pantalla, se lee solo esa parte en más casos que antes.
- Un renglón que sale cortado se completa leyendo ese renglón, no la pantalla entera.
- Con una pantalla quieta ya no hay lecturas de repaso.

**Menús rápidos**
- Al bajar deprisa por una lista se espera a que te detengas, con un máximo de 1,5 s.
- Si la pantalla cambia mientras se busca el texto, esa lectura se abandona antes de reconocerlo.

**Calor**
- Si Android avisa de que la consola está caliente, se espacian las lecturas de escenas que no paran. Con calor grave se pasa al ritmo de ahorro. El ritmo vuelve poco a poco, no de golpe.

**Nombres de objetos**
- Los posesivos ingleses se traducen bien: «Reaper's Scythe» es «Guadaña de la Parca», y «Hunter's Bow», «Arco del cazador».
- Más vocabulario general de videojuegos. Tu glosario sigue mandando y ahora se prepara una sola vez.

**Avisos y diagnóstico**
- Si la captura se cierra desde Android, el aviso ya no parece un error.
- Diagnóstico conserva el primer motivo de parada y enseña el tiempo acumulado, el uso de procesador, las lecturas enteras y sus motivos, y el trabajo evitado.
- «Comparar motores» prueba también con tres hilos.

## 0.4.7 — 2026-12-28
Correcciones de la prueba física de la 0.4.6. versionCode 110. Comparación con la 0.4.6 y límites en
`docs/0.4.7/INFORME_TECNICO.md`.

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

## 0.4.6 — 2026-12-24
Correcciones de la segunda prueba física de la 0.4.5. versionCode 109. Comparación con la 0.4.5 y límites en
`docs/0.4.6/INFORME_TECNICO.md`.

**Una sola traducción por menú**
- Ya no se espera 1 s fijo tras un botón: se lee cuando el menú deja de moverse, con un máximo según el modo.
- Antes de enseñar una traducción se comprueba que su texto sigue ahí y en el mismo sitio.
- Los menús que pasan deprisa se descartan; solo sale el último.
- Volver a un menú recién visto no lo lee otra vez.
- Un diálogo que se escribe mientras se pulsan botones ya no se queda sin traducir.

**Barras de botones**
- Cada acción se traduce junto a su botón, en inglés y japonés, sin tapar los iconos.
- Si no cabe, se usa una forma breve; si tampoco, queda el original y la traducción va a la pantalla inferior.

**Vocabulario de juegos**
- Objetos compuestos con el orden y la concordancia del español, y palabras de varios sentidos según la pantalla.
- Una corrección tuya manda siempre, también si es solo una parte del texto.

**Consumo y tamaño**
- Un renglón idéntico no se reconoce dos veces.
- Si Android avisa de que la consola se calienta demasiado, Traductor baja al ritmo de Ahorro hasta que se enfríe.
- El APK baja de 85,9 a 70 MB: OpenCV lleva solo lo que se usa. No se retira ningún motor.

**Diagnóstico**
- Tiempo desde el botón y desde el cambio hasta el primer texto y hasta la traducción completa.
- Traducciones no enseñadas, pantallas y renglones no releídos, y temperatura según Android.

## Entregas — 2026-12-24
- Las versiones de prueba se publican como Pre-release con el APK directo, notas y SHA-256. Los mapas de errores se conservan aparte. La app no cambia.

## 0.4.5 — 2026-12-24
Solo correcciones de la prueba física de la 0.4.4. versionCode 108. Detalle, con lo demostrado y lo que
es hipótesis, en `docs/0.4.5/INFORME_TECNICO.md`.

**La traducción no se queda muerta**
- Si un ciclo de lectura se interrumpe o falla, el siguiente se programa siempre, con esperas crecientes hasta 15 s. Antes una sola interrupción inesperada dejaba la sesión «activa» sin traducir.
- El panel y Diagnóstico dicen el estado real: esperando cambios, leyendo, traduciendo, pausada mientras se edita, sin nada que leer o reintentando, con el motivo.
- Una región entera bajo la barra de estado ya no provoca un error en cada lectura.
- Si las zonas excluidas lo tapan todo, se explica y se deja de capturar hasta que cambie.
- Una región guardada con datos dañados se repara o se descarta ella sola; el resto se conserva.
- Cada cambio de regiones o de juego hace una sola actualización; antes eran dos.

**Editor de regiones nuevo**
- Vuelve el recuadro de PlayTranslate directamente sobre el juego: se mueve desde dentro y se ajusta desde lados y esquinas. Blanco traduce; rojo con rayas excluye.
- La pantalla inferior tiene dos listas, «Regiones de traducción» y «Regiones excluidas», con activar, Editar, Renombrar y Eliminar a la vista en cada una, y «Eliminar todas» con confirmación.
- «Volver a pantalla completa» desactiva las regiones sin borrarlas.
- Nada se guarda hasta confirmar; cancelar deja todo como estaba. La sesión sigue abierta y vuelve a traducir sola.
- Desaparece la vista previa de la pantalla inferior.

**Presentación en un solo paso**
- Cada texto aparece una vez, ya traducido, con su tamaño y sitio finales. No hay recuadros provisionales.
- Lo que ya se ve no se mueve ni cambia de letra cuando llega otro texto.
- Los textos cercanos salen juntos y no esperan al más lento de la pantalla.

**Menús secundarios**
- La traducción empieza (o acaba) en la misma vertical que el original, para que las columnas sigan rectas.
- Una nota de letra pequeña ya no encoge a todas las opciones del menú.
- El contorno del texto gris sobre fondo oscuro es oscuro. Antes salía blanco y parecía negrita.

**Consumo y medidas**
- En Equilibrado, si la escena se mueve un buen rato sin traer texto, se lee cada 3 s en vez de cada 2. Al aparecer texto, o al pulsar algo si la accesibilidad está activa, vuelve a su ritmo.
- Con el juego quieto se hace una lectura por cambio, no dos.
- Diagnóstico separa 17 etapas, con la primera lectura aparte, mediana y p95, y cuenta reinicios de ciclo y cambios de regiones.

## 0.4.4 — 2026-12-24
Entrega conjunta de la 0.4.2, la 0.4.3 y la 0.4.4. versionCode 107. Detalle en
`docs/0.4.4/INFORME_TECNICO.md`.

**Cualquier juego, desde el primer momento**
- Los nombres de personaje se deducen de la pantalla: lo que encabeza una barra de salud o distintos diálogos no se traduce («Lent» ya no es «Cuaresma»). Se puede apagar en Ajustes → OCR → Nombres propios.
- Terminología común de videojuegos para etiquetas enteras en inglés y japonés («Gathering Tools» → «Útiles de recolección»). El glosario de la persona manda.
- Las barras de controles se traducen por palabras y dejan a la vista cada botón (B, A, L1…).
- Las etiquetas partidas en dos o tres renglones se traducen como una; las opciones de recuadros distintos, por separado.
- Los restos de una o dos letras ya no producen cuadros fantasma.

**Aspecto**
- El fondo del cuadro toma el color exacto que rodea al texto y, si cambia de un lado a otro, lo reconstruye. Los marcos no se tapan.
- Cada fila de un menú conserva su sangría o su alineación a la derecha, y los iconos pequeños pegados a un texto no se tapan.
- El grosor imita al original y los textos que en el juego miden igual llevan el mismo tamaño.
- El japonés vertical se escribe en horizontal. Se cambia en Ajustes → Superposición.
- Fuente nueva «De píxeles».

**Modos y herramientas**
- Modo de lectura: Automático, Menús e inventarios, Diálogos y novelas visuales, Subtítulos, Retro y Personalizado. Cada juego recuerda el suyo.
- Captura comparativa: a mano, guarda en Descargas/Traductor el original, la traducción reconstruida, un diagnóstico y un informe.
- Encender, volumen y captura de pantalla ya no ocultan la traducción. Si Android cierra el permiso de captura, Traductor lo dice. Diagnóstico enseña lo último que ocultó los cuadros o detuvo la sesión.

**Velocidad y consumo**
- Una pantalla que no cambia ya no se vuelve a leer, tenga texto o no. Antes solo se evitaba en algunos casos y con imágenes idénticas al píxel.
- Las escenas que no dejan de moverse y no traen texto nuevo se leen menos veces.
- Si la frase que se está traduciendo desaparece del juego, se abandona y no se enseña.
- Los recuadros en espera ya no parpadean: obligaban a redibujar encima del juego.
- Tres modos: Ahorro de batería, Equilibrado y Diálogos rápidos. Se cambian desde el panel sin detener y cada juego recuerda el suyo.
- Pantalla de diagnóstico: tiempos por etapa, capturas descartadas, traducciones reutilizadas, memoria y errores. Solo números, sin guardar nada.
- «Comparar motores» mide en la consola la lectura y la traducción por separado.
- Los ajustes del idioma automático se confirman aunque la pantalla esté quieta.

## 0.4.3 — incluida en la 0.4.4
**Regiones y juegos**
- Varias regiones a la vez, zonas excluidas y un editor en la pantalla inferior sobre una vista previa.
- Cada juego recuerda sus idiomas, motores, regiones, aspecto y glosario.

**Motores y descargas**
- Motor recomendado local (Bergamot, y ML Kit si no conoce el par), aunque haya Internet. El panel dice cuál contesta.
- Al tocar Iniciar sin modelos se explica qué falta, cuánto pesa y se descarga, prueba y empieza desde ahí.
- Recursos ordenados por idioma, con el estado de cada dirección y avisos antes de borrar algo compartido.

**Retirado**
- DeepL, Gemini, OpenAI y compatibles, con sus claves, su consumo y sus pantallas. Queda Google en línea, gratuito y sin cuenta, con aviso previo. Al actualizar se borran las claves guardadas.

## 0.4.2 — incluida en la 0.4.4
- La traducción toma el tamaño, la posición y la alineación del texto original, sin tapar lo vecino.
- Los iconos junto a un nombre no se leen como letras ni quedan tapados.
- Nombres protegidos o con traducción propia, por juego o para todos, manteniendo pulsada una palabra del resultado.
- «Ryza» deja de estar protegida de fábrica para todos los juegos: se añade al glosario del suyo.
- Panel de resultados recogible, que no mueve lo que estás leyendo.

## 0.4.1 — 2026-12-23 (entrega para revisión)
Corrige los 16 puntos de la auditoría de la 0.4.0.

**Corregido**
- No se captura nada si las notificaciones de Traductor están apagadas: la app lo dice y no empieza. «Una captura» y el atajo mantenido también muestran ya la notificación mientras trabajan.
- «Listo sin conexión» exige leer una muestra en los 26 idiomas de origen; en 16 se daba por bueno sin leer nada. Cambiar de lector de texto borra el resultado anterior.
- Si Android no puede cifrar una clave de servicio en línea, la app avisa, no cierra la pantalla y conserva la clave anterior.
- El historial deja ver todo lo guardado con «Ver más antiguas»; antes solo mostraba lo último.
- Los modelos grandes podían cerrar la app con un emoji o con una respuesta cortada a mitad de un carácter.
- «Cancelar» ya no aparece en una descarga de ML Kit que no se puede cancelar.
- El aviso de modelo ausente nombra los idiomas en español, no sus códigos.

**Retirado**
- Seis opciones de depuración sin pantalla y sus grabadores de imagen y texto.
- Funciones sin uso de traducción, historial y catálogo; dos dependencias, dos textos y los datos de prueba de lo educativo.

**Pruebas y compilación**
- Pruebas nuevas de Detener, notificaciones apagadas, filtro, idioma automático, muestras de lectura y claves.
- La versión optimizada puede firmarse con una clave propia guardada fuera del repositorio.
- versionCode 104.

## 0.4.0 — 2026-12-23 (entrega para revisión)
Cambio de desarrollador, auditoría completa y puesta a punto. Detalle en
`docs/0.4.0/MODIFICACIONES.md`.

**Añadido**
- Panel de control propio para la pantalla inferior.
- Motores locales recuperados: PaddleOCR, Meiki, MangaOCR, Bergamot, HY-MT2, Qwen 3.5 y Gemma 4.
- «Preparar para viajar»: descargar, cancelar, reanudar, borrar, comprobar archivos y probar el par leyendo y traduciendo de verdad.
- Zonas excluidas permanentes, glosario general y perfil por juego.
- Fuente, contorno, sombra, márgenes, alineación, duración y tamaño fijo, con vista previa.
- Idioma automático en vivo con varios indicios antes de cambiar.
- Mosaico de ajustes rápidos y tres atajos de mando.

**Corregido**
- La traducción continua se paraba sola al salir de la aplicación.
- El filtro podía colocar una traducción sobre otro texto.
- Se pedía permiso de captura cada vez que se pausaba.
- La sesión figuraba activa después de perder el permiso.
- Las peticiones en línea seguían tras pulsar Detener.
- ML Kit descargaba modelos sin preguntar y enviaba estadísticas de uso a Google.
- Los errores de descarga salían en inglés y fuera de la vista.
- Los idiomas aparecían en inglés si el sistema no estaba en español.
- Un modelo grande atascado podía mostrar una fila interminable de signos.
- Un acceso directo al gestor de ventanas que en AYN puede bloquear la aplicación.

**Retirado**
- Icono flotante, asistente inicial, Anki, Yomitan, diccionarios, furigana, pinyin, cámara, grabación de voz, preguntas a la IA, servicios en la nube del proyecto original, actualizador y apoyo económico.
- El registro de cada botón pulsado, la copia de seguridad en la nube y el permiso para saltarse el ahorro de batería.

**Compilación**
- versionCode 103. APK optimizado con R8. Interfaz solo en español.

## 0.3.0 — 2026-12-21 (entrega para revisión)
- Nombre visible **Traductor**; icono propio (A/あ); versionCode 102, versionName 0.3.0.
- Inicio directo con panel de control (estado, idioma, motor y chips: Origen, ⇄, Destino, Detectar auto, Motor, Pantalla, Región, Presentación, Captura puntual, Iniciar auto, Detener, Preparar para viajar, Filtros, Ajustes).
- Detener real de sesión (`stopCaptureSession`, `ACTION_STOP_SESSION`, notificación).
- Icono flotante neutralizado en las superposiciones.
- Yumikata Cloud eliminado por completo (paquete, pantallas, filas y referencias).
- Ajustes: hub de 9 categorías; Captura, OCR y Superposición separados en tres páginas. La página OCR muestra siempre el motor ML Kit.
- Estilos en vivo: tamaño mínimo, opacidad del recuadro (20–100 %), color de letra, color de recuadro, colores adaptados y crecimiento vertical, sin reiniciar la captura.
- Filtros de texto antes de traducir: números, porcentajes, fracciones, horas, fechas, FPS, estadísticas, nombres protegidos, español ya traducido; HP 120/120 → PS 120/120; glosario editable y aplicado a la salida.
- Detección automática de idioma tras el OCR con ML Kit; el OCR sigue con idioma manual.
- Pantallas nuevas: Preparar para viajar y Filtros. Migración `v030_migrated` (fija `show_overlay_icon=false` y `vertical_text_grow=false`).
- APK: `releases/Traductor-0.3.0-debug.apk` (arm64-v8a, 120.683.966 bytes, SHA-256 `a460314c1431e4e5fe3e277fcbc0ab3ef8d97186e6104e6b2f41ccdca52c6bc8`).
- Pruebas unitarias nuevas: `TextFilterTest` (13) y `HomeDecisionTest` actualizado; retiradas las pruebas de Cloud obsoletas.
- Pendiente: módulos nativos (NDK/CMake/MNN/slimt), pruebas en AYN Thor física, más estilos en vivo y verificación visual de filtros.

## 0.2.0 — 2026-12-21 (auditoría oficial)
- Inicio directo: sin onboarding obligatorio, sin pedir permisos ni descargas al abrir (`SKIP_ONBOARDING`). Español desde el primer arranque.
- Identidad: encabezado de marca, icono de lanzador PNG, icono de tarjeta rápida e icono de notificación propios.
- Ajustes: hub de 12 categorías con descripciones; secciones heredadas de configuración/aprendizaje/soporte/debug ocultas.
- Superposición inteligente: muestreo de fondo opaco y estimación de color de texto con contraste WCAG; ajustes "Adaptar color de fondo" y "Adaptar color del texto".
- Se eliminan de la interfaz Furigana/Pinyin, Definiciones, filtro furigana, MangaOCR y Cloud OCR.
- Lingva desactivado por defecto en la migración inicial (traducción local ML Kit primero).
- Motores nativos muestran "No incluido en esta compilación" en lugar de "No compatible con este dispositivo".
- Permisos eliminados: CAMERA, RECORD_AUDIO, REQUEST_INSTALL_PACKAGES y Anki.
- APK solo arm64-v8a por defecto: 121 MB (antes 157 MB). versionCode 101.
- Se corrige la afirmación sobre GPL-3.0: no obliga a distribuir gratis; permite cobrar y exige respetar libertades y entregar el código fuente.

## 0.1.0 — 2026-12-20 (Bloque 0 + Bloque 1)

Base: PlayTranslate v4.1.1 (https://github.com/dominostars/playtranslate), GPL-3.0.

### Identidad
- Nombre de app: **Yumikata** (etiqueta de lanzador, servicio de accesibilidad, notificaciones, textos visibles en 21 idiomas).
- Paquete: `com.yumikata.app` (namespace y applicationId). Reemplazo global de
  `com.playtranslate.*` en la app; los módulos `mnn`, `bergamot` y `audioprobe`
  conservan su paquete Kotlin `com.playtranslate.*` y usan namespace `com.yumikata.*`.
- `versionCode = 100`, `versionName = 0.1.0`.
- Preferencias propias: `yumikata_prefs`. FileProvider: `com.yumikata.app.fileprovider`.
- Icono provisional propio (adaptive icon vectorial: burbuja morada con "Y" sobre grafito).
- Tema oscuro por defecto (`ThemeMode.Default = DARK`) y acento morado por defecto (`AccentColor.Default = Violet`).
- Interfaz forzada a español latino: `LocaleManager` en Android 13+ y AppCompat en Android 12 y anteriores; servicio `AppLocalesMetadataHolderService` con `autoStoreLocales`.

### Funcionalidad (Bloque 1)
- Idioma destino predeterminado: español (`Prefs.targetLang` → `TranslateLanguage.SPANISH`).
- Prioridad local: Lingva viene desactivado por defecto; la traducción local de ML Kit es el motor principal. El usuario puede activar servicios online en Ajustes → Servicios de traducción.
- OCR: se usa siempre el motor incluido de ML Kit (`YumikataFeatures.NATIVE_OCR = false`). Se evita el aviso de "OCR lento" de PaddleOCR.
- Se omite la descarga del paquete de definiciones del idioma destino (84 MB) y el arranque de Bergamot.
- Auto-actualización desactivada (`UpdateChecker.maybeCheck` → null, `checkNow` → Failed). No se ofrece la APK de PlayTranslate.
- Aviso de "actualizaciones de paquetes de idioma disponibles" desactivado en el inicio.
- Corrección: `BergamotTranslator` ya no intenta cargar `libbergamot_jni.so` (causaba cierre inesperado al traducir sin servicios online).
- Corrección: `versionCode` mínimo 100 para cumplir `appMinVersion = 9` del catálogo de paquetes upstream.

### Ocultación de funciones de aprendizaje (interfaz; el código interno se conserva)
- Ajustes: tarjeta "Aprender idioma" (Ask, Anki, Yomitan, TTS) oculta.
- Ajustes: fila de grabación de audio para Anki oculta.
- Ajustes: fila "Yumikata Cloud" (alfa) oculta siempre.
- Ajustes: filas Cámara, Diccionario, Comprobar actualizaciones, Discord y Donar ocultas.
- Bienvenida: fila de "aprendizaje" oculta; texto de portada orientado solo a videojuegos.
- Onboarding: fila "Buscar palabras" oculta.
- Resultado: botón flotante de Anki oculto; botón de furigana/pinyin oculto.
- Gesto de arrastre predeterminado del icono flotante: "Sacar la ventana de resultados" (antes: búsqueda de palabras).

### Compilación
- `./gradlew assembleDebug` funciona con JDK 17, Android SDK 35 + plataforma 36
  (descargada automáticamente por AGP 9.2.0) y Gradle 9.5.1.
- Los módulos `mnn`, `bergamot` y `audioprobe` compilan solo sus envoltorios Kotlin
  (sin `externalNativeBuild`) porque NDK 28.2.13676358 y CMake 3.22.1 no están instalados.
- Opción `-PyumikataEmulator` agrega ABI `x86_64` solo para pruebas en emulador.
- APK de prueba: `releases/Yumikata-0.1.0-debug.apk` (arm64-v8a + armeabi-v7a, 157 MB, debug).
