$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
& (Join-Path $root "run-Cost239.ps1")
& (Join-Path $root "run-NSFNet.ps1")
