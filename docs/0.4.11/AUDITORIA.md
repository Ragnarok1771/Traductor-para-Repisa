# Auditoría final de Traductor 0.4.11

Revisión del código completo de la app, con pruebas automáticas, análisis estático de Android (lint) y emulador. **No sustituye a la prueba en la AYN Thor.** «Demostrado» quiere decir que se reprodujo o que el código no deja duda; «hipótesis», que encaja pero falta verlo.

## Corregido en esta versión
| Gravedad | Hallazgo | Estado |
|---|---|---|
| **Alta** | Una traducción vieja podía quedarse hasta 96 s cuando no se podía comprobar, y una sola retirada equivocada contaba varias veces | Demostrado y corregido |
| **Alta, solo Android 10 y 11** | Al pulsar un botón se llamaba a una función que no existe antes de Android 12. Podía cerrar la app. **La AYN Thor no está afectada** | Lo señala lint y el código lo confirma. No se probó en un Android 10 |
| Media | Se quitaban traducciones de nombres pequeños sobre paisaje en movimiento sin que el texto se fuera | Demostrado en simulación. Baja del 30 % al 14 % en el caso difícil |
| Media | Pausar o cambiar de idioma o de pantalla perdía las medidas de la sesión | Demostrado y corregido |
| Media | Sin red, descargar ML Kit desde Ajustes se quedaba en «Descargando», sin poder cancelar y bloqueando las demás descargas hasta que volviera la red | Visto en el emulador. Ahora dice «No hay conexión a Internet» |
| Media | Dos sesiones en el mismo minuto podían mezclar memoria y tiempos | Demostrado y corregido |
| Media | Las imágenes por segundo de Diagnóstico parecían los FPS del juego, y de ahí salió una conclusión falsa | Corregido en la app y en los documentos |
| Baja | La app permitía tráfico sin cifrar para servidores propios, una función que ya no existe. Ninguna petición lo usaba | Cerrado, y borrado su código |
| Baja | Cancelar el permiso de captura dejaba una sesión vacía sin cerrar | Corregido |
| Baja | 26 recursos sin uso de PlayTranslate | Borrados. No ocupaban en el APK: ya se descartaban al compilar |
| Baja | «Dash» salía «Sal» | Corregido, con otras etiquetas corrientes |

## Abierto
| Gravedad | Hallazgo | Por qué sigue abierto |
|---|---|---|
| **Media** | Abrir Traductor antes que el juego podía bajar los FPS | **Hipótesis.** La causa no está demostrada. En tu prueba de la 0.4.10 jugaste bien a 30 FPS. Solo la consola puede confirmarlo |
| Baja | El código de los dos motores nativos se baja de los repositorios de PlayTranslate | **Resuelto en lo principal tras la entrega:** hay copias privadas idénticas, `traductor-mnn` y `traductor-slimt`. Cinco proyectos que usa slimt, de Google, Mozilla y otros, y los dos de OpenCL se siguen bajando de sus autores |
| Media | Los modelos se descargan de servidores de otros (GitHub, Hugging Face, Google) | Demostrado. Hoy responden 163 de 163. Lo ya descargado sigue funcionando sin red |
| Baja | Rótulos del mundo que pasan de largo sin parar pueden no traducirse | Límite conocido: leerlos todos costaría mucho más |
| Baja | Un cambio de un solo carácter bajo un cuadro puede no notarse en una mirada | Lo corrige la lectura siguiente |
| Baja | Meiki y MangaOCR no tienen medidas de consumo en la consola | No son los automáticos |
| Baja | «Kurken» se lee o se traduce mal a veces | Falta la imagen exacta. No se ha puesto un arreglo a medida |
| Baja | Hay versiones más nuevas de algunas bibliotecas | Ninguna corrige un fallo que se haya visto aquí. Cambiarlas al cierre es más riesgo que beneficio |

## Por áreas
| Área | Cómo se revisó | Resultado |
|---|---|---|
| Estabilidad | Batería completa, lint, fallos simulados en la lectura | Un defecto, en Android 10 y 11. Corregido |
| Captura y ventanas | Código y pruebas de sesión: iniciar, parar, permiso revocado, pantalla apagada | `stopCaptureSession` sigue siendo la única salida. Sin notificación no hay captura |
| Lectura | Pruebas con los lectores reales en emulador | Ver el informe técnico |
| Traducción sin conexión | Pruebas, y Bergamot o ML Kit reales en emulador | Sin cambios de motor |
| Rendimiento | 20 escenas simuladas contra la 0.4.10 | Igual |
| Memoria y código nativo | Código y emulador con modelos reales | Sin fugas encontradas. **Una sesión larga de verdad solo se ve en la consola** |
| Regiones y exclusiones, perfiles | Batería | Sin defectos |
| Historial y glosario | Código y batería | El historial se actualiza sin borrar lo anterior y tiene tope |
| Descargas | Código, emulador sin red, batería y comprobación real de las 163 direcciones | Un defecto, corregido. Las que no son de ML Kit se reanudan y comprueban huella y espacio |
| Idioma automático | Batería | Sin defectos |
| Doble pantalla y mando | Código y batería | **Sin probar en doble pantalla real en esta versión** |
| Permisos y privacidad | Manifiesto y todas las salidas a la red | Los mismos siete permisos. Solo salen descargas y, si se activa, el texto para el traductor en línea. Nunca imágenes. Las estadísticas de ML Kit siguen cortadas |
| Dependencias y código muerto | Lint y búsqueda en todo el código | Retirado lo anterior. Ninguna dependencia nueva |
| Compilación y firma | GitHub Actions, que parte de una máquina vacía y del repositorio público, con los mismos pasos que `BUILD.md` | Compila, pasa la batería, firma y comprueba la firma y el traspaso. No hace falta nada que solo esté en el equipo de desarrollo, salvo los dos secretos de la firma |
| Repisa | [DESACOPLE.md](DESACOPLE.md) | Preparado, sin empezar |

**Lo que queda en lint:** cinco avisos marcados como error que no lo son (un texto con contorno que no usa la versión de compatibilidad, y cuatro funciones del envoltorio de ventanas que nadie llama) más avisos de estilo y de versiones.

## Conclusión
**No queda ningún defecto grave conocido.** La 0.4.11 puede ser la versión final de Traductor si la prueba en la consola sale bien.

Lo que decide esa prueba: el rendimiento abriendo Traductor antes que el juego, los nombres que parpadean y la memoria tras una partida real. Publicarla como definitiva requiere la aprobación expresa del propietario.
