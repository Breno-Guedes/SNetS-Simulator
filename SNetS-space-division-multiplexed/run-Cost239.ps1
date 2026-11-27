$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$jar = Join-Path $root "target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar"
if (-not (Test-Path $jar)) {
    throw "JAR não encontrado. Execute: mvn package"
}
$config = Join-Path $root "simulations\REGE\cost239"
Write-Host "Executando REGE_Cost239"
& java -jar $jar $config
if ($LASTEXITCODE -ne 0) { throw "Falha em REGE_Cost239" }
