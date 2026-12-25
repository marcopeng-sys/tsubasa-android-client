#!/usr/bin/env python3
"""Stage just the official signed feed indexes + dependency closure for the isolated VM.
The OpenWrt guest rechecks original signatures and package integrity with opkg.
Never disables check_signature or changes the user's real router.
"""
from pathlib import Path
import gzip, hashlib, re, subprocess, sys

root=Path(sys.argv[1])
origin="https://downloads.openwrt.org/releases/24.10.1/packages/x86_64"
feeds=("base","packages")
entries={}
def download(url,dst):
    dst.parent.mkdir(parents=True,exist_ok=True)
    subprocess.run(["curl","-fsSL","--max-time","90","--retry","2",url,"-o",str(dst)],check=True)
for feed in feeds:
    local=root/feed
    for name in ("Packages.gz","Packages.sig"):
        download(f"{origin}/{feed}/{name}",local/name)
    for stanza in gzip.decompress((local/"Packages.gz").read_bytes()).decode().split("\n\n"):
        item=dict(line.split(": ",1) for line in stanza.splitlines() if ": " in line and not line.startswith(" "))
        if "Package" in item: entries[item["Package"]]=(feed,item)
todo=["curl","yq"]; seen=set()
while todo:
    name=todo.pop(0)
    if name in seen: continue
    seen.add(name)
    if name=="libc": continue  # pinned guest already has the target C runtime
    assert name in entries, f"Unsupported dependency: {name}"
    feed,item=entries[name]
    filename=item["Filename"]
    assert re.fullmatch(r"[A-Za-z0-9_.+~-]+\.ipk",filename), "Invalid feed filename"
    sha=item["SHA256sum"]
    assert re.fullmatch(r"[0-9a-f]{64}",sha)
    dst=root/feed/filename
    download(f"{origin}/{feed}/{filename}",dst)
    assert hashlib.sha256(dst.read_bytes()).hexdigest()==sha, f"SHA mismatch: {name}"
    print(f"FEED_PACKAGE_OK {name} {item['Version']} {sha}",flush=True)
    for dep in item.get("Depends","").split(","):
        dep=re.sub(r"\([^)]*\)","",dep).strip()
        if dep:
            assert re.fullmatch(r"[A-Za-z0-9_.+~-]+",dep), f"Unsupported dependency term {dep}"
            todo.append(dep)
print("VM_FEED_STAGE_PASS",flush=True)
