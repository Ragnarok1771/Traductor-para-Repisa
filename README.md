# Traductor

Aplicación Android que lee el texto de un videojuego en pantalla y muestra la
traducción encima, en tiempo real. Pensada para consolas portátiles de doble
pantalla como la AYN Thor: el juego arriba, el panel de control abajo.

- **Funciona sin conexión.** La lectura (OCR) y la traducción se hacen en el
  propio aparato. Los modelos se descargan una vez.
- **Gratis y sin cuentas.** Sin anuncios, suscripciones, telemetría ni
  servidores propios.
- **Privada.** Detener cierra la captura de verdad. Nada sale del aparato salvo
  que elijas tú el motor en línea, y aun así solo sale el texto, nunca la
  imagen.

Android 10 o posterior, ARM64. No necesita root ni Shizuku.

## Motores

| Lectura (OCR) | Traducción |
|---|---|
| ML Kit (incluido) | ML Kit (~30 MB por idioma) |
| PaddleOCR (incluido) | Bergamot, el de Firefox (35–55 MB por dirección) |
| Meiki, para japonés (47 MB) | HY-MT2 1.8B (1 GB) |
| MangaOCR, repaso en japonés (70 MB) | Qwen 3.5 2B (1,4 GB) y Gemma 4 E2B (2,9 GB) |

Opcional y desactivado: Google en línea (a través de Lingva, gratuito y sin
cuenta), con aviso antes de enviar el texto.

## Compilar

Está en [BUILD.md](BUILD.md). Cómo está hecho por dentro, en
[docs/0.4.0/ARQUITECTURA.md](docs/0.4.0/ARQUITECTURA.md).

## Origen y licencia

Traductor es una adaptación independiente de
[PlayTranslate](https://github.com/dominostars/playtranslate) 4.1.1, de
Dominostars y colaboradores. No es la aplicación oficial ni tiene relación con
sus autores; su nombre e icono son marcas suyas ([TRADEMARK.md](TRADEMARK.md))
y aquí no se usan.

Licencia [GPL-3.0](LICENSE). Los motores y modelos de terceros tienen la suya:
[TERCEROS.md](app/src/main/assets/TERCEROS.md).
