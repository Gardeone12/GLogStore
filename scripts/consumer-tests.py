"""Run external consumers against local packages or staged release artifacts."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SUITE = ROOT / "consumer-tests"
OUT = ROOT / "out"
FIXTURE = ROOT / "test-vectors/basic"
VERSION = (ROOT / "VERSION").read_text().strip()
WRAPPER = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
MAVEN_REPO = f"-Dmaven.repo.local={OUT / 'maven'}"
TOOLS = {
    "gradle-kotlin": ["java"], "shadow-relocated": ["java"], "maven": ["java", "mvn"],
    "cmake-native": ["cmake", "ctest"] + (["pkg-config"] if sys.platform.startswith("linux") else []),
    "cargo": ["cargo"], "dotnet": ["dotnet"], "cli": ["java"],
}


def run(*args, env=None):
    cmd = [str(arg) for arg in args]
    print("+", subprocess.list2cmdline(cmd), flush=True)
    subprocess.run(cmd, cwd=ROOT, env=env, check=True)


def gradle(*args, env=None):
    run(WRAPPER, MAVEN_REPO, *args, env=env)


def cmake_build(source, build, *options, test=False):
    run("cmake", "-S", source, "-B", build, "-DCMAKE_BUILD_TYPE=Release", *options)
    run("cmake", "--build", build, "--config", "Release")
    if test:
        run("ctest", "--test-dir", build, "-C", "Release", "--output-on-failure")


def cli_archive(prebuilt):
    filename = f"glogstore-cli-{VERSION}.zip"
    if prebuilt:
        return OUT / "cli" / filename
    properties = subprocess.check_output(
        [str(WRAPPER), "-q", ":garde-log-cli:properties", "--property", "buildDir"], cwd=ROOT, text=True,
    )
    build = next(line.split(": ", 1)[1] for line in properties.splitlines() if line.startswith("buildDir: "))
    return Path(build) / "distributions" / filename


def native(prebuilt):
    source = SUITE / "cmake-native"
    prefix = OUT / "native"
    if not prebuilt:
        build = OUT / "cmake-package"
        cmake_build(ROOT, build, "-DGLOGSTORE_BUILD_TESTS=OFF", "-DGLOGSTORE_BUILD_TOOLS=OFF", "-DBUILD_SHARED_LIBS=OFF")
        run("cmake", "--install", build, "--config", "Release", "--prefix", prefix)
    vector = f"-DVECTOR_DIR={FIXTURE.as_posix()}"
    cmake_build(source, OUT / "cmake-fetch", vector, f"-DGLOGSTORE_SOURCE={ROOT.as_posix()}", test=True)
    options = [vector, f"-DCMAKE_PREFIX_PATH={prefix.as_posix()}"]
    if sys.platform.startswith("linux"):
        options.append("-DCHECK_PKG_CONFIG=ON")
    cmake_build(source, OUT / "cmake-installed", *options, test=True)


def dotnet(prebuilt, tmp, env):
    feed = OUT / "nuget"
    if not prebuilt:
        for package in ("GardeLogStore.Core", "GardeLogStore.Tools"):
            run("dotnet", "pack", ROOT / "dotnet" / package, "-c", "Release", "-o", feed)
    source = SUITE / "dotnet"
    config = source / "nuget.config"
    env = dict(env, NUGET_PACKAGES=str(tmp / "packages"))
    run("dotnet", "restore", source, "--configfile", config, env=env)
    run("dotnet", "run", "--project", source, "--no-restore", "--", FIXTURE, env=env)
    tool_dir = tmp / "tools"
    run("dotnet", "tool", "install", "GardeLogStore.Tools", "--version", VERSION,
        "--tool-path", tool_dir, "--configfile", config, env=env)
    tool = tool_dir / ("glogstore-dotnet.exe" if os.name == "nt" else "glogstore-dotnet")
    run(tool, "--help", env=env)
    run(tool, "verify", FIXTURE, "store", env=env)


def smoke(name, prebuilt, tmp):
    env = dict(os.environ, GLOGSTORE_TEST_DIR=str(tmp))
    project = SUITE / name
    version = f"-PglogVersion={VERSION}"
    if name == "gradle-kotlin":
        gradle("-p", project, "run", version, env=env)
    elif name == "shadow-relocated":
        gradle("-p", project, "shadowJar", version)
        run("java", "-jar", project / "build/libs/smoke.jar", env=env)
    elif name == "maven":
        run(shutil.which("mvn"), "-B", "-ntp", "-f", project / "pom.xml", MAVEN_REPO,
            f"-Dglog.version={VERSION}", "compile", "exec:java", env=env)
    elif name == "cmake-native":
        native(prebuilt)
    elif name == "cargo":
        manifest = project / "Cargo.toml"
        if prebuilt:
            crate = OUT / "rust" / f"gardelogstore-{VERSION}"
            text = manifest.read_text().replace('"../../native/rust-core"', json.dumps(crate.as_posix()))
            manifest = tmp / "Cargo.toml"
            manifest.write_text(text, encoding="utf-8")
            shutil.copytree(project / "src", tmp / "src")
        run("cargo", "run", "--manifest-path", manifest, "--", FIXTURE)
    elif name == "dotnet":
        dotnet(prebuilt, tmp, env)
    elif name == "cli":
        run(sys.executable, project / "verify.py", cli_archive(prebuilt), tmp, FIXTURE.parent)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--strict", action="store_true", help="fail if any required tool is missing")
    parser.add_argument("--only", choices=TOOLS)
    parser.add_argument("--prebuilt", action="store_true", help="consume release packages staged under out/")
    args = parser.parse_args()
    selected = []
    for name in ([args.only] if args.only else TOOLS):
        missing = [tool for tool in TOOLS[name] if not shutil.which(tool)]
        if missing:
            message = f"{name} requires {', '.join(missing)}"
            if args.strict:
                sys.exit(message)
            print("Skipping", message)
        else:
            selected.append(name)
    if not args.prebuilt and any(name in selected for name in ("gradle-kotlin", "shadow-relocated", "maven", "cli")):
        tasks = ["publishToMavenLocal"]
        if "cli" in selected:
            tasks.append(":garde-log-cli:distZip")
        gradle(*tasks)
    for name in selected:
        with tempfile.TemporaryDirectory(prefix=f"glog-{name}-") as tmp:
            smoke(name, args.prebuilt, Path(tmp))
        print(f"PASS {name}", flush=True)
    print(f"{len(selected)} consumer suites passed")


if __name__ == "__main__":
    main()
