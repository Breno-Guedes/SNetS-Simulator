$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
& (Join-Path $root "run-GBUN-Cost239.ps1")
& (Join-Path $root "run-GBUN-NSFNet.ps1")
