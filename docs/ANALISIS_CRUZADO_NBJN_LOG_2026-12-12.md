# Análisis cruzado del NBJN original y trafico_com.log — 2026-12-12

## Fuentes revisadas

- Archivo original `NBJN AMR  Sistema Read.zip` (30 MB).
- Ejecutable `Sistema AMR Read.exe`, símbolos `.pdb` e intermedio `.ilk`.
- Base Access `database.mdb` (2.4 MB) y archivo RAR interno.
- Registro serial `trafico_com.log` (7,644 líneas; 5,525 RX medidor→PC, 2,002 TX PC→medidor, 96 líneas adicionales con formato alternativo y 21 INFO).
- Código Android actual del repositorio, especialmente `MeterSessionManager`, `StarProtocol`, `StarResponseParser`, `BrandCatalog` y documentación de ingeniería inversa.

La captura tiene sesiones con distintas velocidades/paridades. Los intercambios útiles de JN106 multimarca se observan a 19200 8N1. No se deben mezclar los intentos fallidos de identificación a 300/1200/2400/9600 con la sesión de lectura válida.

## Hallazgos confirmados en el PDB original

El PDB conserva símbolos de rutinas del programa de escritorio, entre ellas:

- `Cfreeread::setMeterBrand`
- `Cfreeread::JNMRead`
- `Cfreeread::STARRead`, `STAR_list_Rcv`, `STAR_LoadProfile`
- `Cfreeread::SUNRISERead`
- `Cfreeread::TRJRead`, `TRJ_list_Rcv`
- `Cfreeread::XLEPassword`

Esto confirma que el original contiene implementaciones específicas por familia; no es un lector IEC genérico para todas las marcas. La base Access debe conservarse como fuente del catálogo de registros, sin inventar equivalencias a partir de nombres comerciales.

## Secuencia Weisheng comprobada

En la sesión a 19200 8N1:

1. El PC envía `at+manufacturer=weisheng_2022208641\r\n`, `at+manufacturer=weisheng__20222086418\r\n` y variantes.
2. El JN106 responde `at+manufacturer=ok` para la selección aceptada.
3. Se consulta el medidor mediante un sobre binario que comienza `64 08 22 02 02`; dentro viaja la identificación IEC `/?020222086418!\r\n`.
4. El medidor responde con identificación de modelo `WSE6DSS333-7V13`.
5. El programa envía `061\r\n` dentro del sobre JN106 y recibe una solicitud de contraseña `P0.(PassWord)`.
6. El programa consulta `R1 99.150.1()`; el medidor devuelve un bloque binario de datos encapsulado.
7. Después se observan consultas `R1` de registros de energía, con el mismo prefijo de sobre `64 08 22 02 02`.

Ejemplo RX literal de la captura:
- Consulta: `R1 1.8.0.103()`
- Respuesta: `1.8.0.103(16257.39*kWh)`

La secuencia evidencia que Weisheng sí usa consultas de tipo R1 dentro de un encapsulado propietario del JN106. No es correcto ejecutar el flujo IEC desnudo de NINGBO ni interpretar el prefijo binario como parte del valor. El parser debe reensamblar fragmentos, quitar el sobre, extraer la respuesta R1 y validar el control de trama antes de publicar el valor.

### Lectura rápida Weisheng

Para la APK de lectura rápida, el registro acumulado activo observado es `1.8.0.103` (ejemplo de la captura: 16257.39 kWh). La captura incluye otros registros por tarifa/fase, pero no deben consultarse en el modo rápido si el requisito es únicamente número de medidor + energía activa total.

El número de medidor observado en la identificación es `20222086418`. La respuesta de identificación y la respuesta de energía deben asociarse a la misma sesión física; no reutilizar identificadores de otras pruebas.

## Secuencia Sanxing comprobada

En la sesión a 19200 8N1:

1. Selección: `at+manufacturer=SANXING\r\n`; respuesta `at+manufacturer=ok`.
2. Identificación IEC: `/?20230036841!\r\n`.
3. Respuesta del medidor: `/AUX7N23U93 N02.Y1.J0`.
4. El programa envía `061\r\n`.
5. Se observa respuesta `P0.(81085579)`.
6. El PC envía `P2.(15770234)`; el medidor contesta ACK `0x7F` y `0x06`.
7. El PC consulta `R3 00070100620100FF02()`.
8. El medidor devuelve bloques largos de caracteres hexadecimales ASCII, con delimitadores STX/ETX y ACKs intermedios. Se observan al menos dos bloques de respuesta R3.

Conclusiones:
- `P0` y `P2` forman parte del intercambio Sanxing y no deben tratarse como lecturas de energía.
- `R3` devuelve un bloque estructurado/hexadecimal; esta captura demuestra el transporte y la existencia del bloque, pero por sí sola no confirma escalas, endianess ni el significado de cada campo.
- No mostrar `81085579` ni `15770234` como número de medidor o lectura sin verificar su semántica en la rutina original y en la base Access.
- Para habilitar lectura rápida se debe localizar en la tabla SANXING el identificador del registro acumulado activo y demostrar su correspondencia con el bloque R3.

## Jianan / JNZN (JN109)

Se confirma:
- `at+manufacturer=JNZN` → `at+manufacturer=ok`.
- `/?20222091838!` → `/JNM6 JN109CV1.04`.
- `/?20230381309!` → `/JNM6 JN109CV1.05`.
- Consulta `R1 15.8.ff.0()`, con respuesta STX/ETX.

La respuesta contiene bloques con formato propio de JNM. No basta con que el clasificador detecte `/JNM6`: el registro de energía que debe usar el modo rápido debe estar asociado a la tabla/modelo correcto de Access y probado contra el display del medidor.

## STAR / STAR34

La selección `at+manufacturer=star` devuelve `ok`. La captura registra solicitudes binarias que comienzan con la dirección de medidor `57 15 70 01 24 00`, correspondiente al identificador decimal `2401701557`, y respuestas binarias fragmentadas. Esto confirma el transporte binario y la necesidad de reensamblar paquetes antes de interpretar el contenido.

Se mantiene la implementación existente de constructor/parser STAR como trabajo en curso. La presencia de respuestas fragmentadas no certifica todavía el valor de energía ni el checksum final; se debe comparar con el original.

## Consecuencias para el código Android

1. Mantener separados los perfiles de protocolo por marca. El comando `AT+manufacturer` solo configura el JN106; no convierte los protocolos en uno solo.
2. Implementar Weisheng como protocolo encapsulado JN106: selección de fabricante, identificación, ACK/contraseña según secuencia observada, consultas R1 dentro del sobre y parser RX reensamblado.
3. Implementar Sanxing por separado: selección, identificación AUX, flujo P0/P2, consulta R3 y parser del bloque hexadecimal. No presentar datos de P0/P2 como lectura.
4. Mantener JN109 bloqueado hasta que su registro de energía rápida esté vinculado a la tabla y parser correctos.
5. Mantener STAR con su constructor/parser dedicado y no declarar compatibilidad hasta validar lectura y checksum con el medidor físico.
6. Modo rápido: mostrar únicamente número de medidor y energía activa acumulada total. No ejecutar lecturas masivas de fases, demanda, perfiles ni eventos en el flujo normal.
7. Ninguna consulta de escritura, reset o cambio de parámetros se añade a estos flujos.

## Estado de evidencia

| Familia | Identificación | Secuencia de lectura | Valor rápido confirmado | Estado APK |
|---|---|---|---|---|
| Weisheng | Modelo WSE6DSS333-7V13 observado | R1 encapsulado confirmado | 1.8.0.103 observado en RX | Falta portar parser y validar con APK |
| Sanxing | AUX7N23U93 N02.Y1.J0 | P0/P2/R3 observados | No confirmado | Falta parser R3 y escala |
| JN109/JNZN | JN109CV1.04 / CV1.05 | R1 15.8.ff.0 observado | No confirmado | Mantener bloqueado hasta mapear registro |
| STAR | ID 2401701557 asociado a trama binaria | Solicitud/respuesta binaria observada | No confirmado | Constructor/parser existente, validar en campo |

