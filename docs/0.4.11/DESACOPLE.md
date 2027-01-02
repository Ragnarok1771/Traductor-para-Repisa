# Preparar la integración con Repisa

Amplía el mapa de la 0.4.10. **No se ha movido código, no se ha abierto el proyecto de Repisa y no ha empezado ninguna integración.** Todo lo que se dice de Repisa son condiciones por comprobar en su propia auditoría: aquí solo se conoce el lado de Traductor.

## 1. Qué puede ser un módulo independiente

| Módulo propuesto | Qué lleva hoy | ¿Depende de la pantalla o del servicio? | Esfuerzo |
|---|---|---|---|
| `mnn` | Motor de lectura y de modelos grandes | No. **Ya es un módulo** | Ninguno |
| `bergamot` | Motor de traducción local | No. **Ya es un módulo** | Ninguno |
| Lectura: `ocr/`, `OcrManager`, `language/` | Lectores, agrupado de líneas, idiomas | No | Bajo |
| Traducción: `translation/`, `TranslationCache` | Motores, orden, caché | No. Solo necesita un `Context` y los ajustes | Bajo |
| Vocabulario y filtros: `filter/` | Glosario, términos de videojuego, nombres | No | Bajo |
| Recursos: `recursos/`, `net/` | Catálogo, descargas, huellas | No | Bajo |
| Historial: `translationlog/` | Base de datos y su guardado | No | Bajo |
| Captura: `capture/` | Accesibilidad o proyección de pantalla | **Sí**, del servicio | Medio |
| Sesión en vivo: `LookGate`, `ReadMemory`, `TypewriterGate`, `Presence`, los dos modos | Cuándo leer y qué enseñar | En parte: los dos modos reciben el servicio | Medio |
| Ventanas: `overlay/`, `OverlayUiController`, `ui/TranslationOverlayView` | Recuadros, avisos, editor de regiones | **Sí**, del servicio y de las pantallas | Medio |
| Pantallas de Traductor: `MainActivity`, `ui/` | Panel, ajustes, descargas, diagnóstico | Es la interfaz. En Repisa se sustituye o se reutiliza | Según el diseño |

Lectura, traducción, vocabulario, recursos e historial se pueden separar sin tocar la sesión. Conviene que `Prefs`, que hoy lo conocen todos, pase por partes: cada módulo solo necesita unos pocos ajustes.

## 2. Qué depende de `MainActivity`

| Quién | Para qué | Qué hace falta |
|---|---|---|
| `CaptureService` (5 sitios) | Saber si la app se ve, en qué pantalla, y abrirla desde la notificación | Un dato «pantalla propia visible, y en cuál», que dé quien aloje el traductor, y un destino configurable |
| `PlayTranslateAccessibilityService` | Saber si la app se ve | El mismo dato |
| `Prefs.isSingleScreen` | Distinguir pantalla dividida | El mismo dato |
| `PlayTranslateTileService` | Abrir la app desde el acceso rápido | El mismo destino |

Son tres valores en total: visible, pantalla y destino. Es el cambio más pequeño y el que más desata.

## 3. Separar `CaptureService` y sus referencias globales

`CaptureService.instance` se usa en 14 archivos.

| Quién | Para qué | Cómo quitarlo |
|---|---|---|
| Captura por proyección (backend, fuente y permiso) | El permiso vive en el servicio | Recibir el servicio al crearse |
| `CaptureBackendResolver`, `CaptureLifecycle` | Detener, avisar de un cambio de método | Una interfaz de dos funciones: «¿activa?» y «detener» |
| Ajustes, Regiones, Historial, Diagnóstico, `Choices`, informe de sesión | Refrescar o preguntar el estado | Escuchar el estado publicado (`SessionState`), que ya existe |
| `OverlayUiController` | Saber cuál es la pantalla del juego | Recibirla |
| `PlayTranslateAccessibilityService`, `PlayTranslateApplication` | Avisar de cambios de ventana y de pantalla | La misma interfaz de sesión |

El servicio de accesibilidad también se busca de forma global y no hay otra manera: Android lo crea él. Basta con que solo lo conozca el módulo de captura.

**Condición que no se puede perder:** `stopCaptureSession` es la única salida y nunca se captura sin notificación visible.

## 4. Arranque: de `PlayTranslateApplication` al de Repisa

Hoy, al abrirse el proceso, se hace esto. Nada carga modelos ni captura:

| Paso | ¿Hace falta con Repisa abierta y sin traducir? |
|---|---|
| Registro de cierres inesperados | Una sola app puede tenerlo. Decidir cuál manda |
| Contexto de los lectores y elección de captura | No. Puede esperar a abrir el traductor |
| Lista de motores de traducción | No. Son objetos vacíos hasta la primera frase |
| Abrir las traducciones guardadas, en un hilo | No. Lee un archivo |
| Aviso de que vuelve la red | No |
| Saber qué pantalla propia está delante | Sí, si el traductor está en marcha |
| Marcas de ventanas propias (`OwnWindowMask`, `OwnActivities`, `OwnWindowClock`) | **Desde el principio.** Evitan un bloqueo conocido de la AYN Thor y que la app se lea a sí misma. Deben cubrir también las pantallas de Repisa |

Propuesta: una función `Traductor.preparar(app)` con lo último, y `Traductor.abrir()` con el resto, la primera vez que se use. `Models` necesita además un ámbito de tareas que viva lo que la aplicación: se le pasa.

## 5. Conservar las pantallas superior e inferior

- Traductor elige la pantalla del juego por su identificador de Android y guarda una región por pantalla. No depende de que la app se llame de una forma ni de `MainActivity`, salvo por el dato del apartado 2.
- **Cuidado principal:** si Repisa ocupa la pantalla inferior, Traductor la tratará como propia. Hoy, si hay varias pantallas elegidas, no se lee la que tiene delante una pantalla propia; y la traducción en el panel depende de que el panel esté a la vista. Con Repisa de lanzador, esas reglas tienen que distinguir «Repisa está abajo» de «Repisa tapa el juego».
- Todas las ventanas tienen que seguir saliendo de `OwnWindows`: pedirlas directamente puede bloquear la app en AYN.
- No se ha probado con un lanzador en la pantalla inferior. Hace falta la consola.

## 6. Captura, accesibilidad y notificación

| Pieza | Qué pasa al cambiar de app |
|---|---|
| Accesibilidad | El permiso pertenece a la app y al nombre de la clase. En Repisa hay que **concederlo otra vez**. Android enseña un aviso serio: debe seguir siendo opcional |
| Proyección de pantalla | Android pide permiso en cada sesión. Igual que ahora |
| Servicio en primer plano | Repisa tendría que declarar los tipos `mediaProjection` y `specialUse` |
| Mostrar sobre otras apps, notificaciones, red | Permisos nuevos para Repisa si no los tiene. `INTERNET` es para descargas: revisar qué promete Repisa hoy |
| Acceso rápido y atajos del mando | Hay que volver a colocarlos |

## 7. Que Repisa abierta no cargue modelos

Ya se cumple en Traductor: los modelos se cargan con la primera lectura o traducción y se sueltan al minuto de detener. Hay una prueba automática del servicio sin sesión y otra, en emulador, de soltar los modelos.
Lo que hay que vigilar al integrar: que ninguna pantalla de Repisa llame a `OcrManager` o a los motores al dibujarse, y que `preparar()` no cree el servicio de captura.

## 8. Migrar los datos

Traductor guarda todo en su carpeta privada. **Otra app no puede leerla**, ni con la misma firma.

| Datos | Dónde están | Cómo pasarlos |
|---|---|---|
| Modelos | `no_backup/models`, `no_backup/ocr`. Inglés a español: 37 MB. Japonés: dos modelos, 91 MB | Volver a descargarlos es lo más simple y seguro. Copiarlos exige comprobar las huellas igual |
| Ajustes, perfiles de juego, regiones, glosarios | Un solo archivo de ajustes, `yumikata_prefs` | Se exporta como texto pequeño |
| Historial | `no_backup/translationlog` | Copiar la base de datos, o empezar de cero |
| Traducciones guardadas | `no_backup/traducciones.cache` | No migrar: se rehace sola |
| Modelos de ML Kit | Los guarda su propia biblioteca | Volver a descargarlos |

Dos caminos para ajustes, glosarios e historial:
1. **Un archivo que la persona guarda y abre.** No exige nada entre las dos apps.
2. **Un proveedor de datos en Traductor, con permiso de firma.** Solo lo podría leer una app firmada con la misma clave. Más cómodo, pero exige que Repisa use la clave de Traductor o que se declare su certificado.

Cualquiera de los dos pide una última versión de Traductor con esa salida. **La 0.4.11 no la tiene**: sería una función nueva y no está autorizada. Hasta entonces, no hay que desinstalar Traductor.

## 9. Lo que pesaría en Repisa

**Tamaño.** El APK de Traductor ocupa 70 MB. Por partes, medido en la 0.4.10 (la 0.4.11 es prácticamente igual):

| Parte | MB | ¿Imprescindible? |
|---|---|---|
| ML Kit, traducción | 16,4 | No, es el respaldo de Bergamot |
| ML Kit, lectura de cinco escrituras | 14,7 | No para inglés y japonés. Sí como respaldo |
| Modelos de PaddleOCR | 12,6 | **Sí** |
| OpenCV reducido | 8,1 | **Sí**, lo usa PaddleOCR |
| MNN | 5,1 | **Sí** |
| Código | 3,7 | En parte |
| Bergamot | 3,1 | **Sí** |
| Chino simplificado y tradicional | 2,4 | Solo para chino |
| ML Kit, detectar el idioma | 1,3 | Solo para el idioma automático |
| Resto | 2,5 | En parte |

- El mínimo para inglés y japonés sería de unos **35 MB** más las descargas. Es una suma, no un APK construido.
- Quitar los respaldos es una decisión tuya: la orden vigente es no quitar motores solo por tamaño.
- También cabe dejarlo como una descarga aparte, para que Repisa no crezca si no se usa.

**Memoria.** Datos tuyos en la consola con la 0.4.10: 56 MB antes de empezar, 367 MB al detener y 377 MB un minuto después de media sesión. Repisa abierta sin traducir no debería notar más que los pocos MB del código. **Está sin medir.** Si Repisa es el lanzador, Android la mantiene viva: aquí es donde conviene que el traductor corra en **su propio proceso**, para que al terminar se devuelva toda la memoria.

## 10. Licencias

Esto es un resumen técnico, no un consejo legal. Conviene que lo revise alguien que sepa.

| Qué | Licencia | Qué implica |
|---|---|---|
| Traductor, por venir de PlayTranslate | GPL-3.0 | **Si su código se mete dentro de Repisa y se distribuye, el conjunto queda bajo GPL-3.0**: hay que ofrecer el código de Repisa. Es la decisión más importante de todas |
| slimt | GPL-2.0 o posterior | Igual |
| ML Kit | Condiciones de Google, no es libre | Ya convive con la GPL en el proyecto original. Hay que mirarlo antes de publicar en una tienda |
| Modelos Bergamot | CC-BY-SA-4.0 | Atribución, y compartir igual si se modifican |
| Meiki OCR | LGPL-3.0 | Solo se descarga. Atribución |
| MNN, PaddleOCR, OpenCV, OpenCC4J, AndroidX | Apache-2.0 | Conservar avisos |
| PlayTranslate, nombre e icono | Marca | No se pueden usar |

Van con el código: `LICENSE`, `TRADEMARK.md` y `assets/TERCEROS.md`, que tiene que poder leerse desde la app.

Dos apps separadas que solo se llaman entre sí no obligan, en principio, a que Repisa sea GPL. Por eso la primera etapa de abajo no cierra ninguna puerta.

## 11. Integración por etapas

| Etapa | Qué se hace | Depende de | Riesgo | Cómo se vuelve atrás |
|---|---|---|---|---|
| 0. Auditoría de Repisa | Permisos, licencia, tamaño, arranque, pantallas, clave de firma | Tu autorización | Ninguno | — |
| 1. Repisa abre y detiene Traductor | Las dos apps instaladas. Repisa lanza el juego y Traductor con un toque | 0 | Bajo. Pone a prueba el orden de apertura y las pantallas | Quitar el botón |
| 2. Decidir la licencia | GPL para Repisa, o seguir con dos apps | 0 y consejo legal | **Alto si se salta** | No se puede deshacer lo ya publicado |
| 3. Separar lo que no depende de nadie | Lectura, traducción, vocabulario, recursos, historial, como módulos dentro de este repositorio | 2 | Bajo: lo cubren las pruebas que ya hay | Un cambio por módulo |
| 4. Separar la sesión | Los tres valores de `MainActivity`, la interfaz de sesión y `preparar()`/`abrir()` | 3 | Medio: captura, permisos y ventanas | Un cambio por pieza, y prueba en la consola |
| 5. Entrar en Repisa, en su propio proceso | Traducir desde Repisa. Traductor sigue instalado | 4 | **Alto**: accesibilidad, doble pantalla, bloqueo de AYN | Apagar la función. Traductor sigue sirviendo |
| 6. Migrar datos | Ajustes, glosarios e historial | 5 y una salida en Traductor | Medio: pérdida de datos | No borrar nada en Traductor hasta confirmar |
| 7. Retirar Traductor | Solo cuando lo decidas | 6 y varias semanas de uso | Bajo | Este repositorio queda como referencia |

**Lo que puede salir mal aunque todo compile:** que Repisa de lanzador cambie qué pantalla cree Android que está delante; que el consumo al abrir Repisa antes que el juego se parezca a lo que viste al abrir Traductor primero, cuya causa sigue sin demostrar; y que dos servicios de accesibilidad, el de Traductor y el de Repisa, estén activos a la vez.
