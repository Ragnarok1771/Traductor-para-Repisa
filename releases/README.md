# Entregas

Aquí quedan, solo en local, los APK y un `mapping-<versión>-<código>-<id>.txt`
por cada compilación. R8 acorta los nombres del código; ese archivo los devuelve
en un informe de error:

```bash
scripts/retrace.sh error.txt
```

Guarda el mapa junto a cada APK que entregues: sin él, los errores de esa
versión no se pueden leer.
