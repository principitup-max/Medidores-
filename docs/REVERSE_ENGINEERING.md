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

En `STARRead`, el programa construye una trama binaria y luego la convierte a hexadecimal ASCII continuo (minúsculas, sin espacios) para transmitirla por el puerto serial. El receptor STAR procesa la respuesta como datos binarios. Por eso la capa USB de la APK ahora convierte TX a hexadecimal ASCII y deja RX binario. La APK ya envía consultas STAR/STAR34 directas, captura RX, extrae tramas completas y prueba el formato de respuesta reconstruido.

## Estructura reconstruida de STARRead

La tabla `STAR` contiene 148 registros y `STAR34` contiene 154. Para la lectura básica se extrajeron los registros de energía activa (`99.3.0`), reactiva (`3.8.0`), demanda (`1.6.0`) y variables por fase. STAR dispone de fases A/B; STAR34 añade fase C (`72.7.0` y `71.7.0`).\n\nLa rutina inicializa estos campos:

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
4. Comparar los valores extraídos por el parser con la pantalla del programa de PC y validar checksum/formatos con el JN106 físico antes de declarar STAR compatible.

La APK tiene ahora un modo de diagnóstico STAR/STAR34 que envía las consultas primarias y puede mostrar valores si la respuesta coincide con el formato reconstruido. La lectura todavía requiere validación física y comparación con el programa de PC; no se declara certificada.


## Inventario de familias y tablas Access

La tabla de sistema `MSysObjects` permitió localizar tablas de fabricantes/modelos en `database.mdb`, entre ellas:

- `XILE`
- `JNM`, `JNM34`, `JNMCNEL105BR`, `JNMCNEL109F`, `JNMCNEL149A`, `JNMCNELCORP`, `JNMCNELEOR`
- `SANXING`
- `STAR`, `STAR34`
- `SUNRISE`
- `TRJ`
- `WASION`, `WASION34`

El PDB también conserva rutinas específicas como `JNMRead`, `JNMLoadProfile`, `SUNRISERead`, `SUNRISEEventAndLoadProfile`, `TRJRead`, `TRJ_list_Rcv`, `XLEPassword` y `XLELoadProfile`. La existencia de una tabla o rutina no significa que su protocolo ya esté implementado en Android. Las familias adicionales se están inventariando y deben portarse una por una con sus registros y respuestas reales.

## Detección automática

La aplicación de PC contiene selección explícita del fabricante mediante `setMeterBrand`. No se encontró evidencia suficiente para afirmar que el ejecutable implemente un modo universal de autodetección STAR. La APK conserva AUTO como opción de importación, pero la autodetección entre protocolos debe implementarse mediante pruebas controladas y respuestas verificables, no por el nombre del medidor.
