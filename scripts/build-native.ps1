[CmdletBinding()]
param(
    [switch]$KeepTemporary,
    [switch]$Strict
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $PSScriptRoot
$temporaryBase = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
$workRoot = Join-Path $temporaryBase ("gardelogstore-native-{0}-{1}" -f $PID, [guid]::NewGuid().ToString("N"))
$sourceRoot = Join-Path $workRoot "source"

function Invoke-Checked([string]$Description, [scriptblock]$Command) {
    Write-Host "==> $Description"
    & $Command
    if ($LASTEXITCODE -ne 0) {
        throw "$Description failed with exit code $LASTEXITCODE."
    }
}

function Copy-Directory([string]$RelativePath) {
    $source = Join-Path $projectRoot $RelativePath
    $target = Join-Path $sourceRoot $RelativePath
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $source -Destination $target -Recurse -Force
}

try {
    New-Item -ItemType Directory -Force -Path $sourceRoot | Out-Null
    Copy-Directory "native/c-api"
    Copy-Directory "native/cpp-wrapper"
    Copy-Directory "native/cpp-tools"
    Copy-Directory "native/rust-core"
    Copy-Directory "test-vectors"

    # Only the staged copy is cleaned; repository files are never removed here.
    Get-ChildItem -LiteralPath (Join-Path $sourceRoot "native") -Directory -Recurse |
        Where-Object { $_.Name -in @("target", "build", "build-check") } |
        Sort-Object FullName -Descending |
        ForEach-Object { Remove-Item -LiteralPath $_.FullName -Recurse -Force }

    if (Get-Command cargo -ErrorAction SilentlyContinue) {
        $manifest = Join-Path $sourceRoot "native/rust-core/Cargo.toml"
        $env:CARGO_TARGET_DIR = Join-Path $workRoot "cargo-target"
        $rustTargetArguments = @()
        if ([System.Environment]::OSVersion.Platform -eq [System.PlatformID]::Win32NT -and
            !(Get-Command link.exe -ErrorAction SilentlyContinue) -and
            (Get-Command x86_64-w64-mingw32-gcc.exe -ErrorAction SilentlyContinue) -and
            ((rustup target list --installed) -contains "x86_64-pc-windows-gnu")) {
            $rustTargetArguments = @("--target", "x86_64-pc-windows-gnu")
            Write-Host "Using the GNU Rust target because the MSVC linker is unavailable."
        }
        Invoke-Checked "Rust format check" { cargo fmt --manifest-path $manifest --check }
        Invoke-Checked "Rust Clippy" {
            cargo clippy --manifest-path $manifest @rustTargetArguments --all-targets --all-features -- -D warnings
        }
        Invoke-Checked "Rust tests" { cargo test --manifest-path $manifest @rustTargetArguments --all-features }
    } else {
        if ($Strict) {
            throw "cargo is required in strict mode."
        }
        Write-Warning "cargo is not installed; Rust checks were not run."
    }

    if (Get-Command cmake -ErrorAction SilentlyContinue) {
        $generator = @()
        if (Get-Command ninja -ErrorAction SilentlyContinue) {
            $generator = @("-G", "Ninja")
        }
        foreach ($project in @("c-api", "cpp-wrapper", "cpp-tools")) {
            $source = Join-Path $sourceRoot "native/$project"
            $build = Join-Path $source "build-check"
            Invoke-Checked "Configure $project" { cmake @generator -S $source -B $build -DCMAKE_BUILD_TYPE=Release }
            Invoke-Checked "Build $project" { cmake --build $build --config Release }
            if ($project -in @("c-api", "cpp-wrapper")) {
                Invoke-Checked "Test $project" { ctest --test-dir $build -C Release --output-on-failure }
            }
        }
    } else {
        if ($Strict) {
            throw "cmake is required in strict mode."
        }
        Write-Warning "cmake is not installed; C and C++ checks were not run."
    }

    Write-Host "Native checks completed successfully."
} finally {
    Remove-Item Env:CARGO_TARGET_DIR -ErrorAction SilentlyContinue
    if ($KeepTemporary) {
        Write-Host "Temporary files kept at $workRoot"
    } elseif (Test-Path -LiteralPath $workRoot) {
        $resolvedWorkRoot = [System.IO.Path]::GetFullPath($workRoot)
        if (!$resolvedWorkRoot.StartsWith($temporaryBase, [System.StringComparison]::OrdinalIgnoreCase) -or
            !(Split-Path -Leaf $resolvedWorkRoot).StartsWith("gardelogstore-native-")) {
            throw "Refusing to remove unexpected temporary path: $resolvedWorkRoot"
        }
        Remove-Item -LiteralPath $resolvedWorkRoot -Recurse -Force
    }
}
