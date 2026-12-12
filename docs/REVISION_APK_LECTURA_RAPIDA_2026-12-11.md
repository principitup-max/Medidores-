# Revisión de APK — lectura rápida

## Correcciones aplicadas

- La lectura individual y la lectura por lote ahora utilizan `ObisCatalog.quickReadSelection`; antes se inicializaba la pantalla con lectura rápida, pero las sesiones volvían a tomar `defaultXileSelection`.
- La dirección STAR acepta identificadores numéricos de 10 a 12 dígitos. Los de 10 dígitos se completan con ceros a la izquierda hasta formar los seis bytes de dirección. Para el ID capturado `2401701557`, la dirección resultante es `57 15 70 01 24 00`.
- Las pruebas de identificación JN109 se alinearon con la captura real `/JNM6 JN109CV1.04` y `/JNM6 JN109CV1.05`, que se clasifican como JIANAN/JNZN.
- JIANAN queda bloqueado antes de abrir el puerto mientras no exista un perfil de lectura JIANAN conectado; no se debe enviar una consulta NINGBO por suposición.

## Estado real por familia

| Familia | Estado en APK |
|---|---|
| NINGBO | Perfil IEC y registro 1.8.0 integrados. |
| JIANAN / JN109 | Selección y clasificación identificadas; falta conectar perfil/registro de energía activo confirmado. |
| STAR | Solicitud binaria y parser presentes; falta validación física de la lectura y comparación del valor. Se corrigió la dirección de 10 dígitos. |
| SANXING | Clasificación presente; lectura P0/P2/R3 todavía no está implementada. El módulo DLMS continúa como placeholder. |
| WEISHENG | Captura inicial de selección y tráfico propia documentada; falta integrar fabricante, secuencia de lectura y parser de energía. |

## Validación CI

La ejecución anterior de GitHub Actions compiló Kotlin, pero falló en tres pruebas unitarias. Se corrigieron las expectativas obsoletas de JN109 y el bloqueo preventivo de JIANAN. Una ejecución completa posterior debe terminar correctamente en pruebas, ensamblado y carga del APK antes de entregar el artefacto.

## Conclusión

La APK todavía no debe anunciarse como compatible con las cinco familias. La lectura rápida quedó conectada en las rutas individual y por lote, pero cada familia requiere que su protocolo específico entregue el valor de energía activa total y que ese valor se contraste con el programa NBJN original y el medidor físico.
