# Changelog

## 0.3.0-fase1-3

### Corregido
- Room: se eliminó `fallbackToDestructiveMigration()`. Ya no se borran lecturas ni bitácora al cambiar la base.
- Lecturas y bitácora se persisten en Room (antes sólo quedaban en memoria).
- Lote: fallo en un OBIS ya no aborta todo el medidor; se registra el error y se sigue.
- Escritura: si W1 no verifica, se restaura el respaldo. B0 se envía siempre que sea posible.
- Lectura: reintentos por trama usando `SerialConfig.retries`.
- Identificación: una sola implementación (antes duplicada).
- USB: el prober ahora usa la tabla extendida (antes se construía y no se usaba).
- Servicio en primer plano durante lotes largos.

### Nuevo
- Reset de laboratorio (`runLabReset`), sólo en build `lab` (`gradle assembleLab`).
  Doble candado: `LabPolicy.enabled` y frase `RESET LAB`. Lista blanca: 1.8.0 y 1.6.0*0.
  PENDIENTE: confirmar el comando real de reset en la especificación del fabricante antes de usarlo en un medidor de campo.
- Simulador acepta el reset de laboratorio.
- Tests de sesión con transporte falso (restauración, bloqueos, reset).

### Pendiente
- Enlace con la APK de Lecturas (fuente de datos).
- DL/T645 (STAR) y DLMS (SANXING): sin implementar.
- Verificar en hardware baudios, paridad y marcas JIANAN/SANXING.

## 0.3.0-fase1-3 (adición)
- Descarga: botón "Exportar kWh" en Ruta. Genera medidor;marca;kwh_total;fecha (kWh = registro 1.8.0, sin ceros a la izquierda) y lo envía por la hoja de compartir.
- Pendiente: marcas STAR (DL/T645) y Multimarcas. Requieren su especificación de protocolo; no están implementadas.

## 0.4.0 (desde Multimarcas NBJN AMR V6.4.2)
- Catálogo de registros por marca generado desde meters.mdb: XLE, NINGBO, SUNRISE, WASION, y tabla Reset del fabricante.
- Perfiles por marca (BrandProfiles): kWh total 1.8.0 y ACK de modo C tras identificar, confirmado en la traza Log para XLE y NINGBO.
- Reset de laboratorio limitado a 1.8.0 (Electricity Reset), según la tabla Reset. Pendiente: contraseña de reset (ResetToMeter_Password).
- Pendiente: STAR, SANXING, TRJ y JH. Sin traza en la base, no se pueden implementar.

## 0.4.1
- Reset de laboratorio: campo de contraseña solo en build lab. Solo en memoria, se borra al ejecutar.
- La contraseña todavía NO se envía al medidor: si se escribe, la operación se bloquea hasta confirmar en la traza cómo la pide cada marca.

## 0.4.2
- Incluye gradle-wrapper.jar oficial (Gradle 8.9) y gradlew / gradlew.bat. Antes faltaban y Android Studio no sincronizaba bien.
- CI usa ./gradlew en lugar de gradle del sistema.
- Se quitó local.properties (ruta de SDK de otra PC). Se agregó .gitignore.

## 0.4.3
- Una sola APK. Se eliminó el build type `lab`.
- Modo laboratorio se activa dentro de la app con la frase "ACTIVAR LAB" (Escritura). Solo en memoria, se apaga al cerrar la app.
- El reset de energía (1.8.0) solo funciona con el modo laboratorio activo y la frase "RESET LAB".
- CI compila una sola APK (debug).
