$ErrorActionPreference = 'Stop'
& python (Join-Path $PSScriptRoot 'version.py') @args
exit $LASTEXITCODE
