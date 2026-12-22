# Cotejo

Programa de escritorio gratuito para comparar, sincronizar y fusionar archivos y carpetas. Está escrito en Java con código propio.

## Ejecutar

Requiere Java 17 o posterior. Descargue `Cotejo-1.0.0.jar` desde [Releases](https://github.com/javiermendoza12345/cotejo/releases) y ejecute:

```powershell
java -jar Cotejo-1.0.0.jar
```

Para ver las opciones de línea de comandos agregue `--help`.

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

El resultado queda en `dist`: el jar y una carpeta para Windows con `Cotejo.exe`, que no necesita Java instalado. Esa carpeta incluye parte del JDK usado para compilar; antes de redistribuirla, compruebe que la licencia de ese JDK lo permita. Con `-Release` se crean solo el jar con número de versión y su suma SHA-256.

Las opciones y sesiones se guardan en la carpeta `.cotejo` del usuario.

## Licencia

El código de Cotejo se distribuye con la licencia [MIT](LICENSE). Las bibliotecas incluidas conservan la suya; están en [TERCEROS.txt](src/main/resources/META-INF/TERCEROS.txt).
