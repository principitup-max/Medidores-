# Medidores EC – Prologa

Aplicación complementaria e independiente para intercambiar información con Prologa mediante su ContentProvider Android.

## Separación del proyecto

- Esta línea de trabajo vive en la rama `medidores-ec-prologa`.
- La aplicación principal **Medidores EC** no se modifica.
- No se alteran protocolos RF, perfiles de marcas, comunicación USB/serial ni la base de datos de la aplicación principal.
- El objetivo es una APK compañera, con identificador de paquete propio, que pueda instalarse junto a la aplicación principal.

## Integración detectada para investigar

En el APK Prologa suministrado se encontró una clase asociada a:

```
ec.gob.cnel.prologa.rfprovider.ZprologaRFProvider
```

La autoridad, rutas, permisos, columnas, operaciones admitidas y comportamiento real del proveedor todavía deben confirmarse leyendo el manifiesto y probando el ContentProvider en un dispositivo con Prologa instalado. No se debe escribir ni modificar información hasta validar el contrato del proveedor y contar con una copia/forma de recuperación.

## Alcance inicial

1. Identificar package name, autoridad, permisos y configuración exportada del provider.
2. Consultar metadatos del provider de forma no destructiva.
3. Mostrar conexión/permiso/errores en una pantalla independiente.
4. Leer registros de prueba sin duplicarlos ni modificar datos.
5. Implementar escritura únicamente después de confirmar esquema, columnas y semántica.
6. Mantener registro de operaciones y permitir desactivar la integración.

## Reglas de seguridad

- No copiar ni abrir directamente la base SQLite privada de Prologa.
- Usar `ContentResolver` y las APIs públicas del provider.
- No solicitar permisos innecesarios.
- No ejecutar escrituras automáticas ni sincronizaciones masivas durante la fase de inspección.
- No incluir datos personales o catastros reales en el repositorio.

## Estado

**Estructura de trabajo inicial.** La integración funcional y el APK aún no están implementados ni compilados. El siguiente paso técnico es decodificar el manifiesto de Prologa y verificar el contrato real del provider.
