[CmdletBinding()]
param(
    [switch]$Strict
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $PSScriptRoot

function Invoke-Checked([string]$Description, [scriptblock]$Command) {
    Write-Host "==> $Description"
    Push-Location $projectRoot
    try {
        & $Command
        if ($LASTEXITCODE -ne 0) {
            throw "$Description failed with exit code $LASTEXITCODE."
        }
    } finally {
        Pop-Location
    }
}

Invoke-Checked "Gradle integration gate" { & (Join-Path $projectRoot "gradlew.bat") clean verifyIntegration }
Invoke-Checked "Native libraries" { & (Join-Path $PSScriptRoot "build-native.ps1") -Strict:$Strict }

if (Get-Command dotnet -ErrorAction SilentlyContinue) {
    Invoke-Checked ".NET core build" {
        dotnet build ".\dotnet\GardeLogStore.Core\GardeLogStore.Core.csproj" --configuration Release
    }
    Invoke-Checked ".NET tests" {
        dotnet test ".\dotnet\GardeLogStore.Tests\GardeLogStore.Tests.csproj" --configuration Release
    }
    Invoke-Checked ".NET tools build" {
        dotnet build ".\dotnet\GardeLogStore.Tools\GardeLogStore.Tools.csproj" --configuration Release
    }
} else {
    if ($Strict) {
        throw "dotnet is required in strict mode."
    }
    Write-Warning "dotnet is not installed; .NET checks were not run."
}

Write-Host "All available GardeLogStore checks completed successfully."
