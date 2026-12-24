#!/usr/bin/env python3
"""Verify both executable files and bridge are packaged with correct ABI and 16KiB PT_LOAD."""
import sys,zipfile,hashlib,re,subprocess,tempfile
from pathlib import Path
apk,abi,report=sys.argv[1:]
expected={"arm64-v8a":"AArch64","x86_64":"Advanced Micro Devices X86-64"}[abi]
source=Path("android/app/src/main/jniLibs")/abi
lines=[]
with zipfile.ZipFile(apk) as z,tempfile.TemporaryDirectory() as td:
    libs=[n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
    assert libs and all(n.startswith(f"lib/{abi}/") for n in libs),libs
    for name in ("libgojni.so","libsingbox_exec.so","libengine_guard.so","libhev-socks5-tunnel.so"):
        member=f"lib/{abi}/{name}"
        raw=z.read(member); f=Path(td)/name;f.write_bytes(raw)
        hdr=subprocess.check_output(["readelf","-hW",str(f)],text=True)
        assert re.search(r"Machine:\s*"+re.escape(expected),hdr),name
        ph=subprocess.check_output(["readelf","-lW",str(f)],text=True)
        loads=[int(line.split()[-1],16) for line in ph.splitlines() if re.match(r"\s*LOAD\s",line)]
        assert loads and min(loads)>=16384,(abi,name,loads)
        if name in ("libsingbox_exec.so","libengine_guard.so"):
            assert raw== (source/name).read_bytes(),name+" packaged binary changed"
        msg=f"{abi} {name} ELF_16K_PASS {loads} SHA256 {hashlib.sha256(raw).hexdigest()} size={len(raw)}"
        print(msg);lines.append(msg)
Path(report).write_text("\n".join(lines)+"\n")
