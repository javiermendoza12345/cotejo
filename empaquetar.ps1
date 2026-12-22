# Builds the jar and the Windows application folder in dist/. Requires JDK 17 or later and Maven.
# With -Release it only creates the versioned jar and its checksum: the application folder contains
# part of the JDK, and not every JDK license allows redistributing it.
param([switch]$SinPruebas, [switch]$Release)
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
if ($Release) {
  $version = ([xml](Get-Content pom.xml)).project.version
  $jar = "dist/Cotejo-$version.jar"
  Copy-Item target/Cotejo.jar $jar -Force
  [IO.File]::WriteAllText("$PSScriptRoot/dist/SHA256SUMS.txt", (Get-FileHash $jar -Algorithm SHA256).Hash.ToLower() + "  Cotejo-$version.jar`n")
  Write-Host "Listo: $jar"
  return
}
Copy-Item target/Cotejo.jar dist -Force
& "$env:JAVA_HOME/bin/java" -cp 'target/test-classes;target/Cotejo.jar' app.cotejo.ui.IconFile target/cotejo.ico
[IO.File]::WriteAllText("$PSScriptRoot/target/cli.properties", "win-console=true`njava-options=-Xmx4g -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8`n")
if (Test-Path dist/Cotejo) { Remove-Item -Recurse -Force dist/Cotejo }
& "$env:JAVA_HOME/bin/jpackage" --type app-image --name Cotejo --app-version 1.0.0 --input $in --main-jar Cotejo.jar --main-class app.cotejo.Main --icon target/cotejo.ico --java-options '-Xmx4g' --add-launcher cotejo-cli=target/cli.properties --dest dist
if ($LASTEXITCODE -ne 0) { throw 'jpackage falló.' }
Copy-Item LICENSE dist/Cotejo/LICENSE.txt
Copy-Item src/main/resources/META-INF/TERCEROS.txt dist/Cotejo
Write-Host 'Listo: dist/Cotejo/Cotejo.exe y dist/Cotejo.jar'
