$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$jar = Join-Path $root "target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar"
if (-not (Test-Path $jar)) {
    throw "JAR not found. Run: mvn package"
}
$config = Join-Path $root "simulations\GBUN\cost239"
Write-Host "Running GBUN Cost239"
& java -jar $jar $config
if ($LASTEXITCODE -ne 0) { throw "GBUN Cost239 failed" }
