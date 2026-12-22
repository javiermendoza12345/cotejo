# Cotejo

Programa de escritorio gratuito para comparar, sincronizar y fusionar archivos y carpetas. Está escrito en Java con código propio.

## Ejecutar

La carpeta `dist` no está en el repositorio: se genera al [compilar](#compilar).

- Windows, sin instalar Java: `dist/Cotejo/Cotejo.exe`
- Cualquier sistema con Java 17 o posterior: `java -jar dist/Cotejo.jar`
- Línea de comandos: `dist/Cotejo/cotejo-cli.exe --help`

## Funciones

| Área | Incluye |
|---|---|
| Texto | Edición en los dos lados, resaltado de sintaxis, reglas de diferencias menores, reemplazos, alineación manual, marcadores, informes, impresión y parches |
| Fusión | Texto y carpetas, de dos y tres vías, con salida editable |
| Carpetas | Filtros, comparación por fecha, tamaño, CRC, bytes o reglas; copia, movimiento, sincronización con vista previa e instantáneas |
| Tablas | CSV, TSV, HTML y Excel, con claves, tolerancias y columnas reasignables |
| Otros formatos | Binario, imágenes, registro de Windows, etiquetas multimedia, versiones de ejecutables, y texto de Word, PDF y RTF |
| Ubicaciones | ZIP, TAR, 7Z y otros comprimidos; FTP, FTPS, SFTP, WebDAV, S3, Dropbox, OneDrive, Git y Subversion |
| Automatización | Scripts, línea de comandos con códigos de salida, Git y menú contextual del Explorador |

## No incluido

Archivos RAR, teléfonos y cámaras por MTP, integración MSSCCI, nombres cortos 8.3, menú compacto de Windows 11 y actualizaciones automáticas.

## Compilar

Requiere JDK 17 o posterior y Maven, con `JAVA_HOME` definido:

```powershell
powershell -ExecutionPolicy Bypass -File empaquetar.ps1
```

Las opciones y sesiones se guardan en la carpeta `.cotejo` del usuario.

## Licencia

El código de Cotejo se distribuye con la licencia [MIT](LICENSE). Cada biblioteca incluida conserva su propia licencia; revíselas antes de redistribuir el programa compilado.
