#!/bin/bash
set -euo pipefail
root_dir=$(cd "$(dirname "$0")/.." && pwd)
cd "$root_dir/.native"

rm -rf tools-base apk/assets
mkdir -p tools-base/usr/local/bin apk/assets
tar xf rg.tgz --strip-components=1 -C tools-base/usr/local/bin --wildcards '*/rg'
python3 ../scripts/tools.py
LC_ALL=C tar --hard-dereference --format=gnu --sort=name --owner=0 --group=0 --numeric-owner --mtime=@0 -C tools-base -cf - . | gzip -n -6 > apk/assets/tools.tgz
cp -r ../android/src/main/assets/. apk/assets/

source "$root_dir/scripts/fetch.sh"
while read -r url name hash; do
    fetch "$url" "$name" "$hash"
done < <(python3 -c 'import json
for a in json.load(open("../android/src/main/assets/runtime.json")):
    print(a["url"], a["name"], a["sha256"])')

python3 - <<'PY'
import hashlib, json, subprocess, tarfile
from pathlib import Path

def member(archive, path):
    with tarfile.open(archive) as tar:
        digest = hashlib.sha256()
        source = tar.extractfile(path)
        for block in iter(lambda: source.read(262144), b""):
            digest.update(block)
        return digest.hexdigest()

tools = Path("tools-base")
data = subprocess.check_output(["bsdtar", "-xOf", "git.deb", "data.tar.*"])
git = subprocess.check_output(["bsdtar", "-xOf", "-", "./usr/bin/git"], input=data)
hashes = {
    "toolsSha256": hashlib.sha256(Path("apk/assets/tools.tgz").read_bytes()).hexdigest(),
    "ubuntu.gz": {"etc/cloud/build.info": member("ubuntu.gz", "etc/cloud/build.info")},
    "git.deb": {"usr/bin/git": hashlib.sha256(git).hexdigest()},
    "cli.tgz": {"usr/local/bin/opencode": member("cli.tgz", "package/bin/opencode")},
    "tools.tgz": {p.relative_to(tools).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
                  for p in tools.rglob("*") if p.is_file() and not p.is_symlink()},
}
Path("apk/assets/runtime-hashes.json").write_text(json.dumps(hashes, sort_keys=True))
PY
