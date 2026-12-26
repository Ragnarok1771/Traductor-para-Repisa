# Entregas

Norma permanente desde el 24-12-2026. La firma y sus claves están en `firma/README.md`.

## Versión de prueba
Todo APK para auditoría física se publica como **Pre-release** de GitHub, para bajarlo directamente
desde la AYN Thor, sin ZIP.

1. Subir `versionCode` y `versionName`. Una versión publicada no se sustituye: se saca otra.
2. Escribir `docs/<versión>/PRELIMINAR.md` en español: notas del parche, problemas conocidos y estado de
   las pruebas, diciendo qué se probó en emulador y qué en la consola.
3. Subir el cambio y lanzar **Actions → APK firmado** con «publicar» marcado:

```bash
gh api -X POST repos/Ragnarok1771/Traductor-para-Repisa/actions/workflows/apk.yml/dispatches -f ref=RAMA -F 'inputs[publicar]=true'
```

Compila, pasa las pruebas, firma en otra máquina, repite las comprobaciones de paquete, certificado,
traspaso y versión, guarda el mapa y publica `v<versión>` con `Traductor-<versión>-arm64.apk`. Añade solo el
SHA-256 y al final lo descarga sin cuenta para comprobarlo.

4. Poner el versionCode en `firma/ultima-entrega` y anotar enlace y SHA-256 en `PROGRESS.md`.
5. Adjuntar en el chat el APK publicado, tras comprobar su SHA-256, y dar el enlace de la Pre-release y el directo, con las notas y la guía de pruebas.

Sin marcar «publicar» solo compila y firma: no sale nada en Releases.

### Publicar un APK ya firmado, sin recompilar
**Actions → Publicar Pre-release**, con el número de la ejecución que lo firmó y su SHA-256 registrado. Sirve
mientras duren sus artefactos: tres días el APK y uno el mapa. Si no
coincide, o si el código de la app ha cambiado desde entonces, no publica.

## Versión definitiva
Solo cuando el propietario apruebe **expresamente** esa versión. Es el mismo APK, sin recompilar: en la
Pre-release, **Edit** → quitar «Set as a pre-release», cambiar el título y actualizar el estado de las pruebas.
Ningún flujo automático lo hace.

## Archivos internos
| Archivo | Dónde | Cuánto dura |
|---|---|---|
| APK firmado | Pre-release, a la vista | Permanente |
| Mapa de errores (`mapping-*.txt.gz`) | Borrador «Archivos internos de desarrollo», etiqueta `interno` | Permanente |
| APK sin firmar y copias de trabajo | Artefactos de Actions | 1 y 3 días |

El borrador no se publica ni se borra. No aparece en las descargas públicas: solo lo ve quien puede escribir en el
repositorio. Guarda un mapa por APK entregado; sin él, un «Último error» de esa versión no se puede leer.

Para guardar solo el mapa de una ejecución, lanzar «Publicar Pre-release» sin SHA-256. Para leer un error:

```bash
gh release download interno -p 'mapping-0.4.5-*' -D releases && gunzip releases/mapping-0.4.5-*.gz
```

```bash
scripts/retrace.sh error.txt
```
