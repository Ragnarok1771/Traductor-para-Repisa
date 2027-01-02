# DECISIONS — Traductor (antes Yumikata)

## D-101. Cada traducción quitada se juzga una vez (0.4.11)
En la primera lectura que mira ese sitio: si el texto sigue, sobraba quitarla y desde entonces se va con calma; si no estaba, se había ido, y que vuelva no cuenta en contra. Una duda espera 12 s como mucho. Basta una falsa alarma para ir con calma: cada una es un parpadeo.

## D-102. Veinte puntos bastan para reconocer un texto (0.4.11)
Con cuarenta, un nombre pequeño nunca llegaba y mandaba el paisaje de detrás. A cambio se vigilan trozos más pequeños, así que también se nota mejor un cambio de un carácter. Un texto que se va se sigue quitando siempre.

## D-103. No se recupera velocidad a costa de textos (0.4.11)
Esperar menos miradas a que una pantalla se asiente bajaba el peor caso 200 ms, pero no la mediana, y dejaba rótulos sin traducir. Leer enseguida lo destapado añadía un 12 % de lecturas sin ganar nada. Se deja lo de la 0.4.10.

## D-104. Los FPS del juego no se miden (0.4.11)
Android no los da a otra app sin permisos especiales. Diagnóstico enseña las imágenes que recibe y dice que no son los FPS. Los del juego se miran en el juego.

## D-105. Todo cifrado (0.4.11)
El tráfico sin cifrar solo existía para servidores de la red local, una función retirada. Ahora lo prohíben Android y cada cliente de red.

## D-084. Leer una parte se decide por lo que cuesta (0.4.8)
Sustituye el límite fijo del 55 % de D-077. Hasta media pantalla se lee solo lo que cambió; entre el 50 y el 80 %, solo si el coste calculado (55 % por superficie y 45 % por renglones, corregido con lo que tarda de verdad cada aparato) no pasa del 85 % de una lectura entera; por encima, entera. Un renglón cortado por el borde se vuelve a leer solo él, alargando la zona por donde se cortó, dos veces como mucho; si sigue cortado, se lee todo. El repaso completo periódico desaparece: con la pantalla quieta solo se compara.

## D-095. PaddleOCR Rápido, automático solo en inglés (0.4.10)
Cambia D-085 para el inglés. En la consola, el comparador dio 118 ms y 352 ms de procesador por lectura, frente a 310 y 918 de Adaptativo, y leyó bien 258 de 268 palabras frente a 254. El japonés sigue con Adaptativo y los demás idiomas con Preciso: no hay medidas que justifiquen cambiarlos. Un lector solo queda guardado si alguien lo eligió, así que toda elección guardada, general o de un perfil de juego, se respeta.

## D-096. Tres hilos para todos los lectores (0.4.10)
Cambia D-086. El motor tiene un solo grupo de hilos por proceso, del tamaño que pidió el primer lector que se cargó, y todos esperan ocupando procesador mientras se lee. Pedir tres en uno y cuatro en otro no servía de nada. Diagnóstico enseña los que hay de verdad. No garantiza un núcleo libre para el juego: eso lo reparte Android.

## D-097. El servicio se sigue creando al abrir la app (0.4.10)
De él dependen los atajos del mando, el editor de regiones y el permiso de captura. Se comprobó que sin sesión no captura, no carga modelos y no deja ninguna tarea repitiéndose. Retrasarlo rompería los atajos sin ahorrar trabajo.

## D-098. Los modelos trabajan en hilos propios y ceden el paso (0.4.10)
Prioridad 5: por debajo del juego, sin llegar a 10, que en Android aparta el hilo a los núcleos lentos. Solo cambia la prioridad de los hilos de Traductor. Se lee y se cierra en el mismo hilo, así que un lector no se puede cerrar a media lectura. Al detener esperan un minuto por si se vuelve a empezar.

## D-099. Un cambio de luz no cuenta como texto nuevo (0.4.10)
Si casi toda la pantalla cambia un poco y casi nada cambia de verdad, solo se lee lo segundo. Lo demás se sigue comparando con lo que se leyó, y el repaso del fondo lo mira todo. Límite: un cambio de texto muy leve justo durante un cambio de luz puede esperar a ese repaso.

## D-100. Una frase corta no es un trozo de la anterior (0.4.10)
Para saber si una lectura es un trozo de la frase conocida se miraban solo las letras sueltas, y las de casi cualquier frase corta están en una larga. Ahora hace falta que un tramo seguido coincida. Si no, es otra frase: se quita la anterior y se espera a leerla dos veces igual, o a su signo final.

## D-090. Con la escena en marcha se lee solo lo que está escrito encima (0.4.9)
Un paisaje que se mueve cambia toda la pantalla y obligaba a leerla entera. Los trazos que no se mueven con la escena son la interfaz: se leen esos y nada más. Se hace comparando los mismos puntos que ya se miraban, sin modelo ni permiso nuevos. Un repaso completo cada cierto tiempo cubre lo que esa regla no vea, y se espacia mientras no encuentre nada. No depende de ningún juego ni del aviso de calor de Android.

## D-091. Una lectura inútil alarga la siguiente espera (0.4.9)
Cada lectura sin nada nuevo alarga el descanso por 1,5 y una con texto nuevo lo devuelve al principio. Un texto que aparece quieto no espera: el descanso solo afecta al paisaje.

## D-092. Segunda lectura solo de letras dudosas, y corrección solo de una letra perdida (0.4.9)
Un renglón con alguna letra poco segura se vuelve a leer con más margen, una vez, y solo vale si es más seguro en todo. Con vocabulario se corrige una única letra, en inglés, si la lectura era dudosa y hay un solo candidato. Con varias letras perdidas no se adivina. Nunca en nombres protegidos, cifras, siglas ni palabras cortas.

## D-093. El lector híbrido se ofrece, no se impone (0.4.9)
Busca como Preciso, a media precisión donde el procesador puede, y reconoce a precisión completa. Queda «en pruebas»: su tiempo y su calor solo se pueden medir en la consola.

## D-094. No se cambia de lector solo según la pantalla (0.4.9)
Tener dos lectores abiertos gasta memoria, y abrir otro sobre la marcha cuesta más que leer. Se queda uno, Adaptativo, con tres hilos.

## D-085. PaddleOCR Adaptativo pasa a ser el automático en inglés y japonés (0.4.8)
Cambia D-082. Busca a dos tercios del tamaño y repasa a tamaño completo solo las zonas de letra diminuta o dudosa; antes buscaba a la mitad, donde un texto pequeño desaparece sin dejar rastro. En las pantallas de prueba acierta lo mismo que Preciso y la búsqueda gasta un 54 % menos de procesador. Pierde cerca de un punto en letra de 11 a 14 px. Preciso sigue disponible, una elección hecha a mano se respeta, y los demás idiomas siguen con Preciso porque no se han medido.

## D-086. Tres hilos en Adaptativo y cuatro en los demás (0.4.8)
Con tres, buscar tarda un 12 % más que con cuatro y gasta un 5 % menos de procesador; con dos, un 46 % más y un 7 % menos. Tres dejan un núcleo más al juego sin que se note. No se cambian según el trabajo: obligaría a recargar el modelo o a tener dos copias en memoria.

## D-087. Alguien que va de paso (0.4.8)
Tres pantallas distintas con menos de 700 ms entre una y otra son navegación: se espera a que pare un poco más de lo que venía tardando, con un tope de 1,5 s. Se decide por la imagen, no por los botones. Entre buscar y reconocer se comprueba si el texto sigue ahí; si se fue casi todo, se abandona, dos veces seguidas como máximo. Con uno o dos textos no se abandona nunca: así un diálogo que se escribe no se retrasa. Solo en el modo de pantalla completa, que es el de la AYN Thor.

## D-088. El calor sube de golpe y baja por escalones (0.4.8)
«Moderado» solo espacia a 4 s las relecturas de escenas que no paran; «grave» pasa al ritmo de ahorro. Para bajar un nivel hacen falta 30 s más fríos: así no se alterna sin parar. Manda el aviso de Android, no una temperatura fija.

## D-089. No se reducen los fotogramas de la captura (0.4.8)
La app no copia ni analiza los fotogramas que llegan, solo los que mira. Que Android entregue menos exige quitar y poner la superficie de la pantalla virtual o dejar de soltar imágenes, y ninguna de las dos es segura en el firmware AYN (D-081). Diagnóstico los distingue.

## D-075. El ritmo se elige por perfil y un valor viejo no manda (0.4.7)
Los perfiles fijan el intervalo (2.000 / 1.000 / 500 ms) y cambiarlo a mano pasa a «Personalizado». Una configuración heredada con otro valor, como los 9 s encontrados en la consola, vuelve al recomendado con un aviso y se puede recuperar. La pantalla se mira a la mitad del intervalo, y un cambio adelanta la lectura sin depender de un botón. Con el mando, un deslizador solo cambia después de pulsar A.

## D-076. Una traducción se queda solo si se puede comprobar (0.4.7)
La sensibilidad se adapta al contraste de cada texto. Si las letras ya no están se quita al momento; si no se puede saber, a los 3 s. Se quita solo la caja dudosa, y si se quitó de más, la espera crece para no parpadear.

## D-077. Se lee solo lo que cambió (0.4.7)
Sustituye la parte de D-074 que descartaba leer por zonas. Se recuerdan 12 pantallas ya leídas, solo en memoria; la nueva se compara con la más parecida y se leen las zonas distintas, con margen y con los renglones que toquen enteros. Si es más del 55 % de la pantalla, o un texto queda cortado por el borde, se lee entera. Además hay un repaso completo de vez en cuando.

## D-078. Palabras sueltas de una o dos letras en iconos (0.4.7)
Una palabra gramatical inglesa aislada de una o dos letras («us», «we») no se traduce: casi siempre es un dibujo mal leído. Se conservan OK, No, Go, On, Up, Hi, Do y Oh. Las etiquetas aisladas dudosas o imposibles por su forma tampoco. Solo con inglés o japonés como origen, y nunca dentro de una frase.

## D-079. Vocabulario propio, sin Apertium (0.4.7)
Unos 730 nombres, 425 modificadores y 390 términos en inglés y japonés, con sus reglas. Es una lista general de videojuegos: ningún juego, coordenada ni nombre fijo. Apertium inglés-español no se incorpora: su licencia dice GPL versión 2 sin «o posterior», así que no está claro que se pueda unir a esta aplicación (GPL-3.0); pesa unos 1,9 MB más su intérprete, y en la prueba daba errores propios («Escondrijo animal»).

## D-080. Las traducciones se guardan entre sesiones (0.4.7)
Hasta 3.000, en el almacenamiento privado que Android no copia a la nube, separadas por idioma y motor. Se guarda lo que dijo el motor y el glosario se aplica después: un glosario nuevo corrige lo guardado sin repetir nada. Una versión nueva de la app o del modelo empieza de cero. Se ve cuánto ocupa, se vacía y se desactiva en Rendimiento → Memoria. Son textos, nunca imágenes, y no es el historial.

## D-081. La captura no se suspende: se ofrece otra forma de mirar (0.4.7)
Con el permiso de captura, Android copia cada fotograma del juego aunque no se mire. Es el gasto fijo sospechoso del calor, sin demostrar. Apagar y encender esa copia cambia la pantalla virtual, y en el firmware AYN hay un bloqueo conocido en ese servicio (`docs/ayn-thor-displaymanager-deadlock-report.md`): se descarta. «Con fotos sueltas» usa la captura del servicio de accesibilidad, que ya existía como respaldo: ninguna copia permanente, a cambio de hasta medio segundo más. Desactivado, y marcado como experimental, hasta medirlo en la consola.

## D-083. Se ajusta con datos del servidor lo que se puede, y se dice qué falta (0.4.7)
Hilos, tamaño de búsqueda y lectura parcial se midieron con los modelos reales en un procesador de servidor. Sirven para comparar entre sí. Temperatura, FPS y tiempos absolutos solo salen de la consola, y no se dan por mejorados hasta tenerlos.

## D-082. PaddleOCR adaptativo, a elegir (0.4.7)
Busca texto a 960 px y repite a 1.920 solo si aparece letra pequeña o algo que descartó y podría serlo. En el servidor acierta casi lo mismo que Preciso, pero perdió 2 de 36 textos diminutos aislados. Por eso no sustituye a Preciso, que sigue de serie. Se quedan los cuatro hilos: con dos se gasta un 13–20 % menos de procesador, pero cada lectura tarda un 40–50 % más. El comparador de Diagnóstico mide las dos cosas en la consola.

## D-068. Se espera a que lo nuevo se quede quieto, no un tiempo fijo (0.4.6)
Tras un botón ya no hay espera de 1 s. Cada captura se compara con la anterior por zonas, sin OCR: se lee cuando la zona nueva deja de moverse, y como mucho a los 1,5 / 1 / 0,6 s según el modo. Lo que lleva rato moviéndose es fondo y no se espera. Una pulsación solo adelanta la mirada: ni borra lo que se ve, ni cancela lo que se está traduciendo, ni obliga a leer. Se retiran `OutsideChangeGate`, `OutsideBlockGrid` y `PhotometricFit`: hacían lo mismo solo en uno de los dos modos de captura.

## D-069. Se comprueba justo antes de enseñar (0.4.6)
Con la traducción lista se mira una captura reciente: si el texto se movió o cambió, su grupo no se enseña. Cuesta una captura, y ninguna si la última tiene menos de 120 ms o no llegó imagen nueva. Se recuerdan las 8 últimas pantallas leídas en la sesión, solo en memoria, para no releer un menú al que se vuelve.

## D-070. Las barras de botones se separan por lo que se ve (0.4.6)
Por los huecos entre letras y los botones leídos, no por mayúsculas ni por un número de palabras. PaddleOCR da ahora la celda de cada letra sin comerse el hueco. Ante la duda no se parte: una frase entera vale más que una barra mal cortada. Si una acción no cabe junto a su botón se prueba su forma breve («Registro»), y si tampoco, queda el original y la traducción va a la pantalla inferior.

## D-071. Vocabulario que se compone, y palabras que decide la pantalla (0.4.6)
Los objetos se arman con reglas (orden y concordancia) a partir de nombres y modificadores, no con una lista de frases. «Staff», «Switch» o «Chest» se deciden por lo demás que hay en pantalla; sin pistas, decide el motor. Solo cuenta la etiqueta entera. Una corrección de la persona manda siempre, también si afecta a una parte de la etiqueta.

## D-072. Si Android frena por calor, Traductor también (0.4.6)
Se usa `PowerManager.addThermalStatusListener` (Android 10, sin permisos). Desde «grave», se trabaja al ritmo de Ahorro hasta que baje, sin tocar el modo elegido. No se usan grados: cambian con cada consola. Si el fabricante no informa, no pasa nada.

## D-073. OpenCV con solo lo que se usa (0.4.6)
`scripts/opencv/compilar.sh` compila la misma versión 4.13.0 con `core` e `imgproc`: 7,1 MB en vez de 24. El APK entregado la lleva siempre; una compilación local que no la tenga usa la completa. No se retira ningún motor.

## D-074. Lo que no se hizo del OCR (0.4.6)
Un renglón con los mismos píxeles exactos no se reconoce otra vez. No se añade una segunda lectura de los fragmentos dudosos, ni lectura a varias escalas, ni recorte por zonas: sin capturas reales no hay cómo medir si mejoran, y las tres gastan más o pueden cortar texto.

## D-067. Las versiones de prueba salen como Pre-release (24-12-2026)
Lo pidió el propietario: los artefactos de Actions son ZIP, exigen cuenta y caducan. El trabajo que publica no recibe la clave. Pasar una versión a definitiva queda a mano, tras su aprobación expresa. Los mapas de errores van a un borrador permanente: en una rama pesarían en cada copia del repositorio y en la Pre-release se confundirían con la descarga. Procedimiento en `docs/ENTREGAS.md`.

## D-062. Un ciclo que falla no termina la sesión (0.4.5)
Toda salida de un ciclo, también una cancelación que nadie pidió, programa el siguiente: espera creciente hasta 15 s y aviso tras tres fallos seguidos. El origen queda en el registro y en Diagnóstico. No se reinicia la captura ni se vuelve a pedir permiso.

## D-063. Las regiones se dibujan sobre el juego (0.4.5)
Sustituye la vista previa de la 0.4.3 por el recuadro de PlayTranslate (revisión `0f3f350`), adaptado a varias regiones, exclusiones y perfiles. La vista previa pedía una captura aparte y obligaba a calcular a escala. Mientras se edita no se captura; blanco y rojo se distinguen además por las rayas.

## D-064. Nada se enseña a medias (0.4.5)
Se retiran los recuadros de espera. Un grupo de textos cercanos se muestra al completarse; si tarda más de 1 s, se enseña lo que haya. Coste: durante la traducción se ve el original, no un hueco.

## D-065. Lo que ya se ve no se recoloca (0.4.5)
La posición y la letra se fijan al dibujar y duran mientras el original no cambie. Solo se aparta un cuadro si había crecido hasta donde el juego escribe ahora otra cosa. Coste: un texto que llega tarde puede quedar un poco más pequeño que sus vecinos.

## D-066. Equilibrado descansa más tras un rato sin texto (0.4.5)
Amplía D-049: tras ocho lecturas seguidas sin nada nuevo, el mínimo pasa de 1,5 s a 3 s. En la simulación son unas 23 lecturas por minuto en vez de 31. Un diálogo que salga solo tras un rato largo de movimiento puede tardar hasta 3 s en leerse; Diálogos rápidos no cambia.

## D-043. La letra se mide, no se supone (0.4.2)
El tamaño sale de la altura real de las letras y la alineación, de la posición del texto en su cuadro o de sus líneas vecinas. No se centra nada por ser una sola línea. El grosor lo decide D-055.

## D-044. Un nombre protegido pertenece a un juego (0.4.2)
Hay un glosario por juego y otro general; gana el del juego. Por eso «Ryza» sale de la lista de fábrica, que se aplicaba a todos.

## D-045. Solo queda un servicio en línea (0.4.3)
Sustituye a D-007 y a la parte en línea de D-031. DeepL, Gemini y OpenAI piden cuenta, clave o pago. Google a través de Lingva no, pero es un servicio no oficial y puede dejar de funcionar: nunca es el recomendado, se pregunta antes de activarlo y, si falla, contesta un motor local.

## D-046. Las claves guardadas se borran al actualizar (0.4.3)
Sin los servicios que las usaban son un secreto sin dueño dentro del aparato.

## D-047. «Instalado, sin probar» es un estado propio (0.4.3)
Tener los archivos no demuestra que funcionen. «Listo sin conexión» solo sale tras leer y traducir una muestra de verdad, y borrar o cambiar un recurso obliga a repetirla.

## D-048. Mirar mucho, leer poco (0.4.4)
Lo caro es leer (OCR), no mirar. Cada captura se compara por muestreo con la última leída y solo se lee si cambió algo del tamaño de un texto. Por seguridad se lee de nuevo cada 25 miradas.

## D-049. Una escena que no para no se lee en cada mirada (0.4.4)
Corrige una regla heredada: con cualquier animación se leía a la cadencia máxima. Ahora hay un mínimo entre lecturas sin texto nuevo: 4 s, 1,5 s o 0,8 s según el modo. Coste: un diálogo que aparezca tras un rato de puro movimiento puede tardar hasta ese tiempo en leerse.

## D-050. No se reduce la resolución de lectura (0.4.4)
Ahorraría trabajo, pero la letra pequeña de los menús es lo primero que se pierde, y no hay medidas en la consola que lo justifiquen.

## D-051. El diagnóstico no guarda nada (0.4.4)
Contadores y tiempos en memoria, sin textos ni imágenes. Cuesta tan poco que no necesita interruptor; la pantalla solo trabaja mientras está abierta.

## D-052. Los nombres se reconocen por dónde están, no por una lista (0.4.4)
Una palabra que encabeza una barra de salud, o varios diálogos distintos, es un nombre: se deja igual esa sesión. Una lista de personajes habría que mantenerla juego a juego. Coste: la primera línea puede traducirse hasta que haya pruebas, un enemigo corriente con barra se queda en inglés, y los nombres en kana o kanji los decide el motor o el glosario.

## D-053. Un modo de lectura es un conjunto de ajustes, no otro sistema (0.4.4)
Automático es el de fábrica y vale para un juego desconocido. Los demás solo cambian agrupación, letra, contorno, opacidad y alineación, así que cambiar uno a mano es estar en «Personalizado». No tocan el rendimiento.

## D-054. Los juegos retro no se amplían antes de leerlos (0.4.4)
Se midió: el lector acierta entre el 91 y el 100 % de la letra pixelada tal cual. Ampliar ×2 o ×3 ganó de 3 a 5 puntos en el mejor caso y bajó de 98 a 87 % en el peor, y siempre cuesta tiempo.

## D-055. El fondo se imita con colores, no se reconstruye la imagen (0.4.4)
Se toma el color que rodea al texto en una rejilla de 8×2 y el grosor de sus letras. Rellenar la imagen con OpenCV da mejor resultado en una foto, pero hay que repetirlo en cada cambio y falla con fondos en movimiento.

## D-056. La captura comparativa va a Descargas, sin permiso nuevo (0.4.4)
Solo a mano y con la sesión abierta. Guarda en `Descargas/Traductor` mediante MediaStore. La imagen traducida es una reconstrucción y lo dice al pie. Nada se envía. Si algo falla a mitad, se borra lo escrito.

## D-057. Las teclas del sistema no son botones del juego (0.4.4)
Encender, volumen, captura, inicio y brillo ocultaban la traducción como si se hubiera pulsado un botón del mando. Ahora se ignoran.

## D-058. El japonés vertical se escribe en horizontal (0.4.4)
En una columna estrecha el español se parte por sílabas o se encoge. Se deja crecer hacia los lados. Cambia el valor de fábrica: quien ya tocó ese ajuste conserva el suyo.

## D-059. Cada fila de una lista conserva sus bordes (0.4.4)
El agrupador heredado daba a todas las filas el ancho del bloque. Se perdían la sangría y la alineación a la derecha, y el sitio para crecer ya lo da el fondo libre medido.

## D-061. Firma permanente validada; sin clave propia no se firma
La actualización de la 0.4.1 a la 0.4.4 funcionó en la AYN Thor conservando los datos, así que la clave temporal se eliminó con autorización del propietario. Gradle ya no recurre a la clave de depuración en la variante de entrega: sin clave propia el APK sale sin firmar, y solo GitHub Actions produce uno instalable encima. Sustituye en eso a D-034 y a D-041.

## D-060. La firma pasa a una clave permanente con traspaso v3 (posterior a la 0.4.4)
La clave de depuración vive en un contenedor temporal. Android 9 admite un traspaso firmado, así que no hace falta desinstalar. La clave la crea y la guarda la persona propietaria; aquí solo entra su certificado público. GitHub Actions firma en una máquina distinta de la que compila.

## D-039. Sin notificación no hay captura (0.4.1)
Completa a D-030. Android permite apagar las notificaciones y seguir capturando; Traductor no: se niega a empezar y explica cómo activarlas. Vale para la traducción continua, «Una captura» y el atajo mantenido.

## D-040. El historial se pagina, no se recorta (0.4.1)
Se guardan hasta 5.000 líneas y solo se veían las últimas. Bajar el límite habría borrado historial ya guardado, así que se añadió «Ver más antiguas».

## D-041. La clave propia, fuera del repositorio (0.4.1)
Sustituye en parte a D-034. Gradle la lee de `traductor.keystore` y `traductor.keystore.password`; sin ellas firma con la clave de depuración del equipo. El desarrollador no la crea ni la guarda: es del propietario.

## D-042. Las opciones de depuración ocultas se borran (0.4.1)
Guardaban texto e imágenes del juego en el aparato y no había forma de verlas ni apagarlas desde la app. Quedan los contadores del informe de diagnóstico, sin texto del juego.

## D-026. Cambio de desarrollador (0.4.0)
El código de 0.3.0 se conserva intacto en el commit `eeca097`. Lo retirado en 0.4.0 se recupera desde ahí.

## D-027. Lo educativo se borra, no se oculta (0.4.0)
Sustituye a D-004 por encargo del propietario. La lectura y la traducción no dependían de nada de ello.

## D-028. Interfaz solo en español (0.4.0)
Sustituye a «se conservan los idiomas del original». Había doce idiomas con textos que ya no existen; mantenerlas costaba tamaño y no servían a nadie.

## D-029. Sin icono flotante (0.4.0)
Se controla desde el panel, la notificación, el mosaico y los atajos. Sigue habiendo ventanas sobre el juego: los recuadros de traducción, los avisos y el editor de zonas.

## D-030. La sesión no depende de que la app esté a la vista (0.4.0)
Lo que la mantiene honesta es la notificación: si Android no deja mostrarla, la sesión se cierra. Excepción: «Solo aquí» se detiene al ocultar el panel, porque capturaría sin enseñar nada.

## D-031. Motor automático (0.4.0)
En línea (si se activó) → Bergamot → ML Kit. Los modelos de más de 1 GB solo se usan si se eligen: compiten con el juego por la memoria.

## D-032. Descargas directas del origen (0.4.0)
Sustituye a D-010. Hugging Face y el almacén de Mozilla, con SHA-256 en el catálogo. Ya no se pasa por `packs.playtranslate.com`: era un tercero que podía desaparecer y que veía cada descarga.

## D-033. Hunyuan-MT 1.5 fuera (0.4.0)
Su licencia excluye regiones. HY-MT2 lo sustituye con Apache-2.0.

## D-034. APK de versión, no de depuración (0.4.0)
R8 y recursos recortados. Se firma con la clave de depuración del equipo que compila, para poder actualizar la instalación existente. Antes de publicar hará falta una clave propia.

## D-035. Permisos (0.4.0)
Sustituye a D-014. Quedan siete: red y estado de red (descargas y servicios opcionales), servicio en primer plano con sus dos tipos (captura visible), notificaciones, y mostrar sobre otras apps (recuadros sin accesibilidad).

## D-036. Sin copia de seguridad del sistema (0.4.0)
`allowBackup=false`: el historial y las claves no deben subir a la nube. Coste: al desinstalar se pierden los ajustes.

## D-037. La opacidad del cuadro no se aplica con captura mezclada (0.4.0)
Cuando la captura incluye nuestros recuadros, la detección de cambios necesita una opacidad conocida.

## D-038. ML Kit sin estadísticas (0.4.0)
ML Kit envía a Google métricas de uso de fábrica, sin ajuste para apagarlo. Se vio en el registro del emulador. Se retiran del manifiesto los tres componentes que las transmiten y se borra lo pendiente. ML Kit sigue funcionando: descarta las métricas.

## D-039. PaddleOCR por defecto en japonés (0.4.0)
Antes, descargar Meiki lo convertía en el motor por defecto. En las mediciones de `docs/0.4.0/MOTORES.md` Paddle lee mejor y viene incluido. Revisable con capturas reales de la Thor.

## D-020. Nombre Traductor e icono A/あ (0.3.0)
La app se llama «Traductor» en lanzador, servicio, notificaciones, textos visibles y `rootProject.name`. El paquete sigue siendo `com.yumikata.app` y las preferencias `yumikata_prefs` para conservar la actualización. Icono adaptativo propio con dos recuadros A y あ.

## D-021. Eliminación de Cloud (0.3.0)
Se borra el paquete `cloud/` y las pantallas Cloud en lugar de solo ocultarlas. Se conserva el lector local de `FrameReaders`. Las pruebas unitarias que dependían de Cloud se retiran porque la función ya no existe.

## D-022. Filtros antes de traducir (0.3.0)
`TextFilter` decide KEEP / REPLACE / TRANSLATE antes de enviar texto al motor. Los elementos protegidos no se traducen y `GroupTranslation.keepOriginal` evita pintar recuadro. `HP 120/120` se reemplaza por `PS 120/120`. El glosario se aplica también a la salida para corregir términos en inglés que el motor deje.

## D-023. Estilos en vivo acotados (0.3.0)
Se implementan en vivo: tamaño mínimo, opacidad, color de letra, color de recuadro, adaptación de colores y crecimiento vertical, con `OverlayUiController.refreshTranslationStyle()` sin reiniciar captura. Quedan pendientes para iteración posterior: fuente, tamaño auto/manual completo, contorno, sombra, márgenes, alineación, duración y vista previa sin sesión.

## D-024. Detección automática solo en traducción (0.3.0)
El idioma se detecta con ML Kit después del OCR y se usa para traducir e historial. El OCR sigue con el idioma manual porque el motor de OCR necesita el paquete de idioma antes de leer.

## D-025. Nativos siguen bloqueados (0.3.0)
No se instaló NDK/CMake ni se descargaron MNN/slimt/OpenCL. El APK sigue solo ARM64 y sin módulos nativos; se documenta como bloqueado.

## D-015. Licencia GPL-3.0 (corrección 0.2.0)
La GPL-3.0 no obliga a que Yumikata sea gratuita. Permite cobrar por la distribución y exige respetar las libertades del usuario y entregar el código fuente correspondiente a quien reciba el software. Se corrige la redacción anterior en la documentación y en Acerca de.

## D-016. Inicio directo (0.2.0)
Se salta el onboarding obligatorio (`SKIP_ONBOARDING = true`). La app abre en la pantalla principal; idioma de interfaz español, destino español, origen seleccionable en la portada. Permisos y modelos se piden al usar la función. La tarjeta de Ajustes rápidos queda opcional en Ajustes → Controles y atajos.

## D-017. Superposición inteligente (0.2.0)
Se conserva la superposición integrada heredada y se mejora el muestreo de colores en `OverlayToolkit.sampleGroupColors`: fondo opaco estimado (anillo + interior), color de texto por píxeles más alejados del fondo y contraste mínimo WCAG 3.0 con alternativa blanco/negro. Dos banderas de usuario en Prefs (`overlayAdaptBgColors`, `overlayAdaptTextColors`). No se promete reconstrucción de fondos complejos.

## D-018. APK solo ARM64 (0.2.0)
La Thor es arm64. La compilación por defecto incluye solo arm64-v8a; `-PyumikataAllAbis` añade armeabi-v7a y `-PyumikataEmulator` añade x86_64. Tamaño: 121 MB frente a 157 MB.

## D-019. Motores nativos (0.2.0)
No están incluidos en la compilación (faltan NDK 28.2.13676358, CMake 3.22.1 y submódulos MNN/slimt/OpenCL). La interfaz lo dice como "No incluido en esta compilación", no "incompatible". Recuperarlos requiere autorización para instalar herramientas en el equipo.

Registro de decisiones de arquitectura y producto tomadas durante los bloques 0 y 1.

## D-001. Base: PlayTranslate v4.1.1 (GPL-3.0)
Se descargó la etiqueta `v4.1.1` (última release al 2026-12-20) dentro de la carpeta
del proyecto. Se conservan `LICENSE`, `TRADEMARK.md`, README y avisos. Yumikata es
una obra derivada y debe distribuirse bajo GPL-3.0 con su código fuente.

## D-002. Paquete `com.yumikata.app`
Se renombró `com.playtranslate` → `com.yumikata.app` en toda la app (código, layouts,
manifest, tests) para instalar junto a PlayTranslate sin conflictos. Los paquetes
Kotlin de los módulos nativos (`com.playtranslate.mnn`, `.bergamot`, `.audioprobe`)
no se renombraron para reducir el cambio; su namespace Android sí es `com.yumikata.*`.
Se cambiaron también `playtranslate_prefs` → `yumikata_prefs` y la autoridad del
FileProvider. Las clases internas mantienen nombres `PlayTranslate*` (p. ej.
`PlayTranslateApplication`) por la misma razón.

## D-003. Módulos nativos sin NDK en 0.1.0
El entorno no tiene NDK 28.2.13676358 ni CMake 3.22.1, y los submódulos MNN/slimt
no están descargados. Instalar NDK/CMake y compilar MNN/slimt requiere descargas
grandes y tiempo; no se hizo sin consultar al propietario.
Decisión: `mnn`, `bergamot` y `audioprobe` compilan solo sus envoltorios Kotlin.
Consecuencia: las funciones que dependen de esas librerías (OCR Paddle/Meiki/MangaOCR,
traductores MNN/Gemma/Qwen/Hy-MT/Bergamot, VAD de audio) no están disponibles.
Sus rutas de interfaz se neutralizan con `YumikataFeatures`:
- `NATIVE_OCR = false`: OCR siempre ML Kit; `OcrModelManager.selectedBackend` devuelve
  el piso ML Kit; `PaddleOcrBridge.engine` y `MeikiBridge.engine` devuelven null.
- `NATIVE_TRANSLATION = false`: `BergamotBackend.supportsNativeRuntime()` y
  `OnDeviceLlmBackend.supportsRequiredAbi()` devuelven false; la cascada de traducción
  cae a ML Kit.
- Plan: en un bloque posterior, instalar NDK/CMake, clonar submódulos y reactivar.
  Esto además habilitará los modelos offline de mayor calidad.

## D-004. Funciones de aprendizaje ocultas, no borradas
Las dependencias internas de OCR/traducción comparten código con diccionarios,
Yomitan, Anki, furigana, cámara, etc. Borrarlas en el Bloque 1 sería riesgoso.
Decisión: ocultar sus entradas de interfaz con `YumikataFeatures.LEARNING_TOOLS = false`
y conservar el código. Lista completa en `CHANGELOG.md`.
Pendiente (Bloque 2/5): ocultar las secciones de furigana en la página de Atajos,
los ajustes de OCR/aprendizaje dentro de "Captura y superposición", el modo
"definiciones" del menú flotante y las herramientas de cámara/diccionario si quedan visibles.

## D-005. Español como idioma de interfaz
Se fija español (`es`) con `LocaleManager` en Android 13+ (persistente por app) y
AppCompat en versiones anteriores. El upstream no ofrecía selector de idioma de
interfaz. Si en el futuro se quiere respetar el idioma del sistema, se quita el
bloque de idioma en `PlayTranslateApplication.onCreate` y `MainActivity.onCreate`.

## D-006. Idioma destino predeterminado: español
`Prefs.targetLang` usa `TranslateLanguage.SPANISH`. El resto de los 59 idiomas de
destino se conserva.

## D-007. Procesamiento local primero
Lingva se siembra `enabled = false` en `OnlineServiceStore.defaultList()`. La
traducción local de ML Kit (descargada una vez, ~30 MB por par de idiomas) es el
motor principal. Los servicios online (Lingva, DeepL, OpenAI, etc.) siguen
disponibles si el usuario los activa.

## D-008. Sin paquete de definiciones del idioma destino
`TargetPackInstaller.needsTargetPack = false` evita descargar ~84 MB de
definiciones de español (aprendizaje). Solo se descarga el modelo de traducción.

## D-009. Auto-actualización desactivada
`UpdateChecker` apuntaba a las releases de PlayTranslate y habría ofrecido una APK
ajena. `maybeCheck` devuelve null y `checkNow` devuelve `Failed`.
`YumikataFeatures.SELF_UPDATE = false`. No hay servidor de actualizaciones propio.

## D-010. Aviso de actualización de paquetes de idioma desactivado en 0.1.0
El catálogo empaquetado marca los paquetes instalados desde el servidor como
"desactualizados" y el aviso reaparecía en cada inicio sin bloquear el uso.
`YumikataFeatures.PACK_UPGRADE_PROMPTS = false` omite el aviso al inicio.
Las descargas siguen usando el CDN público del upstream
(`packs.playtranslate.com`). Si ese servicio desaparece, los paquetes deberán
alojarse o empaquetarse de otra forma.

## D-011. versionCode 100
El catálogo de paquetes exige `appMinVersion = 9`. Yumikata usa `versionCode = 100`
para 0.1.0 (versionName 0.1.0) y debe incrementarse en cada compilación.

## D-012. ABI y emulador
La APK de entrega incluye `arm64-v8a` y `armeabi-v7a` (AYN Thor es arm64).
Para probar en el emulador x86_64 existente se agregó el property opcional
`-PyumikataEmulator` que añade `x86_64` sin afectar la APK de entrega.

## D-013. Cloud fuera de Yumikata
La nube de PlayTranslate (cuentas, OCR/traducción remota) contradice los requisitos.
Fila oculta en todos los builds (`YumikataFeatures.CLOUD = false`). El código
permanece pero no se ofrece.

## D-014. Permisos
No se agregaron permisos nuevos. El manifiesto conserva los del upstream:
INTERNET, ACCESS_NETWORK_STATE, FOREGROUND_SERVICE, POST_NOTIFICATIONS,
FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_MEDIA_PROJECTION,
SYSTEM_ALERT_WINDOW, RECORD_AUDIO, CAMERA, REQUEST_INSTALL_PACKAGES,
REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, BIND_ACCESSIBILITY_SERVICE y permisos de
Anki/Kuma3. Pendiente: en un bloque de endurecimiento, retirar CAMERA, RECORD_AUDIO,
permisos de Anki y REQUEST_INSTALL_PACKAGES (y el código que los pide) cuando se
termine de ocultar esas funciones.
