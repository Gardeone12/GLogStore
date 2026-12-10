"""Print, synchronize, or verify the release version from any working directory."""
import argparse
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
NUMBER = r"(?:0|[1-9][0-9]*)"
PRERELEASE = rf"(?:{NUMBER}|[0-9A-Za-z-]*[A-Za-z-][0-9A-Za-z-]*)"
SEMVER = rf"{NUMBER}\.{NUMBER}\.{NUMBER}(?:-{PRERELEASE}(?:\.{PRERELEASE})*)?"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("print")
    commands.add_parser("sync")
    commands.add_parser("check").add_argument("--tag")
    args = parser.parse_args()
    version = (ROOT / "VERSION").read_text(encoding="utf-8").strip()
    if not re.fullmatch(SEMVER, version):
        sys.exit(f"Invalid VERSION: {version!r}")
    if args.command == "print":
        print(version)
        return

    manifest = ROOT / "native/rust-core/Cargo.toml"
    cargo = manifest.read_text(encoding="utf-8")
    package = re.search(r"(?ms)^\[package\]\s*\n(.*?)(?=^\[|\Z)", cargo)
    entry = re.search(r'(?m)^version\s*=\s*"([^"]+)"', package[1]) if package else None
    if not entry:
        sys.exit(f"Missing [package].version in {manifest}")
    if args.command == "sync":
        catalog = ROOT / "jbang-catalog.json"
        if catalog.exists() and not version.endswith("-dev"):
            data = json.loads(catalog.read_text(encoding="utf-8"))
            alias = data["aliases"]["glogstore"]
            coordinate = alias["script-ref"].rsplit(":", 1)[0] + ":" + version
            if alias["script-ref"] != coordinate:
                alias["script-ref"] = coordinate
                catalog.write_bytes((json.dumps(data, indent=2) + "\n").encode())
        if entry[1] != version:
            start = package.start(1)
            updated = cargo[:start + entry.start(1)] + version + cargo[start + entry.end(1):]
            manifest.write_bytes(updated.encode())
        return

    if entry[1] != version:
        sys.exit(f"Cargo version {entry[1]} differs from VERSION {version}. Run version sync.")
    if args.tag is not None:
        if args.tag != f"v{version}" or "-dev" in version:
            sys.exit(f"Tag {args.tag!r} cannot release VERSION {version}")
        headings = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8").splitlines()
        if f"## {version}" not in headings:
            sys.exit(f"Missing changelog heading for {version}")
    print(f"Version check passed ({version})")


if __name__ == "__main__":
    main()
