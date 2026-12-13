"""Track published releases. Do not contact a TV or retain IPKs."""
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess
import sys
import time
import urllib.request

API = "https://api.github.com/repos/NuvioMedia/NuvioTVSmart/releases/latest"
PERIOD = 6 * 3600
STATE = Path("/state/status.json")


def now():
    return datetime.now(timezone.utc).isoformat()


def verify():
    result = subprocess.run(
        [sys.executable, "-I", str(Path(__file__).with_name("check-release.py"))],
        capture_output=True, check=True, timeout=150, text=True
    )
    return json.loads(result.stdout)


def poll(previous, release, validator=verify):
    tag = release["tag_name"]
    filename = f"NuvioTV-webOS-{tag}.ipk"
    asset, = [a for a in release["assets"] if a["name"] == filename]
    if release["draft"] or release["prerelease"]:
        raise ValueError("Unexpected release channel")
    old = previous.get("verified")
    if old and old["version"] == tag:
        if old["digest"] != asset["digest"] or old["asset"] != filename:
            raise ValueError("Published asset changed under the same tag")
        return {"result": "unchanged", "verified": old}
    if old and tuple(map(int, tag.split("."))) < tuple(map(int, old["version"].split("."))):
        raise ValueError("Release regression")
    new = validator()
    if (new["version"], new["asset"], new["digest"], new["id"]) != (
        tag, filename, asset["digest"], "space.nuvio.webos"
    ):
        raise ValueError("Release changed during verification")
    return {"result": "verified", "verified": {**new, "verifiedAt": now()}}


def check_once(path=STATE):
    previous = json.loads(path.read_text()) if path.exists() else {}
    try:
        with urllib.request.urlopen(API, timeout=30) as response:
            status = poll(previous, json.load(response))
    except Exception as error:
        status = {"result": "failed", "error": type(error).__name__,
                  "verified": previous.get("verified")}
    status["checkedAt"] = now()
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(status) + "\n")
    temp.replace(path)
    print(json.dumps(status), flush=True)
    return status["result"] != "failed"


if __name__ == "__main__":
    if "--health" in sys.argv:
        fresh = STATE.exists() and time.time() - STATE.stat().st_mtime < PERIOD + 600
        sys.exit(0 if fresh and json.loads(STATE.read_text())["result"] != "failed" else 1)
    if "--once" in sys.argv:
        sys.exit(0 if check_once() else 1)
    while True:
        time.sleep(PERIOD if check_once() else 1800)
