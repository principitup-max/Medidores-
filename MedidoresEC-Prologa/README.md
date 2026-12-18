# Medidores EC – Prologa

APK compañera independiente. No reemplaza ni modifica Medidores EC principal.

## Datos verificados directamente en el manifiesto del APK Prologa suministrado

- Clase provider: `crc643198726dbacae58b.ZprologaRFProvider`
- Autoridad: `ec.gob.cnel.prologa.rfprovider`
- URI de trabajo identificada: `content://ec.gob.cnel.prologa.rfprovider/zprologarf`
- Permiso de lectura: `ec.gob.cnel.prologa.READ_PERMISSION`
- Permiso de escritura: `ec.gob.cnel.prologa.WRITE_PERMISSION`
- Provider declarado como exportado, con permisos diferenciados de lectura y escritura.
- En esta primera versión solo se solicita permiso de lectura.

## Primera versión

La pantalla consulta el ContentProvider y muestra nombres de columnas y cantidad de registros. No muestra valores de clientes, no escribe, no borra y no sincroniza datos.

## Identificador propio

`ec.gob.cnel.medidores.prologa`

Se instala junto a la aplicación principal porque utiliza un applicationId distinto.

## Compilación

Desde esta carpeta:

```bash
gradle assembleDebug
```

El APK se genera en `app/build/outputs/apk/debug/app-debug.apk`.

## Pendiente de prueba física

La consulta real depende de que Prologa esté instalada y de cómo su implementación responda a la URI y al cursor en el dispositivo. El manifiesto confirma autoridad y permisos, pero no garantiza que el proveedor entregue filas en todos los estados. No se implementará escritura hasta validar el esquema y el comportamiento del provider.
