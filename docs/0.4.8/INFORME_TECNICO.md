# Informe técnico de la 0.4.8

Versión centrada en gastar menos. **Nada de esto se ha medido en la AYN Thor.** Hay tres clases de datos, y no se mezclan:
- **Simulación:** el código real con pantallas dibujadas y un reloj simulado (400 ms por lectura y 60 por traducción). Compara versiones.
- **Servidor:** los modelos reales en un procesador de servidor. Compara configuraciones entre sí. No son tiempos ni grados de la consola.
- **Emulador:** que se instala, arranca y no se cierra.

## 1. Qué se consigue y qué falta comprobar
| Objetivo | Resultado | Falta en la consola |
|---|---|---|
| Buscar texto gastando menos | Adaptativo: 54 % menos que Preciso (servidor) | Temperatura, batería y FPS |
| Lectura entera de 10 renglones | De 2.441 a unos 1.470 ms de procesador, cerca de un 40 % menos (servidor) | El tiempo real |
| 25 % menos de trabajo de OCR | Un 5 % menos de lecturas en el recorrido simulado; con el lector nuevo, estimado en torno a un 35 % | Confirmarlo con el tiempo acumulado de Diagnóstico |
| Primera traducción en 915 ms o menos, p95 menor de 2 s | Igual que la 0.4.7 en simulación, con la misma duración de lectura | Medianas y p95 de Diagnóstico |
| Menú conocido, casi inmediato | 250 ms y 0 lecturas, igual | Sí |
| Sin perder acierto | Igual en pantallas normales; cerca de un punto menos en letra diminuta | Con juegos reales |
| Sin traducciones flotando | 0 ms fuera de sitio en todas las simulaciones | Sí |
| 10–15 °C más, como máximo | **Sin dato** | Sí |

## 2. Qué gastaba y qué se cambió
| Etapa | Qué se encontró | Cambio |
|---|---|---|
| Buscar texto | Lo más caro de una lectura entera: dos tercios del procesador | Búsqueda a dos tercios y repaso solo de lo diminuto |
| Reconocer | Va con los renglones | Solo los de la zona que cambió |
| Preparar la imagen | 32 MB nuevos en cada lectura | Se reutilizan; la conversión de color va por tabla |
| Lectura parcial | Límite fijo del 55 % | Coste calculado y corregido con lo que tarda el aparato |
| Texto cortado por el borde | Obligaba a leer la pantalla entera | Se completa solo ese renglón |
| Repaso periódico | Una lectura entera cada 50 miradas sin cambios | Retirado: solo se compara |
| Glosario | Se preparaba en cada lectura | Se guarda preparado hasta que cambia algo |
| Reconocer lo que ya no está | No se comprobaba hasta tener la traducción | Se comprueba también entre buscar y reconocer |
| Comparar, dibujar, traducir | 9, 14 y 102 ms de mediana en la consola (0.4.7) | Sin cambios: no son el problema |
| Fotogramas de Android | Se avisan, no se copian ni se analizan | Sin cambio seguro posible (D-089) |

## 3. El lector Adaptativo
Acierto medido con los modelos reales, en porcentaje de letras:

| Pantallas | Preciso | Adaptativo |
|---|---|---|
| 15 de juego inventadas | 98,42 | 98,45 |
| 41 de la batería de compatibilidad | 83,79 | 83,70 |
| 24 de letra diminuta (11–14 px) | 98,43 | 97,5–97,7 |
| La peor de todas: japonés de 11 px | 100 | 83 |

- La batería de compatibilidad puntúa bajo en los dos porque incluye dibujos y letras imposibles a propósito.
- El Adaptativo de la 0.4.7 buscaba a la mitad del tamaño y perdía renglones diminutos enteros, sin dejar ninguna señal que permitiera repetir. A dos tercios no se perdió ninguno en estas pruebas.
- También podía costar un 25 % más que Preciso, porque repetía la pantalla entera. Ahora el peor caso medido es la mitad.
- Si más del 40 % de la pantalla es letra diminuta, las diez lecturas siguientes de ese tamaño van directas a tamaño completo.
- Texto vertical, retro, estilizado o de poco contraste: no hay una regla para cada uno. Lo que la búsqueda ve pero no da por bueno se repasa a tamaño completo.

**Por eso pasa a ser el automático en inglés y japonés.** Quien eligió un lector lo conserva. Rápido no se tocó.

## 4. Hilos
Servidor, en milisegundos de reloj / de procesador:

| Hilos | Buscar en Preciso | Buscar en Adaptativo, sin repasos | Reconocer 10 renglones |
|---|---|---|---|
| 1 | 1.200 / 1.364 | 486 / 609 | 531 / 532 |
| 2 | 779 / 1.535 | 325 / 685 | 348 / 680 |
| 3 | 598 / 1.568 | **251 / 706** | **261 / 725** |
| 4 | 511 / 1.618 | 223 / 740 | 217 / 823 |

Adaptativo usa tres: gasta menos que con cuatro y deja un núcleo libre. No se cambian sobre la marcha, porque obligaría a recargar el modelo o a tener dos copias.
«Comparar motores» prueba 4, 3 y 2 hilos en la consola.

## 5. Simulación, 0.4.7 y 0.4.8
| Situación | 0.4.7 | 0.4.8 |
|---|---|---|
| Recorrido de inventario (44 cambios a siete ritmos) | 34 lecturas; trabajo de 14,6 pantallas | 31; 13,8 |
| – Bajar por la lista cada 400 ms | 6 lecturas; tras parar, 2.500 ms | 5; 550 ms |
| – Cambiar de pestaña cada 300 ms | 2 lecturas | 1 |
| – Cambios cada 600 ms o más | una lectura por cambio | igual |
| Cinco menús seguidos, a cinco ritmos | 17 lecturas; 550–950 ms | 16; 550–950 ms |
| Cuatro menús en un segundo | 2 lecturas; 1.600 ms | 1; 1.750 ms |
| Menú nuevo | 750 ms | 750 ms |
| Solo cambia la descripción | 700–1.300 ms | 700–1.400 ms |
| Menú ya conocido | 250 ms, 0 lecturas | 250 ms, 0 lecturas |
| 14 diálogos letra a letra | media 1.109 ms | media 1.109 ms |
| Subtítulos automáticos (cuatro) | 800–1.650 ms | 800–1.650 ms |
| Tres minutos quieta | 0 lecturas | 0 lecturas |
| Un minuto con fondo animado | 18 lecturas | 18 lecturas |
| Menú nuevo con fotos sueltas | 1.150 ms | 1.250 ms |

El ahorro del lector no sale aquí: la simulación cobra lo mismo por los dos.

## 6. Glosario y vocabulario
Filtrar una pantalla de 24 textos, en el servidor:

| Entradas | 0.4.7 | 0.4.8 |
|---|---|---|
| 31 | 2,5 ms | 1,5 ms |
| 300 | 12,4 ms | 1,1 ms |
| 2.000 | 84 ms | 2,1 ms |

- Se vuelve a preparar cuando cambia su texto. Editarlo vale desde la lectura siguiente.
- Posesivos: `'s`, `s'`, la comilla tipográfica y la «s» leída sin comilla. Solo en nombres de objetos, nunca dentro de una frase, y un nombre protegido manda.
- Unos 100 nombres y 200 etiquetas más. Ningún modelo nuevo.

## 7. Calor
Con el aviso «moderado» de Android se espacian a 4 s las lecturas de escenas que no paran. Con «grave» o más se pasa al ritmo de ahorro. Baja un nivel cada 30 s. No hay ninguna temperatura fija en el código, ni se tocan ventilador, frecuencias o protecciones.
En la prueba de la 0.4.7 Android marcó siempre «normal» con 69–74 °C en el monitor. Si vuelve a pasar, esta parte no actuará: el ahorro tiene que venir de trabajar menos.

## 8. Diagnóstico y avisos
- Se conserva el primer motivo de parada; lo que se cierra después sale aparte. La sesión nueva empieza de cero.
- Si la captura se cierra desde Android: «La captura se ha cerrado desde Android. Pulsa Iniciar para continuar», sin rojo y fuera de la lista de errores. Un fallo real al abrirla sigue siendo un error.
- Nuevo: tiempo acumulado de OCR, traducción y filtros con su porcentaje, procesador usado, lecturas enteras con motivo, paso de parcial a entera, renglones completados, búsquedas rápidas y precisas, zonas repasadas, y lecturas dejadas antes o después de reconocer.
- El porcentaje de procesador es trabajo, no temperatura.

## 9. Revisión de estabilidad
- Encontrado y corregido: el final de una frase escrita letra a letra podía quedarse sin leer si la pantalla se paraba justo después de una lectura.
- Encontrado en el emulador y corregido antes de entregar: con fotos sueltas y algo que no para de moverse, cada mirada preparaba una lectura en balde. No repetía el OCR.
- La memoria no crece en 100 menús simulados (de 92,6 a 93,0 MB). La consola necesita una prueba larga.
- El inventario de permisos no cambia.

## 10. Pruebas pedidas
| Situación | Dónde |
|---|---|
| Navegación rápida, cambios seguidos, una o varias zonas, diálogos, novelas visuales, animaciones, menús conocidos, arranque y parada, regiones, sesión larga | Simulación (`TransitionTest`) |
| Cambios por encima y por debajo del 55 %, texto cortado | `ReadMemoryTest` |
| Letra diminuta en inglés y japonés, retro, estilizada, poco contraste | Servidor, con los modelos reales |
| Glosario cambiado | `TextFilterTest`, `GroupTranslatorTest` |
| Primer motivo de parada, cierre desde Android | `DiagnosticsTest` |
| Ajustes y modelos tras actualizar, uso sin Internet | Emulador (apartado siguiente) y consola |

- **Automáticas:** 1.552, 0 fallos, 1 omitida.
- **Emulador:** una compilación de prueba (x86_64) se instaló sobre la 0.4.7 y conservó idénticos los ajustes y los archivos de modelos. Con el lector Adaptativo real completó una lectura, no la repitió con la pantalla quieta y se detuvo sin dejar captura. El cierre de la captura y los diálogos no se probaron ahí. **Sin juego ni traducción en pantalla**, y sus tiempos no valen: el procesador es simulado.
- **AYN Thor:** ninguna.

## 11. Límites
- Abandonar una lectura antes de reconocer solo funciona en pantalla completa, que es el modo de la AYN Thor.
- Cambiar de menú entero cada 500 ms o más sigue leyendo cada uno: a ese ritmo puede que se quiera leer.
- Firma, identificador, traspaso y secretos: sin cambios.

## 12. Entrega
[Pre-release v0.4.8](https://github.com/Ragnarok1771/Traductor-para-Repisa/releases/tag/v0.4.8), `Traductor-0.4.8-arm64.apk`, 70.057.717 bytes, SHA-256 `ce5b3d67e4e9d75a50c4f834f524b3a1dde7750956b17b3537693b9f11177561`, confirmación `10c6c62`, [compilación](https://github.com/Ragnarok1771/Traductor-para-Repisa/actions/runs/52429193348).
Firma permanente y traspaso comprobados después de descargarlo. 16.384 bytes más que la 0.4.7. Mismos permisos.
