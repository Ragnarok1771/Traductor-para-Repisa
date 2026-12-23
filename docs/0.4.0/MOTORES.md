# Comparación de motores — 0.4.0

## Cómo se midió

- Los modelos son exactamente los que descarga la app, comprobados por SHA-256.
- Se probaron con la misma petición que usa la app, en un **servidor Linux
  x86_64** con dos hilos, compartido con otras tareas. **No es la AYN Thor.** La
  calidad es comparable; los tiempos solo sirven para comparar motores entre sí.
- Ocho frases en japonés y ocho en inglés, escritas para la prueba. Es una
  muestra pequeña: orienta, no sentencia.

## Traducción

| Motor | Descarga | Tiempo por frase | Memoria | Resultado |
|---|---|---|---|---|
| **Bergamot** | 55 MB (JA→EN) + 37 MB (EN→ES) | 0,02–0,23 s | baja | Muy buena relación. Falla en palabras sueltas de menú |
| **HY-MT2 1.8B** | 1,01 GB | 2,0–9,5 s | 1,5 GB | Natural en general; dos errores claros |
| **Qwen 3.5 2B** | 1,38 GB | 3,0–9,7 s | no medida | Correcto, con palabras inventadas y un bucle |
| **Gemma 4 E2B** | 2,89 GB | 3,9–11,1 s | 2,3 GB | La más fiable de las cuatro |

**Traducción de ML Kit: sin medir.** Google la descarga desde un servidor que la
red de este entorno bloquea. Pasa a la prueba 17 en la Thor.

### Frases en japonés

| Original | Bergamot | HY-MT2 | Qwen 3.5 | Gemma 4 |
|---|---|---|---|---|
| この扉には鍵がかかっている。 | Esta puerta está cerrada. | Esta puerta tiene una llave en ella. ✗ | Esta puerta tiene cerrada con llave. ✗ | La puerta está cerrada con llave. |
| 回復薬を三つ手に入れた！ | ¡Tengo tres pastillas de recuperación! | He conseguido tres medicamentos para la recuperación. | ¡¡¡¡¡¡¡¡… (bucle) ✗ | ¡Consiguí tres pociones de curación! ✗ |
| 村の北にある洞窟には近づかないほうがいい。 | Es mejor mantenerse alejado de la cueva al norte del pueblo. | No deberías acercarte a la cueva que está en el norte del pueblo. | No se recomienda acercarse al túnel al norte de la aldea. | No se acerque a la cueva que está al norte del pueblo. |
| お前、本当に一人で行くつもりなのか？ | ¿De verdad vas a ir solo? | ¿De verdad vas a ir solo? | ¿Estás realmente seguro de que irás solo? | ¿De verdad piensas ir solo/a? |
| セーブしますか？ | ¿Quieres ahorrar? ✗ | ¿Quieres guardar? | ¿Desea guardar? | ¿Guarda? ✗ |

### Frases en inglés

| Original | Bergamot | HY-MT2 | Qwen 3.5 | Gemma 4 |
|---|---|---|---|---|
| I am the last guardian of this forest. | Soy el último guardián de este bosque. | Soy el último guardiero de este bosque. ✗ | Soy el último guardián de este bosque. | Soy el último guardián de este bosque. |
| Tools made with alchemy are dangerous if you misuse them. | Herramientas hechas con alquimia son peligrosas si las haces mal uso. ✗ | Las herramientas creadas con alquimia son peligrosas si se utilizan de manera incorrecta. | Herramientas hechas con alquimia son peligrosas si se maluscan. ✗ | Las herramientas hechas con alquimia son peligrosas si se usan mal. |
| Do you want to save your progress? | ¿Quieres salvar tu progreso? | ¿Quieres guardar tu progreso? | ¿Desea guardar su progreso? | ¿Quieres guardar tu progreso? |

### Qué se cambió por estos resultados

- PaddleOCR es el lector por defecto en japonés, aunque se descargue Meiki.
- El glosario de fábrica trae ahora el vocabulario fijo de menús (guardar,
  cargar, continuar, sí, no…), justo donde los motores fallan por falta de
  contexto. «¿Quieres ahorrar?» sale ya como «¿Quieres guardar?».
- Si un modelo grande se queda en bucle, la app descarta esa respuesta y usa el
  siguiente motor.

## Lectura (OCR)

Se midió solo la etapa de reconocimiento, con los modelos reales y texto
dibujado por ordenador: letra normal y letra pixelada, a 20 y 32 píxeles, sobre
fondo limpio y sobre un caso difícil (fondo con ruido, contorno y baja
resolución ampliada). Se reprodujo en Python la preparación de imagen de la app,
así que puede haber pequeñas diferencias. **Faltan capturas de juegos reales.**

| Motor | Japonés, limpio | Japonés, difícil | Inglés | Tiempo por línea |
|---|---|---|---|---|
| **PaddleOCR** (incluido) | 100 % | 96–100 % | 99–100 % | 37–70 ms |
| **Meiki** (47 MB) | 95–97 % | 59–95 % | no es para inglés | 27–38 ms |
| **ML Kit** (incluido) | 99 % (1 fallo en 8 frases) | no medido | 100 % (8 de 8) | no medible aquí |
| **MangaOCR** (70 MB) | no medido: repasa letra decorativa que otro ya encontró | | | |

ML Kit se probó aparte, dentro de la app en un emulador: ocho frases limpias a
40 píxeles, condiciones más fáciles que las de los otros dos. No son cifras
comparables entre sí.

Meiki falla sobre todo con letra de 20 píxeles y suele añadir un signo al final.
Por eso en japonés el motor por defecto pasa a ser PaddleOCR, que además no hay
que descargar. Meiki sigue disponible: con capturas de tu juego puede ganar.
