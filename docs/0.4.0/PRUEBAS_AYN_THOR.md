> Sustituido por [`docs/0.4.4/PRUEBAS_AYN_THOR.md`](../0.4.4/PRUEBAS_AYN_THOR.md).

# Pruebas en la AYN Thor — Traductor 0.4.1

Nada de esto se ha probado en tu consola. Hazlas en orden: si falla una de las
seis primeras, para ahí y cuéntamelo, porque las demás dependen de ellas.

Si algo falla anota: número de prueba, juego o emulador, qué viste, y la hora.
Una foto de las dos pantallas ayuda.

## Bloque A — Imprescindible

**1. Instalar.** Sigue `COMPILACION_Y_FIRMA.md`.
Debe: abrir directo en el panel, con el icono A/あ y el nombre «Traductor».

**2. Permiso.** Toca **Iniciar**.
Debe: pedir un único permiso y explicarlo. Recomendado: accesibilidad.
Anota: si Android dice «ajuste restringido» al activar accesibilidad.

**3. Descargas.** Panel → **Preparar para viajar** → **Descargar lo que falta y
probar** (japonés → español, con Wi-Fi).
Debe: avanzar el porcentaje y acabar en «Listo sin conexión».
Anota: el mensaje exacto si no llega.

**4. Traducir sin salir del juego.** Panel en la pantalla inferior, juego
japonés en la superior, **Iniciar**.
Debe: aparecer la traducción sobre el texto y seguir funcionando al tocar el
juego. En 0.3.0 se paraba aquí.
Nota: Android puede pedir además permiso para grabar la pantalla, una vez por
sesión. Si lo rechazas sigue funcionando con accesibilidad.

**5. Detener de verdad.** Con traducción en pantalla, toca **Detener**.
Debe: desaparecer todo al momento, irse la notificación y el indicador de
captura, y no volver a salir nada en 30 segundos. Repite desde la notificación y
con **Detener y salir**.

**6. Modo avión.** Actívalo y repite la 4.
Debe: funcionar igual.

## Bloque B — Pantallas y controles

**7. Una captura.** Debe: traducir una vez y quedarse hasta el próximo toque.

**8. Solo en este panel.** «Se muestra» → Solo en este panel.
Debe: quedar el juego limpio y salir el texto abajo.

**9. Apagar la pantalla y cerrar la tapa.** Con la traducción en marcha.
Debe: detenerse. Al volver, el panel dice «Detenido».

**10. Atajos.** Ajustes → Controles y atajos. Graba los tres.
Debe: funcionar dentro del juego. Anota: si el juego también recibe el botón.

**11. Mosaico.** Añádelo desde Ajustes → Controles.
Debe: encender y apagar, y mostrar siempre el estado real.

**12. Mando.** Recorre panel y ajustes solo con la cruceta y A/B.
Anota: cualquier sitio donde el foco se pierda.

**13. Girar y cambiar de juego.** Con la traducción en marcha.
Debe: recolocarse. Anota: recuadros en un sitio equivocado.

## Bloque C — Calidad

**14. Filtro.** En Atelier Ryza: «Level 13», «Attacker», rangos S/A/B, «AM 6»,
FPS del emulador y el nombre Ryza.
Debe: dejarlos igual o usar el glosario. Las frases con números sí se traducen.

**15. Zona excluida.** Ajustes → Captura → Añadir zona excluida sobre el
contador de FPS. Cierra la app del todo y vuelve.
Debe: conservarse.

**16. Motores de lectura.** Misma pantalla con ML Kit, PaddleOCR y Meiki.
Anota: cuál lee mejor y si el juego pierde fluidez.

**17. Motores de traducción.** Las mismas cinco frases con Bergamot y ML Kit.
Anota: cuál suena mejor.

**18. Modelos avanzados.** Con el juego abierto, HY-MT2 (1 GB).
Anota: segundos por frase, tirones, y si Android cierra el juego.

**19. Aspecto.** Cambia fuente, tamaño, contorno y color con la traducción
puesta. Debe: verse al momento.

**20. Idioma automático.** Actívalo y pasa de un juego en japonés a uno en
inglés. Debe: cambiar tras unas pocas lecturas, no con una palabra suelta.

## Bloque D — Resistencia

**21. Una hora de juego** con traducción continua.
Anota: batería al empezar y al acabar, temperatura al tacto, cierres.

**22. Cortar una descarga** a la mitad quitando el Wi-Fi y reanudarla.
Debe: seguir donde quedó.

## Todavía no disponible
- Integración con Repisa.
- Idiomas de interfaz distintos del español.
- Clave de firma definitiva.

## Bloque D — Cambios de la 0.4.1

**20. Notificaciones apagadas.** Ajustes de Android → Aplicaciones → Traductor →
Notificaciones → apagar. Toca **Iniciar** y luego **Una captura**.
Debe: salir un aviso que lo explica y no empezar nada. Vuelve a encenderlas y
repite: debe funcionar.

**21. Notificación en una sola captura.** Toca **Una captura** con la traducción
continua detenida.
Debe: verse la notificación mientras trabaja. Anota: si se queda puesta más de
unos segundos después de terminar.

**22. Otro idioma sin conexión.** «Preparar para viajar» con un idioma que uses y
que no sea japonés ni inglés.
Debe: leer la frase de muestra y traducirla. Anota: el idioma y el mensaje si falla.

**23. Historial largo.** Con más de 200 líneas guardadas, baja hasta el final.
Debe: aparecer «Ver más antiguas» y cargar el resto.

**24. Modelo avanzado con símbolos.** HY-MT2, Qwen o Gemma con un texto que lleve
emojis o corazones.
Debe: traducir sin cerrarse.
