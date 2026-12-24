#!/usr/bin/env python3
"""Create deterministic OpenWrt 24.10 gzip-tar IPK from verified upstream archive."""
import argparse, pathlib, tarfile, hashlib, gzip, io, stat, shutil
BASE=pathlib.Path(__file__).resolve().parent
PIN={"aarch64_cortex-a53":("arm64","4f4c5a6ebe949172ccf3976f0f8ec9bf37c2eef3d6d0b08168e87840392ecce4",183),
     "x86_64":("amd64","22bccc34b1a248f51e61197b3fb5535a24cc15762bea4b65c825f2a6f17d92ad",62)}
def digest(data): return hashlib.sha256(data).hexdigest()
def tgz(mapping, include_dirs=False):
    b=io.BytesIO()
    with gzip.GzipFile(fileobj=b,mode="wb",mtime=0,filename="") as g:
        with tarfile.open(fileobj=g,mode="w",format=tarfile.GNU_FORMAT) as t:
            if include_dirs:
                directories=set()
                for path in mapping:
                    directories.update(str(x) for x in pathlib.PurePosixPath(path).parents if str(x)!=".")
                for name in sorted(directories,key=lambda x:(x.count("/"),x)):
                    d=tarfile.TarInfo("./"+name+"/");d.type=tarfile.DIRTYPE;d.mode=0o755;d.uid=d.gid=0;d.mtime=0;t.addfile(d)
            for name,(data,mode) in sorted(mapping.items()):
                f=tarfile.TarInfo("./"+name);f.size=len(data);f.mode=mode;f.uid=f.gid=0;f.mtime=0
                t.addfile(f,io.BytesIO(data))
    return b.getvalue()
def build(arch,archive,out):
    abi,pinned,machine=PIN[arch]
    raw=archive.read_bytes()
    assert digest(raw)==pinned,"Upstream archive SHA mismatch"
    with tarfile.open(fileobj=io.BytesIO(raw),mode="r:gz") as t:
        def member(name):
            x=[m for m in t.getmembers() if m.isfile() and pathlib.PurePosixPath(m.name).name==name]
            assert len(x)==1,name
            return t.extractfile(x[0]).read()
        binary=member("yamabiko")
        license_data=member("LICENSE")
        notice=member("NOTICE")
        extras={}
        for name in ("THIRD-PARTY-LICENSES.txt","README.md"):
            matches=[m for m in t.getmembers() if m.isfile() and pathlib.PurePosixPath(m.name).name==name]
            if len(matches)==1:extras[name]=(t.extractfile(matches[0]).read(),0o644)
    assert binary[:4]==b"\x7fELF" and binary[4:6]==b"\x02\x01" and int.from_bytes(binary[18:20],"little")==machine
    # Static executable: no PT_INTERP, no dynamic loader dependency.
    phoff=int.from_bytes(binary[32:40],"little");entsz=int.from_bytes(binary[54:56],"little");n=int.from_bytes(binary[56:58],"little")
    assert all(int.from_bytes(binary[phoff+i*entsz:phoff+i*entsz+4],"little")!=3 for i in range(n)),"Executable requires interpreter"
    files={}
    controls={}
    for p in (BASE/"files").rglob("*"):
        if not p.is_file():continue
        path=p.relative_to(BASE/"files").as_posix()
        if path.startswith("CONTROL/"):controls[path.split("/",1)[1]]=(p.read_bytes(),0o644 if path.endswith("conffiles") else 0o755)
        else:files[path]=(p.read_bytes(),0o755 if path.endswith(".sh") or path.startswith("etc/init.d/") else 0o644)
    files["usr/libexec/tsubasa-openwrt-client/yamabiko"]=(binary,0o755)
    files["usr/share/tsubasa-openwrt-client/LICENSE"]=(license_data,0o644)
    files["usr/share/tsubasa-openwrt-client/NOTICE"]=(notice,0o644)
    for name,v in extras.items():files["usr/share/tsubasa-openwrt-client/"+name]=v
    files["usr/share/tsubasa-openwrt-client/PROVENANCE"]=(f"Yamabiko v310.34 official Linux {abi} archive SHA256 {pinned}\nBinary SHA256 {digest(binary)}\nUpstream source commit 90e58af184911a80f76281f2c586c2ca544f3592\nPolyForm Noncommercial License; noncommercial use only.\n".encode(),0o644)
    payload=tgz(files,include_dirs=True)
    size=sum(len(data) for data,_ in files.values())
    control=f"""Package: tsubasa-openwrt-client
Version: 310.34-3
Architecture: {arch}
Depends: libc, procd, uci
Require-User: tsubasa-openwrt-client:tsubasa-openwrt-client
Installed-Size: {size}
Section: net
Priority: optional
License: PolyForm-Noncommercial-1.0.0
Maintainer: Independent Tsubasa OpenWrt Client contributors
Description: Independent Tsubasa OpenWrt loopback SOCKS5 client, disabled by default
"""
    controls["control"]=(control.encode(),0o644)
    controls["files-sha256sum"]=(b"".join(f"{digest(data)}  /{name}\n".encode() for name,(data,_) in sorted(files.items())),0o644)
    ipk=tgz({"debian-binary":(b"2.0\n",0o644),"control.tar.gz":(tgz(controls),0o644),"data.tar.gz":(payload,0o644)})
    out.mkdir(parents=True,exist_ok=True);p=out/f"tsubasa-openwrt-client_310.34-3_{arch}.ipk";p.write_bytes(ipk)
    print(f"{p.name} bytes={len(ipk)} SHA256={digest(ipk)} ELF_SHA256={digest(binary)} Installed-Size={size}")
    # Independently parse actual package nesting and expected key files.
    with tarfile.open(p,"r:gz") as outer:
        assert set(outer.getnames())=={"./debian-binary","./control.tar.gz","./data.tar.gz"}
        with tarfile.open(fileobj=io.BytesIO(outer.extractfile("./data.tar.gz").read()),mode="r:gz") as inner:
            assert inner.getmember("./usr/libexec/tsubasa-openwrt-client").isdir()
            assert inner.getmember("./usr/share/tsubasa-openwrt-client").isdir()
            assert inner.extractfile("./usr/libexec/tsubasa-openwrt-client/yamabiko").read()==binary
            assert "option enabled '0'" in inner.extractfile("./etc/config/tsubasa-openwrt-client").read().decode()
    return p
if __name__=="__main__":
    p=argparse.ArgumentParser();p.add_argument("arch",choices=PIN);p.add_argument("archive",type=pathlib.Path);p.add_argument("out",type=pathlib.Path);a=p.parse_args();build(a.arch,a.archive,a.out)
