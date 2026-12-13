"""Check the installed JVM launcher against valid and corrupt fixtures."""
import json
import os
from pathlib import Path
import subprocess
import sys
import zipfile

archive, temporary, fixtures = map(Path, sys.argv[1:])
with zipfile.ZipFile(archive) as distribution:
    distribution.extractall(temporary)
name = "glogstore.bat" if os.name == "nt" else "glogstore"
launcher, = temporary.glob(f"*/bin/{name}")
launcher.chmod(0o755)
for fixture, expected in (("basic", 0), ("corrupted", 3), ("missing", 1)):
    result = subprocess.run([str(launcher), "--json", "verify", str(fixtures / fixture), "store"],
                            stdout=subprocess.PIPE, text=True)
    if result.returncode != expected:
        sys.exit(f"{fixture}: expected exit {expected}, got {result.returncode}")
    if expected in (0, 3):
        report = json.loads(result.stdout)
        if report["valid"] != (expected == 0) or (expected == 3 and not report["issues"]):
            sys.exit(f"{fixture}: unexpected verification report {report}")
