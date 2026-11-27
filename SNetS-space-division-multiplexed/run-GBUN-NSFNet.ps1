$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$jar = Join-Path $root "target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar"
if (-not (Test-Path $jar)) {
    throw "JAR not found. Run: mvn package"
}
$config = Join-Path $root "simulations\GBUN\nsfnet"
Write-Host "Running GBUN NSFNet"
& java -jar $jar $config
if ($LASTEXITCODE -ne 0) { throw "GBUN NSFNet failed" }
