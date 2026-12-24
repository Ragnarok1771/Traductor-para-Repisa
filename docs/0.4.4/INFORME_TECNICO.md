# Informe técnico — 0.4.4

Cubre la segunda auditoría (0.4.2, 0.4.3 y 0.4.4) y su ampliación. Nada de esto se ha probado en
la AYN Thor. Lo que dice «pruebas» son pruebas automáticas en un servidor.

## 1. De dónde venía cada fallo

| Fallo | Causa | Qué se hizo |
|---|---|---|
| «Lent» → «Cuaresma» | Cada palabra se traducía sin saber dónde estaba | `SessionNames`: es nombre lo que encabeza una barra de salud o varios diálogos |
| Espadas leídas como X | El lector convierte el dibujo en letra y se traducía junto a la palabra | `OcrFilter` separa la letra suelta que mide o está como un icono |
| Letra de otro tamaño, descentrada | El tamaño salía del cuadro, no de la letra | `SourceLayout` mide letra, grosor, alineación y sitio libre |
| Cuadros que tapaban marcos e iconos | Se crecía sin mirar qué había al lado | El crecimiento se detiene ante cualquier borde o dibujo |
| Etiquetas partidas en trozos | La frase de dos renglones se tomaba por dos botones | Se unen si comparten recuadro o forman un término conocido |
| Botones de mando traducidos o tapados | «B Back A Confirm» se leía como una frase | Se separa por palabras y cada botón queda libre |
| Fondo de otro color | Se tomaba una muestra reducida de la imagen | Se lee el borde a resolución completa, en 8×2 colores |
| Calor y consumo | Se volvía a leer la pantalla aunque no cambiara | `LookGate` compara antes de leer |

## 2. Capturas de pantalla que interrumpían la traducción

Revisando el código había dos causas posibles:

1. **Los cuadros se ocultan.** Encender y volumen se tomaban por botones del juego. Corregido. Un
   toque o un gesto los oculta todavía un instante, porque el juego puede haber cambiado.
2. **La sesión se detiene.** Si Android retira el permiso de captura, no se puede seguir sin pedirlo
   otra vez. Ahora se explica en lugar de quedarse en silencio.

Cuál de las dos ocurre en la Thor **no se sabe todavía**: lo dirá la pantalla de Diagnóstico
(prueba 29).

## 3. Rendimiento

- Mirar una captura para decidir si se lee costó 3,3–4,5 ms en el servidor.
- En una escena que no para de moverse se hacen 12, 31 o 61 lecturas por minuto en Ahorro,
  Equilibrado y Diálogos rápidos (simulación).
- Medir letra y fondo solo se hace cuando aparece texto nuevo, no en cada mirada.
- **No hay medida de energía, temperatura ni FPS.** Solo pueden salir de la consola (prueba 17).

## 4. Motores

No se cambió de motor recomendado: Bergamot, y ML Kit para los pares que no conoce. Medidas en
servidor, solo para comparar entre sí (`docs/0.4.0/MOTORES.md`):

| Motor | Por frase | Descarga |
|---|---|---|
| Bergamot | 0,02–0,23 s | 55 + 37 MB |
| HY-MT2 1.8B | 2,0–9,5 s | 1,01 GB |
| Qwen 3.5 2B | 3,0–9,7 s | 1,38 GB |
| Gemma 4 E2B | 3,9–11,1 s | 2,89 GB |

ML Kit sigue sin medir. «Comparar motores» lo mide en la propia consola.

## 5. Compatibilidad general

`docs/0.4.4/COMPATIBILIDAD.md`.

## 6. Límites conocidos

- El nombre de un personaje puede traducirse la primera vez, hasta que haya pruebas de que lo es.
- Un enemigo corriente con barra de salud («Goblin») se queda en inglés.
- Los nombres en kana o kanji dependen del motor o del glosario.
- Sobre un escenario movido el texto queda entre el 62 y el 98 % del tamaño original.
- Un diálogo que aparece tras un rato de puro movimiento puede tardar 4, 1,5 o 0,8 s en leerse.
- No se imita la tipografía del juego: hay cinco estilos y la letra «De píxeles».
- Ninguna región de diálogo tiene prioridad automática sobre las demás.
