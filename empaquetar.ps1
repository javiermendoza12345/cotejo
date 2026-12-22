# Builds the jar and the Windows application folder in dist/. Requires JDK 17 or later and Maven.
param([switch]$SinPruebas)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not $env:JAVA_HOME) { throw 'Defina JAVA_HOME con la ruta de un JDK 17 o posterior.' }
$mvn = @('-q', '-B', 'package')
if ($SinPruebas) { $mvn += '-DskipTests' }
& mvn @mvn
if ($LASTEXITCODE -ne 0) { throw 'La compilación o las pruebas fallaron.' }
$in = 'target/entrada'
New-Item -ItemType Directory -Force $in, dist | Out-Null
Copy-Item target/Cotejo.jar $in -Force
Copy-Item target/Cotejo.jar dist -Force
& "$env:JAVA_HOME/bin/java" -cp 'target/test-classes;target/Cotejo.jar' app.cotejo.ui.IconFile target/cotejo.ico
[IO.File]::WriteAllText("$PSScriptRoot/target/cli.properties", "win-console=true`njava-options=-Xmx4g -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8`n")
if (Test-Path dist/Cotejo) { Remove-Item -Recurse -Force dist/Cotejo }
& "$env:JAVA_HOME/bin/jpackage" --type app-image --name Cotejo --app-version 1.0.0 --input $in --main-jar Cotejo.jar --main-class app.cotejo.Main --icon target/cotejo.ico --java-options '-Xmx4g' --add-launcher cotejo-cli=target/cli.properties --dest dist
if ($LASTEXITCODE -ne 0) { throw 'jpackage falló.' }
Write-Host 'Listo: dist/Cotejo/Cotejo.exe y dist/Cotejo.jar'
