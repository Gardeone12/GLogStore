#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
STRICT=0
if [ "${1:-}" = "--strict" ]; then
  STRICT=1
  shift
fi
if [ "$#" -ne 0 ]; then
  echo "usage: $0 [--strict]" >&2
  exit 2
fi

"$ROOT/gradlew" clean verifyIntegration
if [ "$STRICT" -eq 1 ]; then
  "$ROOT/scripts/build-native.sh" --strict
else
  "$ROOT/scripts/build-native.sh"
fi

if command -v dotnet >/dev/null 2>&1; then
  dotnet build "$ROOT/dotnet/GardeLogStore.Core/GardeLogStore.Core.csproj" --configuration Release
  dotnet test "$ROOT/dotnet/GardeLogStore.Tests/GardeLogStore.Tests.csproj" --configuration Release
  dotnet build "$ROOT/dotnet/GardeLogStore.Tools/GardeLogStore.Tools.csproj" --configuration Release
else
  if [ "$STRICT" -eq 1 ]; then
    echo "error: dotnet is required in strict mode" >&2
    exit 1
  fi
  echo "warning: dotnet is not installed; .NET checks were not run" >&2
fi

echo "All available GardeLogStore checks completed successfully."
