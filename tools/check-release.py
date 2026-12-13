"""Read-only stable release check. Verify the official full-HD IPK without keeping the package."""
import hashlib
import json
import re
import subprocess
import tempfile
import tarfile
import io
import urllib.request

API = "https://api.github.com/repos/NuvioMedia/NuvioTVSmart/releases/latest"
APP = "space.nuvio.webos"
LIMIT = 64 * 1024 * 1024


def verified_package():
    with urllib.request.urlopen(API, timeout=20) as response:
        release = json.load(response)
    tag = release["tag_name"]
    if release["draft"] or release["prerelease"] or not re.fullmatch(r"\d+\.\d+\.\d+", tag):
        raise ValueError("Unexpected release")
    filename = f"NuvioTV-webOS-{tag}.ipk"
    asset, = [a for a in release["assets"] if a["name"] == filename]
    if not 0 < asset["size"] <= LIMIT:
        raise ValueError("Unexpected package size")
    url = f"https://github.com/NuvioMedia/NuvioTVSmart/releases/download/{tag}/{filename}"
    if asset["browser_download_url"] != url:
        raise ValueError("Unexpected asset URL")
    with urllib.request.urlopen(url, timeout=45) as response:
        data = response.read(LIMIT + 1)
    digest = "sha256:" + hashlib.sha256(data).hexdigest()
    if len(data) != asset["size"] or digest != asset.get("digest"):
        raise ValueError("Package integrity check failed")
    with tempfile.TemporaryFile() as ipk:
        ipk.write(data)
        ipk.seek(0)
        payload = subprocess.check_output(["dpkg-deb", "--fsys-tarfile", "-"], stdin=ipk, timeout=20)
    with tarfile.open(fileobj=io.BytesIO(payload)) as archive:
        manifest, = [m for m in archive if m.isfile() and m.name.removeprefix("./")
                     == f"usr/palm/applications/{APP}/appinfo.json"]
        info = json.load(archive.extractfile(manifest))
    if (info["id"], info["version"], info["resolution"]) != (APP, tag, "1920x1080"):
        raise ValueError("Unexpected package manifest")
    return {"id": APP, "version": tag, "asset": filename, "digest": digest}, data


def check():
    metadata, _ = verified_package()
    print(json.dumps(metadata))


if __name__ == "__main__":
    check()
