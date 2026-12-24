# Pruebas en la AYN Thor — Traductor 0.4.4

Nada de la 0.4.2, 0.4.3 y 0.4.4 se ha probado en tu consola. Hazlas en orden: si
falla una del bloque A, para ahí y cuéntamelo.

**Si algo falla, anota:** número de prueba, juego, qué viste, la hora y el texto de
*Ajustes → Rendimiento → Diagnóstico → Copiar las medidas* (solo lleva números). Una
foto de las dos pantallas ayuda.

## Bloque A — Que siga funcionando lo que ya aprobaste

**1. Actualizar encima.** Refirma como la última vez (`docs/0.4.0/COMPILACION_Y_FIRMA.md`)
e instala sin desinstalar.
Debe: abrir con tus idiomas, regiones, historial y modelos. Anota: lo que falte.

**2. Iniciar, una captura y Detener.**
Debe: igual que en la 0.4.1. Al detener se van la notificación y el indicador al momento.

**3. Diez veces Iniciar y Detener seguidas**, alguna sin esperar a que arranque.
Debe: acabar siempre en «Detenido» y poder empezar otra vez.

**4. Notificaciones apagadas.** Ajustes de Android → Traductor → Notificaciones →
apagar. Toca **Iniciar** y **Una captura**.
Debe: explicar el motivo y no empezar.

## Bloque B — Superposición (0.4.2)

**5. Tamaño y sitio.** Menús, un diálogo y el nombre de quien habla.
Debe: letra de tamaño parecido al original, lo centrado centrado, lo de la izquierda a
la izquierda. Anota: qué texto sale más pequeño o tapa a otro.

**6. Iconos.** Pantalla de estado con espadas cruzadas junto a Ryza; espada, escudo y
botas junto a Attacker, Defender y Supporter.
Debe: el nombre sin una X delante, los iconos a la vista y solo la palabra traducida.

**7. Nombres.** Panel → **Juego** → Añadir. Mantén pulsada «Lent» en el texto original
del panel → Conservar siempre → glosario del juego. Haz lo mismo con «Ryza».
Debe: quedar «Lent» y «Ryza» también dentro de las frases.
Ojo: Ryza ya no viene protegida de fábrica, porque eso afectaba a todos los juegos.

**8. Cifras.** LV 13, HP 120/120, AM 6, 60 FPS.
Debe: todo igual, salvo HP, que sale PS.

**9. Panel recogible.** Mostrar y ocultar resultados. Con el panel abierto y el texto
bajado, deja que llegue una traducción nueva.
Debe: no perder tu sitio y ofrecer «Hay una traducción nueva: ver».

## Bloque C — Regiones, perfiles y descargas (0.4.3)

**10. Dos regiones a la vez.** Panel → **Regiones**. Pide la vista previa y dibuja con el
dedo «Diálogo» y «Menú».
Debe: traducirse solo eso. Anota: si la vista previa no sale.

**11. Zona excluida** sobre el contador de FPS. Cierra la app del todo y vuelve.
Debe: conservarse.

**12. Dos juegos.** Regiones y modo distintos en cada perfil; cambia de uno a otro.
Debe: volver cada uno a lo suyo.

**13. Idioma que no tengas.** Elige uno sin descargar y toca **Iniciar**.
Debe: decir qué falta y cuánto pesa, descargar, probarlo y empezar solo.

**14. Cortar la descarga** quitando el Wi-Fi y repetir.
Debe: decir «Descarga incompleta» y seguir donde quedó.

**15. Modo avión, japonés → español.** «Preparar para viajar» → Japonés → descargar y
probar. Activa el modo avión y juega.
Debe: decir «Listo sin conexión» y traducir. Repite con inglés.

**16. Google en línea.** Motor → Google.
Debe: avisar antes de que el texto sale de la consola. Vuelve luego a Recomendado.

## Bloque D — Velocidad y consumo (0.4.4)

**17. Tres modos.** Mismo juego, mismo sitio, 5 minutos cada uno: Ahorro de batería,
Equilibrado y Diálogos rápidos. Se cambia en el panel → **Rendimiento**, sin detener.
Anota de cada uno: PWR, temperatura y FPS al final, y copia las medidas del diagnóstico.
Hazlo también con Traductor detenido: sin esa cifra no se sabe cuánto gasta él.

**18. Pantalla quieta.** Un menú sin tocar nada durante un minuto.
Debe: en Diagnóstico subir «Descartadas» y casi no «Lectura». La traducción no parpadea.

**19. Diálogo automático** en Diálogos rápidos, con las frases apareciendo letra a letra.
Debe: salir poco después de completarse la frase y no enseñar la anterior al cambiar de
escena. Anota: el «Total» del diagnóstico.

**20. Fondo en movimiento con texto quieto,** y un personaje pasando por detrás del cuadro.
Debe: mantenerse la traducción. Anota: si parpadea.

**21. Comparar motores.** Traducción detenida → Diagnóstico → **Comparar ahora**. Primero
con Bergamot y ML Kit; después, si quieres, con uno avanzado descargado.
Hazlo una vez con el juego abierto arriba y anota si pierde FPS. Copia el resultado.

**22. Una hora seguida** en Equilibrado.
Anota: batería al empezar y al acabar, temperatura y memoria del diagnóstico al
principio y al final. Si la memoria sube sin parar, es un fallo.

**23. Historial largo.** Con más de 200 líneas, baja hasta el final.
Debe: aparecer «Ver más antiguas».

**24. Idioma automático.** De un juego japonés a uno en inglés.
Debe: cambiar tras un par de lecturas.

## Todavía no disponible
- Integración con Repisa.
- Comparar motores con imágenes de tus juegos: usa textos dibujados por la app.
- Medir la batería desde la app: hay que leer el PWR de la consola.
- Clave de firma definitiva.
