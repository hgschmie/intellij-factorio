"""Check a single packaged server over stdio in an isolated working directory."""
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import quote

SOURCE = """---@class Property
---@field (read) value number
---@field (write) value 'coal'|'wood'
---@type Property
local property
local x = property.value
property.value = 'coal'
property.value = false
return x
"""


def check_document(peer, document):
    """Wait for indexing, allowing diagnostic pulls cancelled by workspace updates."""
    deadline = time.monotonic() + 30
    while True:
        hover = peer.request("textDocument/hover", {
            "textDocument": document, "position": {"line": 5, "character": 20}})
        try:
            diagnostics = peer.request("textDocument/diagnostic", {"textDocument": document})
        except RuntimeError as exc:
            response = exc.args[0] if exc.args and isinstance(exc.args[0], dict) else {}
            error = response.get("error", {})
            if (error.get("code") != -32802 or not error.get("data", {}).get("retriggerRequest")
                    or time.monotonic() >= deadline):
                raise
        else:
            errors = [d["range"]["start"]["line"] for d in diagnostics["items"]
                      if d["code"] == "assign-type-mismatch"]
            text = hover["contents"]["value"] if hover else ""
            if "Read: number" in text and "Write:" in text and "coal" in text and errors == [7]:
                return
            if time.monotonic() >= deadline:
                raise RuntimeError((hover, diagnostics))
        time.sleep(0.25)


def main(version, binary):
    work = Path.cwd()
    # protocol.py initializes its test workspace on import. No game fixture is needed.
    os.environ["FACTORIO_TEST_ROOT"] = str(work)
    (work / "fixture").mkdir()
    from protocol import Peer

    wine = binary.endswith(".exe")
    command = [binary]
    if wine:
        Path("/tmp/xdg").mkdir(mode=0o700, exist_ok=True)
        os.environ.update(WINEPREFIX="/tmp/wine", WINEDEBUG="-all", WINEDLLOVERRIDES="mscoree,mshtml=",
                          XDG_RUNTIME_DIR="/tmp/xdg")
        # Peer supplies Unix test paths that Wine cannot use as Windows profile paths.
        command = ["env", "-u", "LOCALAPPDATA", "-u", "XDG_DATA_HOME", "HOME=/root", "TMPDIR=/tmp", "wine", binary]
    with (work / "startup.stderr").open("w") as err:
        actual = subprocess.check_output([*command, "--version"], stderr=err, text=True, timeout=75)
    if actual.strip() != f"emmylua_ls {version}":
        raise RuntimeError(f"Unexpected analyzer version {actual!r}")

    folder = work / "mod"
    folder.mkdir()
    (folder / "control.lua").write_text(SOURCE)
    uri = "file:///Z:" + quote(str(folder)) if wine else folder.as_uri()
    document = {"uri": uri + "/control.lua"}
    peer = Peer(command, "probe", folder)
    try:
        peer.request("initialize", {
            "processId": None, "rootUri": uri, "workspaceFolders": [{"uri": uri, "name": "mod"}],
            "capabilities": {"workspace": {"configuration": True},
                             "textDocument": {"hover": {"contentFormat": ["markdown"]}}}
        }, timeout=45)
        peer.notify("initialized")
        peer.notify("textDocument/didOpen", {"textDocument": {
            **document, "languageId": "lua", "version": 1, "text": SOURCE}})
        check_document(peer, document)
        peer.request("shutdown")
        peer.notify("exit")
        if peer.process.wait(timeout=15) != 0:
            raise RuntimeError("Analyzer exited abnormally")
    finally:
        peer.close()
    for path in (work / "startup.stderr", work / "evidence/probe.stderr"):
        text = path.read_text(errors="replace")
        if "ThreadContextSignals.cpp" in text or "panicked at" in text:
            raise RuntimeError(f"Analyzer runtime failure in {path.name}")
    print(f"{actual.strip()} passed hover, diagnostics and shutdown")


if __name__ == "__main__":
    main(*sys.argv[1:])
