# Modificaciones de la 0.4.0

Qué cambió, por apartado del encargo. Lo comprobado está en `PROGRESS.md`; lo que falta, en `PRUEBAS_AYN_THOR.md`.

## Identidad
- Nombre visible único: Traductor. Icono propio A/あ también en notificación y
  mosaico. Identificador `com.yumikata.app` intacto, para poder actualizar.
- Créditos y licencias legibles desde Ajustes → Acerca de.

## Panel de control
- Pantalla propia, pensada para la inferior: idiomas e intercambio, idioma
  automático, motor de lectura y de traducción, pantalla, zona, presentación,
  juego, estado real, descargas pendientes, **Iniciar**, **Una captura** y
  **Detener y salir**. Muestra el texto completo de cada traducción.
- Abre directo. Se eliminaron el asistente inicial y las pantallas heredadas.
- Se maneja con el dedo o con el mando.

## Icono flotante
Eliminado con su código. Lo que hacía está en el panel, la notificación, el
mosaico y los atajos.

## Detener
Una sola salida que cancela, suelta la captura, limpia la pantalla y retira la
notificación, en ese orden. Ver `ARQUITECTURA.md`.

## Filtro y glosario
- Deja intactos números, niveles, HP, porcentajes, FPS, horas, fechas y texto ya
  en español. Cada grupo se apaga por separado.
- Glosario general y uno por juego. Un nombre sin traducción queda protegido.
- Zonas excluidas permanentes: lo que quede dentro ni se lee.

## Superposición
- Respeta columnas y límites, ajusta la letra y no se solapa.
- Si no cabe, el texto completo está siempre en el panel.
- Fuente, tamaño, negrita, alineación, colores, opacidad, contorno, sombra,
  márgenes, esquinas, posición y duración, al momento y con vista previa.

## Motores
- Recuperados MNN y Bergamot compilándolos desde su código.
- Detalle, tamaños y resultados en `MOTORES.md`.

## Preparar para viajar
- Descargas con cancelar y reanudar, huella SHA-256, reparar y eliminar.
- «Listo sin conexión» solo aparece después de leer y traducir de verdad una
  frase con los modelos locales.

## Idioma automático
Cambia cuando varias lecturas coinciden. También en modo continuo.

## Servicios en línea
Opcionales y apagados. Explican qué se envía antes de activarse. Si fallan o no
hay red, sigue el motor local. Las claves van cifradas.

## Privacidad
ML Kit enviaba estadísticas de uso a Google por su cuenta. Se retiraron los
componentes que lo hacen y se borra lo pendiente. Comprobado en emulador.

## Ajustes
Diez apartados: Captura, OCR, Traducción, Superposición, Controles y atajos,
Descargas y almacenamiento, Rendimiento, Apariencia, Privacidad y permisos, y
Acerca de.

## Retirado
Anki, Yomitan, diccionarios, furigana y pinyin en pantalla, cámara, grabación de
voz, preguntas a la IA, nube del proyecto original, actualizador, apoyo
económico y doce idiomas de interfaz.

## Tamaño

| Versión | Tipo | MB |
|---|---|---|
| 0.2.0 | depuración, sin motores nativos | 121,1 |
| 0.3.0 | depuración, sin motores nativos | 120,7 |
| 0.4.0 | optimizada, **con** todos los motores | 86,2 |

Lo que más ocupa ahora es OpenCV (24 MB), el traductor de ML Kit (16), los
modelos de PaddleOCR (12,6) y el lector de ML Kit (11).
