[CmdletBinding()]
param([switch]$Strict, [string]$Only, [switch]$Prebuilt)
$ErrorActionPreference = 'Stop'
$options = @()
if ($Strict) { $options += '--strict' }
if ($Only) { $options += '--only', $Only }
if ($Prebuilt) { $options += '--prebuilt' }
& python (Join-Path $PSScriptRoot 'consumer-tests.py') @options
exit $LASTEXITCODE
