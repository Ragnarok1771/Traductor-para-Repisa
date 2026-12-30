# Qué separar antes de llevar Traductor a otra app

Solo es un mapa. En la 0.4.10 no se ha movido nada de sitio ni ha empezado ninguna integración.

## Qué ya se puede abrir sin que trabaje
- **La pantalla principal** muestra ajustes y estado. No carga lectores ni traductores, no pide la captura y, tapada, no redibuja nada.
- **El servicio de captura** se crea al abrir la app porque de él dependen los atajos del mando, el editor de regiones y el permiso de captura. Sin sesión, solo mantiene el canal de notificaciones, el aviso de temperatura y esos atajos.
- **Los modelos** (`Models`) se cargan con la primera lectura o traducción y se sueltan al minuto de detener.

## Qué depende de `MainActivity`
| Componente | Para qué la usa | Qué haría falta |
|---|---|---|
| `CaptureService` | Saber si la app está a la vista y en qué pantalla (`isInForeground`, `foregroundDisplayId`), y abrirla desde la notificación | Un aviso de «pantalla propia visible» que dé quien la aloje, y un destino configurable en la notificación |
| `PlayTranslateAccessibilityService` | Saber si la app está a la vista | El mismo aviso |
| `Prefs.isSingleScreen` | Distinguir pantalla dividida | El mismo aviso |
| `PlayTranslateTileService` | Abrir la app desde el acceso rápido | Destino configurable |

## Qué depende del servicio de captura (`CaptureService.instance`)
| Componente | Para qué | Qué haría falta |
|---|---|---|
| `MediaProjectionCaptureBackend` y `MediaProjectionCaptureSource` | El permiso y la captura viven en el servicio | Pasarles el servicio al crearlos, en vez de buscarlo |
| `CaptureBackendResolver` y `CaptureLifecycle` | Detener la sesión y avisar de un cambio de método | Una interfaz pequeña: «activa» y «detener» |
| Ajustes, Regiones, Historial y `Choices` | Refrescar lo que se ve al cambiar algo | Escuchar los cambios de ajustes, en vez de llamar al servicio |
| `OverlayUiController` | Saber cuál es la pantalla del juego | Recibirla como dato |

## Qué depende del arranque de la aplicación (`PlayTranslateApplication`)
- La lista de motores de traducción, el contexto de los lectores, el método de captura y las marcas de ventanas propias se preparan ahí. Es ligero, pero otra app tendría que llamarlo.
- `Models` usa el ámbito de tareas de la aplicación para soltar la memoria.

## Orden sugerido, cuando se autorice
1. El aviso de «pantalla propia visible» y el destino de la notificación.
2. La interfaz «activa / detener» para el método de captura.
3. Una única función de preparación con lo que hoy hace la aplicación al arrancar.

Lo que ya no necesita cambios: lectura (`OcrManager` y lectores), traducción (`TranslationBackendRegistry`), comparación de pantalla (`LookGate`, `ReadMemory`) y diálogos (`TypewriterGate`).
