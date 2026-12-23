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

- El glosario de fábrica trae ahora el vocabulario fijo de menús (guardar,
  cargar, continuar, sí, no…), justo donde los motores fallan por falta de
  contexto. «¿Quieres ahorrar?» sale ya como «¿Quieres guardar?».
- Si un modelo grande se queda en bucle, la app descarta esa respuesta y usa el
  siguiente motor.
