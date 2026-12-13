"""On-demand updater for an already paired, privately reachable LG TV."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import subprocess
import tempfile
import time

from cryptography.hazmat.primitives.ciphers.aead import AESGCM

TOOLS = Path(__file__).resolve().parent
RELEASE = runpy.run_path(str(TOOLS / "check-release.py"))
APP = RELEASE["APP"]
MANIFEST = f"/media/developer/apps/usr/palm/applications/{APP}/appinfo.json"


def version(value):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", value):
        raise ValueError("Invalid version")
    return tuple(map(int, value.split(".")))


def execute(*args, data=None):
    process = subprocess.run(args, input=data, capture_output=True, timeout=180)
    if process.returncode:
        raise RuntimeError(f"{Path(args[0]).name} failed. No automatic retry.")
    return process.stdout


class PairedTV:
    def __init__(self, device, modules):
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]*", device):
            raise ValueError("Invalid device alias")
        self.device = device
        self.modules = modules

    def cli(self, name, *args):
        return execute(self.modules / ".bin" / ("ares-" + name), *args).decode()

    def connect(self):
        if not re.search(r"\btv\b", self.cli("config", "--profile-details")):
            raise RuntimeError("LG CLI TV profile required")
        self.cli("device", "-i", "-d", self.device)

    def installed(self):
        raw = self.cli("novacom", "-d", self.device, "--run", "cat " + MANIFEST)
        info = json.loads(raw[raw.index("{"):])
        if info["id"] != APP or info["resolution"] != "1920x1080":
            raise ValueError("Expected full-HD Nuvio TV")
        version(info["version"])
        return info["version"]

    def running(self):
        lines = self.cli("launch", "-d", self.device, "--running").splitlines()
        return [s.strip() for s in lines if s.strip() and not s.startswith("[Info]")]

    def launch(self):
        self.cli("launch", "-d", self.device, APP)
        time.sleep(8)
        if APP not in self.running():
            raise RuntimeError("Launch not verified")

    def settings(self, mode, data=None):
        return execute("node", TOOLS / "nuvio-settings.mjs", self.modules,
                       self.device, mode, data=data)

    def close(self):
        self.cli("launch", "-d", self.device, "-c", APP)
        if self.running():
            raise RuntimeError("TV busy after close")

    def install(self, path):
        self.cli("install", "-d", self.device, path)


def backup(raw, keyfile, directory, installed):
    snapshot = json.loads(raw)
    if (snapshot["app"] != APP or not snapshot["profile"] or
            not snapshot["signedIn"] or not snapshot["values"].get("playerSettings")):
        raise ValueError("Missing signed-in player preferences")
    if keyfile.stat().st_mode & 0o077:
        raise PermissionError("Backup key must be private")
    key = keyfile.read_bytes()
    if len(key) != 32:
        raise ValueError("Expected a 32-byte backup key")
    cipher = AESGCM(key)
    nonce = os.urandom(12)
    directory.mkdir(mode=0o700, parents=True, exist_ok=True)
    path = directory / f"nuvio-{installed}-{time.time_ns()}.aes"
    with path.open("xb") as file:
        file.write(nonce + cipher.encrypt(nonce, raw, APP.encode()))
        file.flush()
        os.fsync(file.fileno())
    saved = path.read_bytes()
    if cipher.decrypt(saved[:12], saved[12:], APP.encode()) != raw:
        raise RuntimeError("Backup verification failed")
    return path.name


def update(tv, metadata, data, approved, key, directory):
    tag = metadata["version"]
    if metadata["id"] != APP or metadata["digest"] != "sha256:" + hashlib.sha256(data).hexdigest():
        raise ValueError("Unexpected package")
    if approved != tag:
        raise ValueError("Approval must match the latest verified release")
    tv.connect()
    previous = tv.installed()
    if version(previous) >= version(tag):
        return {"result": "current", "installed": previous}
    if tv.running():
        return {"result": "busy"}
    if not key or not key.is_file():
        raise RuntimeError("Missing backup key")
    with tempfile.TemporaryDirectory() as temp:
        path = Path(temp) / f"NuvioTV-webOS-{tag}.ipk"
        path.write_bytes(data)
        tv.launch()
        before = tv.settings("capture")
        saved = backup(before, key, directory, previous)
        if tv.running() != [APP] or tv.installed() != previous:
            raise RuntimeError("TV state changed")
        if path.read_bytes() != data:
            raise RuntimeError("Package changed")
        tv.close()
        tv.install(path)
        if tv.installed() != tag:
            raise RuntimeError("Installed version mismatch")
        tv.launch()
        comparison = json.loads(tv.settings("compare", before))
        return {"result": "installed", "version": tag, "backup": saved,
                "comparison": comparison}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", default="lg-tv")
    parser.add_argument("--approve-version")
    parser.add_argument("--key", type=Path)
    parser.add_argument("--modules", type=Path, default=Path("installer/node_modules"))
    parser.add_argument("--backups", type=Path, default=Path.home() / ".local/state/nuvio/backups")
    args = parser.parse_args()
    os.umask(0o077)
    metadata, data = RELEASE["verified_package"]()
    if not args.approve_version:
        print(json.dumps({"result": "verified-only", **metadata}))
        return
    tv = PairedTV(args.device, args.modules.resolve())
    print(json.dumps(update(tv, metadata, data, args.approve_version, args.key, args.backups)))


if __name__ == "__main__":
    main()
