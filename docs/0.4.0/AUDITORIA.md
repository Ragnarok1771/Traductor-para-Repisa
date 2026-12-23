# Auditoría de Traductor 0.3.0

Fecha: 2026-12-23. Se revisó el proyecto entregado (`Yomikata.rar`), su APK
`Traductor-0.3.0-debug.apk` y la documentación, comparándolos con el código. El
estado recibido está intacto en el commit `eeca097`.

## Resumen

La base heredada de PlayTranslate es buena: captura, agrupado de texto y
recuadros son sólidos. Lo añadido en 0.1.0–0.3.0 era sobre todo una capa de
interfaz encima, con dos fallos que por sí solos impedían usar la aplicación, y
con los motores avanzados ausentes del APK. La documentación describía como
hechas funciones comprobadas solo por lectura de código.

## Fallos críticos

| # | Fallo | Efecto para ti | Estado |
|---|---|---|---|
| 1 | La sesión se cerraba en cuanto la app dejaba de estar a la vista | Al volver al juego se paraba la traducción continua | Corregido |
| 2 | El filtro acortaba la lista de frases después de crear los recuadros | Una traducción podía aparecer encima de otro texto | Corregido |
| 3 | Pausar destruía el permiso de captura | Android volvía a preguntar cada vez | Corregido |
| 4 | Al perder el permiso o apagar la pantalla, la sesión figuraba activa | «Sesión activa» falsa | Corregido |
| 5 | Las peticiones en línea seguían tras pulsar Detener | Texto enviado después de detener | Corregido |

## Privacidad

| Hallazgo | Estado |
|---|---|
| El servicio de accesibilidad anotaba en el registro **cada botón pulsado**, también en la versión final | Eliminado |
| Un receptor de pruebas de captura era accesible desde otras apps en el APK de depuración | Eliminado |
| Todas las descargas pasaban por `packs.playtranslate.com`, un tercero | Ahora directas desde Hugging Face y Mozilla, con SHA-256 |
| ML Kit enviaba **estadísticas de uso a Google** en segundo plano. Se descubrió ejecutando la app, no leyendo el código | Anulado y comprobado en emulador |
| ML Kit descargaba modelos por su cuenta | Ahora solo con tu permiso |
| Una sesión podía seguir capturando si Android no mostraba la notificación | Ahora se cierra y lo explica |
| Copia de seguridad en la nube activada | Desactivada |

## Funciones anunciadas que no estaban completas

| Documentación 0.3.0 | Código real |
|---|---|
| Icono flotante «neutralizado» | Todo su código seguía dentro, y el mosaico dependía de él |
| Cloud «eliminado» | Quedaban restos en traducción, lectura y catálogo |
| Funciones educativas retiradas | Solo ocultas: se compilaban con sus recursos |
| «Listo para viajar» | Decía «listo» mirando si existían archivos, sin probarlos |
| Idioma automático | Solo en captura única, y no reconocía japonés con el lector latino |
| Ajustes de rendimiento y almacenamiento | No existían, o abrían otra pantalla |
| Contorno, sombra, fuente, márgenes, alineación, duración | No existían |
| Compilar según `BUILD.md` | Instrucciones de otro proyecto («GameLens») |

## Motores ausentes

El APK 0.3.0 no llevaba ninguna biblioteca de MNN ni de Bergamot: solo
funcionaban ML Kit para leer y para traducir. Las fuentes estaban completas en
el RAR; faltaban el NDK y CMake.

## Tamaño: 120,7 MB

| Parte | MB |
|---|---|
| Código sin optimizar (compilación de depuración) | ~40 |
| OpenCV | 24 |
| Traductor de ML Kit | 16 |
| Lector de ML Kit | 11 |
| Resto: modelos y recursos | ~30 |

Unos 1.200 de 1.446 textos y 166 archivos de recursos no se usaban.

## Licencias

- `slimt` (Bergamot) figuraba sin licencia clara: es **GPL-2.0 o posterior**,
  compatible con la GPL-3.0 de Traductor.
- **Hunyuan-MT 1.5** prohíbe su uso en algunas regiones. Se retiró; HY-MT2 lo
  sustituye con Apache-2.0.
- Las demás están en `app/src/main/assets/TERCEROS.md`.

## Riesgo conocido: la firma

Android solo actualiza una app si la firma coincide. Tu 0.3.0 está firmada con
la clave de depuración de tu Windows, que no estaba en el RAR (y no debe
estarlo). El APK compilado aquí lleva otra. La solución está en
`COMPILACION_Y_FIRMA.md`.
