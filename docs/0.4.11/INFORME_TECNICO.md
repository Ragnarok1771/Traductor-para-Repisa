# Informe técnico de la 0.4.11

Última versión prevista de desarrollo ordinario. Parte de la 0.4.10, que funciona bien en la consola, y cambia lo mínimo.
**Nada de la 0.4.11 se ha medido en la AYN Thor.** Hay cuatro clases de datos y no se mezclan:
- **AYN Thor:** solo los de tu sesión de 5:24 con la 0.4.10.
- **Simulación:** el código real con escenas dibujadas y un reloj simulado.
- **Emulador:** la app en Android simulado, sin juego. Sus tiempos no valen.
- **Servidor:** compilación y pruebas automáticas.

## 1. Traducciones que se quitan y vuelven
### Qué pasaba
Una traducción quitada sin motivo queda anotada para tratar ese texto con más calma. La anotación tenía dos errores, **reproducidos con el código de la 0.4.10**:

| Caso reproducido | 0.4.10 | 0.4.11 |
|---|---|---|
| Una sola retirada equivocada y dos lecturas | Ya no se quitaba en el acto: contaba una vez por lectura | Cuenta una vez, se lea lo que se lea |
| Espera máxima de una traducción que no se puede comprobar | **96 segundos** | **12 segundos** |
| El mismo objeto, menú o frase otra vez | Se trataba como una retirada equivocada | No penaliza: se miró, no estaba, y volvió |

### Cómo se juzga ahora
- Cada retirada se juzga una sola vez, en la primera lectura que mira ese sitio.
- Si el texto seguía ahí y no pasaron 3 segundos, sobraba quitarla. Se trata con calma desde entonces.
- Si se miró y no estaba, se había ido. Que vuelva después es otra aparición.
- Si la lectura no miró ese sitio, no se decide nada.
- Si las letras se van, la traducción se quita enseguida como antes: 500 ms como mucho si ya hubo una falsa alarma.

### Por qué se quitaban sin motivo
Se buscó la causa con letras de 18 a 26 px sobre un paisaje en movimiento. Un nombre pequeño deja pocos puntos visibles por los agujeros del cuadro, menos de los que se exigían para reconocerlo. Entonces mandaba el paisaje, que sí cambia. Se baja el mínimo de 40 a 20 puntos y se vigilan trozos más pequeños del texto:

| Por cada mirada, en simulación (960 casos por fila) | 0.4.10 | 0.4.11 |
|---|---|---|
| El texto sigue y se quita su traducción | 30 % | **14 %** |
| El texto se fue y la traducción se queda | 0 % | 0 % |
| Cambia un solo carácter y no se nota en esa mirada | 39 % | **34 %** |

Es la situación difícil a propósito, no una media de partida. Con cuadros del tamaño del texto o letras más grandes casi no pasaba, tampoco antes. Lo que no se nota en una mirada lo corrige la lectura siguiente.

### Las 331 retiradas de tu sesión
Volvieron iguales 71, un 21 %. **No se puede saber cuántas eran de más y cuántas eran el mismo texto otra vez**: la 0.4.10 no lo distinguía y no guarda textos. El 21 % es, por tanto, el máximo. Diagnóstico da ahora los dos números por separado.

## 2. Imágenes por segundo
La línea pasa a decir: **«Imágenes por segundo recibidas de Android: N durante la lectura · N el resto de la sesión. No son los FPS del juego.»**

Con la 0.4.10 concluí que, al salir 37,6 en los dos casos, leer no le quitaba FPS al juego. **Esa conclusión no era válida** y queda retirada. Se corrigieron los documentos de la 0.4.10.

El orden de apertura sigue **sin confirmar**. No se han añadido permisos ni formas de medir los FPS de otra app.

## 3. Diagnóstico de cada sesión
| Situación | 0.4.10 | 0.4.11 |
|---|---|---|
| Pausar, cambiar de idioma o de pantalla | Empezaba otra sesión y la anterior se perdía | Se cierra y se guarda con su motivo |
| Iniciar, detener, iniciar y detener en un minuto | La memoria de la primera podía mezclarse con la segunda | Cada una la suya. Si empezó otra, dice «sin medir, empezó otra sesión antes» |
| Dos sesiones en el mismo instante | Podían compartir nombre | Identificador único |
| Detener llega por dos sitios | Podía escribirse dos veces | Una |
| Cancelar el permiso de captura | Una sesión vacía sin cerrar | Se cierra como «no se dio el permiso» y no se guarda |
| Trabajo que acaba tarde | Podía sumarse a la siguiente | Se descarta |
| Borrar una sesión mientras se espera su memoria | Podía reaparecer | No vuelve |

Al detener se hace una copia completa en ese momento. Lo que venga después no la toca, salvo la línea de memoria. Se guardan las cinco últimas.

## 4. Rendimiento frente a la 0.4.10
### Tu sesión con la 0.4.10 y los objetivos
| | 0.4.9 | 0.4.10 | Objetivo | 0.4.11 |
|---|---|---|---|---|
| Primera traducción, mediana | 415 ms | 653 ms | 500–650 | Sin medir |
| Primera traducción, p95 | 1.143 ms | 1.425 ms | < 1.500 | Sin medir |
| OCR | 22 % | 18 % | ≤ 18 % | Sin medir |
| Procesador, de un núcleo | 74 % | 65 % | ≈ 60 % | Sin medir |
| Lecturas enteras por minuto | 15,3 | 13,3 | ≈ 10 | Sin medir |
| Traducciones tardías por minuto | — | 29 | < 30 | Sin medir |

### Mismas 20 escenas, en la forma de captura de tu consola
| Simulación | 0.4.10 | 0.4.11 |
|---|---|---|
| Lecturas (enteras) | 281 (105) | 280 (105) |
| Trabajo, en pantallas enteras | 96,5 | 96,1 |
| En verse, mediana | 700 ms | 700 ms |
| En verse, p95 | 5.100 ms | 4.800 ms |
| Parpadeos | 84 | 88 |
| Textos perdidos | 0 | 0 |

**Es lo mismo.** La simulación usa letras grandes, así que casi no ve la mejora del apartado 1. Solo cambian dos escenas: con luz que cambia se lee menos (14 → 8) y en un mundo lleno de rótulos algo más (36 → 41). El p95 incluye rótulos que pasan de largo. Sin las tres escenas que los tienen, mediana 750 ms y p95 1.550 ms, igual que antes.

### Lo que se probó para recuperar velocidad y no entra
| Prueba | Ganó | Costó | Decisión |
|---|---|---|---|
| Leer enseguida lo que queda destapado al quitar una traducción | Un 9 % menos de lecturas enteras | Un 12 % más de lecturas. La mediana no baja | Fuera |
| Esperar dos miradas en lugar de cuatro a que una pantalla acabe de asentarse | p95 de 1.550 a 1.350 ms | La mediana no baja. Un 2 % más de trabajo y dejó de traducir hasta tres rótulos en una escena | Fuera |
| Confirmar cada retirada con una segunda mirada | Casi nada: el paisaje sigue ahí en la segunda | Un texto viejo más tiempo en pantalla | Fuera |
| Permitir dos falsas alarmas antes de ir con calma | Nada medible | Un parpadeo más por texto | Fuera |

**Las comprobaciones pendientes (108) y las lecturas sin texto (120)** de tu sesión vienen en buena parte de traducciones quitadas: cada una obliga a mirar otra vez ese sitio. Quitar menos de más debería bajarlas. Es lo que se espera, no lo que se ha medido.

La velocidad de la 0.4.9 al entrar en una pantalla no se recupera. Ya estás a 3 ms del objetivo y todo lo probado pedía algo a cambio.

## 5. Memoria y recursos
Con los modelos reales en el emulador. **Ni los tiempos ni los MB son los de la consola**: lo que cuenta es que no crezca y que se suelte.

| Qué se hizo | Memoria |
|---|---|
| Recién abierta, sin nada cargado | 53 MB |
| Seis sesiones seguidas, con Bergamot en inglés y en japonés a la vez | 383, 389, 386, 390, 391 y 390 MB |
| Un minuto después de la última | 92 MB, ningún modelo cargado |
| Cambiar de lector: Rápido → Adaptativo → ML Kit | 132 → 140 → 89 MB. Nunca dos lectores a la vez |
| Soltar los modelos mientras se lee | La lectura termina bien y se suelta después |

En tres de las seis se paró, se empezó a soltar y se volvió a empezar en ese momento. Funcionó siempre y no quedó nada por duplicado. No baja hasta los 53 MB porque las bibliotecas nativas se quedan cargadas.

**Sin probar:** alternar Bergamot y el *traductor* de ML Kit, porque este emulador no pudo descargarlo. Tampoco una sesión larga con juego ni cerrar la app de golpe: eso solo está revisado en el código.

Al prepararlo apareció otro defecto: sin red, la descarga de ML Kit se quedaba esperando sin poder cancelarse y bloqueaba las demás. Ahora avisa enseguida.

Revisado en el código, sin encontrar fugas: cada lector se cierra en el hilo que lee, cambiar de lector suelta el anterior a los 20 segundos, volver a empezar dentro del minuto cancela la espera, y borrar un modelo espera a que nadie lo use. El APK no crece ni hay dependencias nuevas.

## 6. Vocabulario
«Dash» salía «Sal» porque el motor recibe una palabra suelta sin contexto. Ahora es «Correr», como «Sprint». Se añaden unas 80 etiquetas corrientes de movimiento, acciones, mando, cámara e inventario.
- Solo valen como **etiqueta completa**. «A dash of salt» o «Dash to the exit!» los sigue traduciendo el motor.
- «Roll» y «Mount», que significan varias cosas, solo cambian en una pantalla de controles.
- Tu glosario manda siempre. No hay nada de un juego ni de un personaje concreto.

## 7. Pruebas
- **Batería completa:** 1.611 pruebas, 0 fallos, 1 omitida. Nuevas o reescritas: retiradas, letras pequeñas, sesiones, vocabulario, descargas sin red y botones. Se fueron las de los servidores propios, con su código.
- **Simulación:** las 20 escenas de la 0.4.10, en las dos formas de captura.
- **Emulador:** instalada sobre la 0.4.10, los 34 archivos de la app (ajustes, modelos, historial) son idénticos antes y después, y abre sin fallos. Memoria con modelos reales (apartado 5). Sin juego ni captura. Era una compilación de prueba con otra firma; **la actualización con el APK entregado la harás tú**.
- **Descargas:** 163 de 163 direcciones responden con el tamaño esperado.
- **AYN Thor:** nada todavía.

## 8. Cambios por archivo
| Archivo | Qué |
|---|---|
| `Presence.kt` | Juicio único de cada retirada y tope de 12 s |
| `PinholeCheck.kt` | Mínimo de puntos para reconocer un texto pequeño |
| `LookGate.kt` | Saber si una lectura miró un sitio |
| `PinholeOverlayMode.kt`, `ReconcilerLiveMode.kt` | Pasar lo leído a `Presence` |
| `SessionReport.kt`, `LiveStats.kt`, `CaptureService.kt` | Sesiones separadas y cerradas una sola vez |
| `GameTerms.kt` | Vocabulario |
| `ResourceManager.kt` | Avisar sin red al descargar ML Kit |
| `HotkeyDecision.kt` | Botones en Android 10 y 11 |
| `net/PtHttp.kt`, `network_security_config.xml` | Solo conexiones cifradas |
| `styles.xml` y otros recursos | Fuera lo que nadie usa |

Cada bloque va en su propia confirmación y se puede deshacer por separado.
