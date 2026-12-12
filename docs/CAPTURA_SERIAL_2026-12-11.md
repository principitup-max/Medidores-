# Captura serial multimarca — 2026-12-11

## Condiciones

- Puente serial: COM8 ↔ COM4.
- Parámetros: 19200 baudios, 8N1.
- La captura corresponde a tráfico del programa de PC hacia el JN106 y respuestas del medidor.
- Los bloques consecutivos del log pueden ser fragmentos de una misma trama; no deben interpretarse como mensajes completos sin reensamblado.

## Identificaciones observadas

| Familia | Identificador enviado/observado | Respuesta de modelo |
|---|---|---|
| Weisheng | 20222086418 (la búsqueda también probó variantes del sufijo) | No se recibió una línea IEC de modelo en este fragmento |
| Jianan / JNZN | 20222091838 | `/JNM6 JN109CV1.04` |
| Jianan / JNZN | 20230381309 | `/JNM6 JN109CV1.05` |
| Star | 2401701557 | Tráfico binario STAR; la captura no muestra una respuesta de identificación IEC |
| Sanxing | 20230036841 | `/AUX7N23U93 N02.Y1.J0` |

## Secuencias comprobadas en la captura

### Weisheng

El software envía los comandos de texto:

- `at+manufacturer=weisheng_2022208641\r\n`
- `at+manufacturer=weisheng__20222086418\r\n`
- `at+manufacturer=weisheng\r\n`

El equipo responde `at+manufacturer=ok`. Después aparece una consulta binaria que contiene el identificador `020222086418`, seguida por respuestas con prefijo `64 08 22 02 02` y campos que incluyen `P0` y `R1`. Esta secuencia es evidencia de un flujo Weisheng propio; no se debe enviar como si fuera una lectura IEC R1 genérica. El protocolo de lectura y el formato de sus respuestas siguen pendientes de decodificación.

### Jianan / JNZN (familia JNM)

La captura confirma el comando de selección `at+manufacturer=JNZN\r\n`, aceptado con `at+manufacturer=ok`. Luego se envían identificaciones IEC:

- `/?20222091838!\r\n` → `/JNM6 JN109CV1.04`
- `/?20230381309!\r\n` → `/JNM6 JN109CV1.05`

Después se observa `R1 15.8.ff.0()` y respuesta con bloque delimitado por STX/ETX. Esto permite asociar la selección JNZN con la familia JNM y las dos revisiones de firmware. La APK reutiliza la familia de protocolo NINGBO/JNM donde corresponda; no debe clasificar 0x15 aislado como fabricante.

**Cambio aplicado:** `ManufacturerCommand` ahora traduce los alias `JN` y `JIANAN` al nombre de fabricante efectivamente observado, `JNZN`. `forBrand(JIANAN)` también usa `JNZN`. Se añadieron aserciones para ambos alias.

### Star

La selección observada es `at+manufacturer=star\r\n`. El tráfico posterior usa tramas binarias con cabecera `57 15 70 01 24 00 68 1F`; se reciben fragmentos con los mismos campos de cabecera y datos codificados. Esta evidencia confirma que Star requiere su protocolo binario dedicado y reensamblado de respuestas. No se debe tratar el contenido fragmentado como texto ni como una respuesta IEC 62056-21.

### Sanxing

La selección observada es `at+manufacturer=SANXING\r\n`, seguida de identificación:

- `/?20230036841!\r\n` → `/AUX7N23U93 N02.Y1.J0`

A continuación se observan comandos `061`, `P0`, `P2` y `R3`, con respuestas de control `0x7F` y bloques de datos que contienen registros codificados en hexadecimal ASCII. Esto confirma un flujo Sanxing dedicado. La secuencia de consulta está capturada, pero aún falta validar el significado de cada campo, escalas, orden de bytes y checksum antes de presentar valores en la APK.

## Estado de integración

- **Jianan/JNZN:** selección de fabricante corregida a partir de la captura; identificación de modelos JN109CV1.04 y JN109CV1.05 documentada. La clasificación por respuesta `/JNM` permanece en la familia NINGBO/JNM existente.
- **Weisheng:** fabricante y flujo inicial reconocidos en la evidencia; no habilitar lectura hasta implementar y probar su parser y secuencia completa.
- **Sanxing:** respuesta `/AUX` ya se reconoce como SANXING en el clasificador; no habilitar lecturas hasta implementar y probar el parser de `P0/P2/R3`.
- **Star:** conservar el protocolo binario existente; esta captura sirve para comparar TX/RX, pero no basta para certificar la decodificación de todos los registros.
- **Seguridad:** no se modifican funciones de escritura, reset ni comandos que alteren parámetros del medidor.

## Próximas pruebas necesarias

1. Guardar capturas completas sin perder bytes ni fragmentos, idealmente con límites temporales TX/RX y el medidor físico identificado.
2. Comparar cada valor decodificado con la pantalla del NBJN de PC para el mismo medidor.
3. Validar checksum, escalas y unidades antes de habilitar valores en pantalla.
4. Mantener separados los perfiles Weisheng, Sanxing, Star y JNZN/JNM; no asumir que compartir transporte implica compartir protocolo.
