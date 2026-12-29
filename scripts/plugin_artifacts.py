"""Checks shared by the local packager and the release command."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import re
import stat
import subprocess
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
PLATFORMS = ("darwin-arm64", "darwin-x64", "linux-arm64", "linux-x64", "win32-arm64", "win32-x64")
FDE = "intellij-factorio"
EMMY = "IntelliJ-EmmyLua2"


def require(ok, message):
    if not ok:
        raise ValueError(message)


def git(repo, *args):
    return subprocess.check_output(["git", "-C", repo, *args], text=True).strip()


def digest(path):
    return sha256(path.read_bytes()).hexdigest()


def pin(path):
    value = path.read_text().strip()
    require(re.fullmatch("[a-f0-9]{40}", value), f"Expected a full Git commit in {path}")
    return value


def version(root):
    versions = re.findall(r'^version = "([^"]+)"$', (root / "build.gradle.kts").read_text(), re.M)
    require(len(versions) == 1 and re.fullmatch(r'\d+\.\d+\.\d+(-dev)?', versions[0]),
            "Expected one FDE version in build.gradle.kts")
    return versions[0]


def check_archive(z, name):
    seen = set()
    for entry in z.infolist():
        path = entry.filename
        require(path not in seen, f"Duplicate entry in {name}: {path}")
        require(not path.startswith("/") and "\\" not in path and ".." not in path.split("/")
                and not stat.S_ISLNK(entry.external_attr >> 16), f"Unsafe archive entry: {path}")
        seen.add(path)
    require(z.testzip() is None, f"Corrupt ZIP: {name}")


def descriptor(z, name, plugin_id):
    descriptors = []
    for file in z.namelist():
        if file.endswith(".jar"):
            with ZipFile(BytesIO(z.read(file))) as jar:
                if "META-INF/plugin.xml" in jar.namelist():
                    check_archive(jar, file)
                    descriptors.append(ET.fromstring(jar.read("META-INF/plugin.xml")))
    require(len(descriptors) == 1 and descriptors[0].findtext("id") == plugin_id,
            f"Expected exactly one {plugin_id} descriptor in {name}")
    return descriptors[0].findtext("version")


def check_machine(target, data):
    arm = target.endswith("arm64")
    if target.startswith("darwin"):
        cpu = 0x0100000c if arm else 0x01000007
        valid = data[:4] == b"\xcf\xfa\xed\xfe" and int.from_bytes(data[4:8], "little") == cpu
    elif target.startswith("linux"):
        machine = 183 if arm else 62
        valid = data[:6] == b"\x7fELF\x02\x01" and int.from_bytes(data[18:20], "little") == machine
        versions = re.findall(rb"GLIBC_(\d+)\.(\d+)(?:\.(\d+))?\0", data)
        highest = max((int(major), int(minor), int(patch or 0)) for major, minor, patch in versions) if versions else None
        require(highest and highest <= (2, 34, 0), f"Unexpected glibc requirements for {target}: {highest}")
    else:
        offset = int.from_bytes(data[60:64], "little")
        valid = (data[:2] == b"MZ" and data[offset:offset+4] == b"PE\0\0"
                 and int.from_bytes(data[offset+4:offset+6], "little") == (0xaa64 if arm else 0x8664))
    require(valid, f"Wrong analyzer architecture for {target}")


def check_emmy(path, revision, servers=None):
    with ZipFile(path) as z:
        check_archive(z, path)
        number = descriptor(z, path, "com.cppcxy.Intellij-EmmyLua")
        require(re.fullmatch(r"\d+\.\d+\.\d+-\d+", number or "") and path.name == f"{EMMY}-{number}.zip",
                f"EmmyLua2 archive and descriptor version disagree: {path}")
        root = EMMY + "/server/"
        expected = set()
        for target in PLATFORMS:
            exe = "emmylua_ls.exe" if target.startswith("win32") else "emmylua_ls"
            prefix = root + target + "/"
            expected.update([prefix + exe, prefix + "analyzer.lock"])
            require(z.read(prefix + "analyzer.lock").decode().strip() == revision, f"Wrong pin for {target}")
            data = z.read(prefix + exe)
            check_machine(target, data)
            if servers:
                require(data == (servers / target / exe).read_bytes(), f"Wrong binary for {target}")
            if not exe.endswith(".exe"):
                mode = z.getinfo(prefix + exe).external_attr >> 16
                require(mode & 0o777 == 0o755, f"Expected executable permissions for {target}")
        actual = {n for n in z.namelist() if n.startswith(root) and not n.endswith("/")}
        require(actual == expected, f"Unexpected analyzer files: {actual ^ expected}")
        for system, library in (("mac", "dylib"), ("linux", "so"), ("windows", "dll")):
            for arch in ("arm64", "x64"):
                name = f"{EMMY}/debugger/emmy/{system}/{arch}/emmy_core.{library}"
                require(z.getinfo(name).file_size, f"Empty {name}")
        return number


def check_fde(path, number, toolkit):
    with ZipFile(path) as z:
        check_archive(z, path)
        require(path.name == f"{FDE}-{number}.zip" and descriptor(z, path, "de.softwareforge.factorio") == number,
                f"FDE archive and descriptor version disagree: {path}")
        require(z.read(f"{FDE}/fmtk/BUILD.txt").decode().strip() == toolkit, "Wrong FMTK revision")
        for file in ("fmtk-cli.js", "THIRD-PARTY-NOTICES.txt", "LICENSE.txt"):
            require(z.getinfo(f"{FDE}/fmtk/{file}").file_size, f"Missing FMTK content: {file}")


def checksums(files):
    return "".join(f"{digest(file)}  {file.name}\n" for file in sorted(files, key=lambda f: f.name))
