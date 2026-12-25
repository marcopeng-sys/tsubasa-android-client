#!/usr/bin/env python3
from pathlib import Path
import io, tarfile, re, json
pkg=Path("dist/luci-app-tsubasa-client_0.1.1-1_all.ipk")
source=Path("luci/openwrt-luci")
files=source/"files"
expected={"./"+p.relative_to(files).as_posix() for p in files.rglob("*") if p.is_file() and not p.relative_to(files).as_posix().startswith("CONTROL/")}
expected|={"./usr/share/luci-app-tsubasa-client/LICENSE","./usr/share/luci-app-tsubasa-client/NOTICE"}
bad=re.compile(rb"-----BEGIN (?:[A-Z ]+ )?PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{30,}|AKIA[A-Z0-9]{16}|(?:password|psk)\s*[:=]\s*[\x27\x22]?[a-fA-F0-9]{64}\b",re.I)
with tarfile.open(pkg,"r:gz") as outer:
 assert set(outer.getnames())=={"./debian-binary","./control.tar.gz","./data.tar.gz"}
 with tarfile.open(fileobj=io.BytesIO(outer.extractfile("./data.tar.gz").read())) as p:
  members=[m for m in p.getmembers() if m.isfile()]
  assert set(m.name for m in members)==expected
  for m in members:
   b=p.extractfile(m).read()
   assert m.uid==0 and m.gid==0 and m.mtime==0
   assert not bad.search(b), m.name
   if not m.name.startswith("./usr/share/luci-app-tsubasa-client/"):
    assert b==(files/m.name[2:]).read_bytes(), m.name
  acl=json.loads(p.extractfile("./usr/share/rpcd/acl.d/luci-app-tsubasa-client.json").read())
  acl=acl["luci-app-tsubasa-client"]
  assert acl["read"]["ubus"]["tsubasa.client"]==["status","settings","path_status"]
  assert acl["write"]["ubus"]["tsubasa.client"]==["save_settings","set_psk","start","apply","stop"]
 with tarfile.open(fileobj=io.BytesIO(outer.extractfile("./control.tar.gz").read())) as p:
  assert p.extractfile("./control").read().count(b"Depends: luci-base, rpcd, uci, jshn, curl, yq, tsubasa-openwrt-client (>= 310.34-4)")==1
print("LUCI_PACKAGE_EXACT_ALLOWLIST_AND_ACL_PASS")
