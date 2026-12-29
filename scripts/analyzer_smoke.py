"""Exercise the packaged language servers on the Apple silicon build host."""
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

from plugin_artifacts import EMMY, PLATFORMS, ROOT, digest, require

# Same Linux runtimes as build-analyzers.sh. The Wine images are prepared locally.
LINUX_IMAGES = {
    "arm64": "rust@sha256:6757e19ce30d85d3a0bcbdcbdd629812e31e1ccc6e19a996e04a30777df51a8a",
    "amd64": "rust@sha256:544d4010f765adba2f996d292a7c7e17ba6e980e9e55752568d861fa292bd601",
}


def probe_command(target, binary, work, version):
    probe = ROOT / "scripts/probe_analyzer.py"
    if target.startswith("darwin-"):
        return [sys.executable, "-B", probe, version, binary]

    arch = "amd64" if target.endswith("-x64") else "arm64"
    command = ["docker", "run", "--rm", "--pull=never", "--network", "none", "--cpus=1",
               "--platform", f"linux/{arch}", "-v", f"{binary.parent}:/server:ro",
               "-v", f"{probe.parent}:/fde/scripts:ro", "-v", f"{work}:/work", "-w", "/work"]
    if target == "win32-x64":
        # Rosetta can abort in rt_sigreturn while Wine restores the AVX state.
        command.extend(["-e", "ROSETTA_ADVERTISE_AVX=0"])
    image = f"fde-analyzer-wine:{arch}-sid" if target.startswith("win32-") else LINUX_IMAGES[arch]
    return [*command, image, "timeout", "-k", "3", "180", "python3", "-B",
            "/fde/scripts/probe_analyzer.py", version, "/server/" + binary.name]


def smoke_test(archive, version, tmp):
    """Test the exact binaries in a checked, locally built companion ZIP."""
    logs = ROOT / "build/logs"
    logs.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="analyzer-smoke-", dir=logs))
    print("Analyzer test logs:", run, flush=True)
    checksum = digest(archive)
    with ZipFile(archive) as contents:
        for target in PLATFORMS:
            name = "emmylua_ls.exe" if target.startswith("win32-") else "emmylua_ls"
            binary = tmp / target / name
            binary.parent.mkdir()
            binary.write_bytes(contents.read(f"{EMMY}/server/{target}/{name}"))
            binary.chmod(0o755)
            work = run / target
            work.mkdir()
            command = probe_command(target, binary, work, version.split("-")[0])
            print(f"Testing {target}", flush=True)
            with (work / "probe.log").open("w") as log:
                subprocess.run(command, cwd=work, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=210)
    require(digest(archive) == checksum, "Companion changed during analyzer tests")
    return {"sha256": checksum, "platforms": list(PLATFORMS)}
