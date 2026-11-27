param(
    [Parameter(Mandatory=$true)][string]$Topology
)

$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
mvn package
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
java -jar target\snets-1.0-SNAPSHOT-jar-with-dependencies.jar "simulations\REGE\$Topology"
