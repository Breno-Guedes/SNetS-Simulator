$script = Join-Path $PSScriptRoot 'run_gbun_dataset.ps1'
& $script cost239
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $script nsfnet
exit $LASTEXITCODE
