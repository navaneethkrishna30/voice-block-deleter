"""Builds the Modrinth modpack: make_pack.py SERVER_ADDRESS. Run after "gradle build"."""
import json
import pathlib
import struct
import sys
import urllib.parse
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
PROPS = dict(l.split("=", 1) for l in (ROOT / "gradle.properties").read_text().split() if "=" in l)
MC, API, VERSION = PROPS["minecraft_version"], PROPS["fabric_version"], PROPS["mod_version"]
JAR = ROOT / f"build/libs/voice-block-deleter-{VERSION}.jar"


def modrinth_file(project, version):
    url = f"https://api.modrinth.com/v2/project/{project}/version/{urllib.parse.quote(version)}"
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "modpack-builder"}), timeout=20) as r:
        data = json.load(r)
    assert MC in data["game_versions"], data["game_versions"]
    f = next(f for f in data["files"] if f["primary"])
    return {"path": "mods/" + f["filename"], "hashes": {k: f["hashes"][k] for k in ("sha1", "sha512")},
            "env": {"client": "required", "server": "required"}, "downloads": [f["url"]], "fileSize": f["size"]}


def nbt_string(s):
    b = s.encode()
    return struct.pack(">H", len(b)) + b


def servers_dat(name, address):
    entry = b"\x08" + nbt_string("name") + nbt_string(name) + b"\x08" + nbt_string("ip") + nbt_string(address) + b"\x00"
    servers = b"\x09" + nbt_string("servers") + b"\x0a" + struct.pack(">i", 1) + entry
    return b"\x0a" + nbt_string("") + servers + b"\x00"


index = {"formatVersion": 1, "game": "minecraft", "versionId": VERSION, "name": "Voice Block Deleter",
         "summary": "Say a block's name out loud and it disappears around everyone.", "files": [modrinth_file("fabric-api", API)],
         "dependencies": {"minecraft": MC, "fabric-loader": PROPS["loader_version"]}}
out = ROOT / "releases" / f"Voice Block Deleter {VERSION}.mrpack"
out.parent.mkdir(exist_ok=True)
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("modrinth.index.json", json.dumps(index, indent=2))
    z.write(JAR, f"overrides/mods/{JAR.name}")
    z.write(ROOT / "src/main/resources/assets/voice-block-deleter/icon.png", "overrides/icon.png")
    z.writestr("overrides/servers.dat", servers_dat("Voice Block Deleter", sys.argv[1]))
print(out, out.stat().st_size // 1024, "KB")
