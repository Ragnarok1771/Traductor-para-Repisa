# Escenarios de compatibilidad

`escenas.py` dibuja pantallas de juego inventadas, las lee con el mismo PaddleOCR que lleva la
app (`lector.py` es su lector pasado a Python) y guarda imagen, lectura y solución en
`app/src/test/resources/escenas`. Ninguna imagen sale de un juego real.

`CompatibilityTest` pasa cada una por el agrupado, el filtro y el dibujo de la app, y deja en
`app/build/compatibilidad` una imagen por escenario y `resultados.md`:

```bash
./gradlew :app:testDebugUnitTest --tests '*CompatibilityTest*'
```

Los escenarios 1 a 20 sirven para ajustar. Los de **reserva** se dibujaron después, para medir si
lo hecho vale para una pantalla nueva. Al ajustar algo mirando uno, deja de servir para eso: ya
pasó con 24, 27, 28, 30 y 31. Para volver a medir hay que dibujar otros.

Los 33 a 38 (0.4.5) son menús secundarios, y los 39 a 41 (0.4.6), barras de botones apretadas. Ya se han usado
para ajustar. En los de barras, `panel` marca lo que no cabe junto a su botón y debe quedar en la pantalla inferior.

Volver a generarlos solo hace falta para añadir uno. Necesita Python con `MNN==3.6.2`,
`opencv-python-headless`, `pillow` y `numpy`, y una carpeta con estas fuentes de Google Fonts
(OFL): Nunito, Cinzel, PressStart2P, VT323, Oswald, MedievalSharp, NotoSansJP, DotGothic16,
ShipporiMincho y Exo2-Italic.

```bash
python escenas.py CARPETA_DE_FUENTES 42
```
