# Ingeniería inversa del lector NBJN AMR

## Evidencia inspeccionada

El paquete original contiene el ejecutable `Sistema AMR Read.exe`, su PDB e ILK, `Config.ini`, `database.mdb` y un archivo RAR interno. El PDB conserva símbolos privados que permiten identificar rutinas concretas del ejecutable.

## Rutinas identificadas en el PDB

- `Cfreeread::setMeterBrand`: configura el fabricante en el equipo NBJN.
- `Cfreeread::STARRead`: construye solicitudes de lectura STAR.
- `Cfreeread::STAR_list_Rcv`: procesa respuestas STAR.
- `Cfreeread::STAR_LoadProfileBlockNum` y `Cfreeread::STAR_LoadProfile`: perfil de carga STAR.
- También aparecen rutinas dedicadas para JNM/NINGBO, SUNRISE, TRJ y XLE, además de funciones de eventos/perfil.

La presencia de estas funciones demuestra que STAR está implementado en el programa de PC. No demuestra por sí sola que una implementación Android esté validada.

## Hallazgos de comunicación JN106

La descompilación de `setMeterBrand` muestra que el programa prepara el comando de texto:

```text
at+manufacturer=<FABRICANTE>\r\n
```

y lo transforma en pares hexadecimales ASCII antes de transmitirlo.

En `STARRead`, el programa construye una trama binaria y luego la convierte a hexadecimal ASCII continuo (minúsculas, sin espacios) para transmitirla por el puerto serial. El receptor STAR procesa la respuesta como datos binarios. Por eso la capa USB de la APK ahora convierte TX a hexadecimal ASCII y deja RX binario.

## Estructura reconstruida de STARRead

La rutina inicializa estos campos:

- Inicio: `68`.
- Dirección del medidor: 12 dígitos, convertidos en pares hexadecimales en orden inverso.
- Secuencia fija: `68 1F`.
- Longitud: tamaño del identificador de datos + `0B`.
- Cabecera fija: `86 87 33 34 85 64 35`.
- Identificador de datos, con `33` sumado a cada byte.
- Cola fija: `5B 5C 36`.
- Primer checksum: XOR de los bytes desde el índice 14, restando `33` a cada byte antes del XOR y sumando `33` al resultado.
- Segundo checksum: suma módulo 256 de todos los bytes anteriores.
- Fin: `16`.

La implementación Android de este constructor está aislada en `protocol/jn106/StarProtocol.kt` y tiene pruebas estructurales.

## Qué falta para habilitar lecturas STAR reales

1. Extraer los identificadores binarios exactos de los registros STAR/STAR34 de `database.mdb`.
2. Portar la selección de registros y la interpretación de respuestas de `STAR_list_Rcv`.
3. Comparar una captura TX/RX de la APK con una lectura equivalente de la aplicación de PC.
4. Validar con el JN106 físico antes de declarar STAR compatible.

Por seguridad, STAR todavía no se habilita como perfil de lectura normal mientras falten el catálogo binario y el parser de respuesta.

## Detección automática

La aplicación de PC contiene selección explícita del fabricante mediante `setMeterBrand`. No se encontró evidencia suficiente para afirmar que el ejecutable implemente un modo universal de autodetección STAR. La APK conserva AUTO como opción de importación, pero la autodetección entre protocolos debe implementarse mediante pruebas controladas y respuestas verificables, no por el nombre del medidor.
