#!/usr/bin/env python3
"""Check both expanded package trees and exact official core payloads."""
import pathlib,tarfile,io,hashlib,re
PIN={'aarch64_cortex-a53':('50b76cf4e7ccdb7101195843fc002852e57d964f5416cf10a5b80c5b7dd5d299',183),'x86_64':('583a9255e52249dcb47110975d66609a189760938a951fdcf7cd8057288b4475',62)}
PKG='tsubasa-openwrt-client'
ALLOWED_CONTROL={'./control','./conffiles','./files-sha256sum','./postinst','./prerm'}
DATA={'./etc/config/'+PKG,'./etc/init.d/'+PKG,'./usr/libexec/'+PKG+'/render.sh','./usr/libexec/'+PKG+'/yamabiko','./usr/share/'+PKG+'/LICENSE','./usr/share/'+PKG+'/NOTICE','./usr/share/'+PKG+'/PROVENANCE','./usr/share/'+PKG+'/README.md','./usr/share/'+PKG+'/THIRD-PARTY-LICENSES.txt'}
SECRET_PAT=re.compile(rb'-----BEGIN (?:[A-Z ]+ )?PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{30,}|AKIA[A-Z0-9]{16}|(?:password|psk)\s*[:=]\s*["\x27]?[a-fA-F0-9]{64}\b', re.I)
for arch,(binary_sha,machine) in PIN.items():
 p=pathlib.Path('dist')/f'{PKG}_310.34-3_{arch}.ipk'
 with tarfile.open(p,'r:gz') as outer:
  assert set(outer.getnames())=={'./debian-binary','./control.tar.gz','./data.tar.gz'}
  for n,allowed in [('control',ALLOWED_CONTROL),('data',DATA)]:
   with tarfile.open(fileobj=io.BytesIO(outer.extractfile('./'+n+'.tar.gz').read()),mode='r:gz') as t:
    members=[m for m in t.getmembers() if m.isfile()]; assert {m.name for m in members}==allowed and len(members)==len(allowed)
    for m in members:
     assert m.uid==m.gid==0 and m.mtime==0
     b=t.extractfile(m).read()
     if m.name.endswith('/yamabiko'):
      assert hashlib.sha256(b).hexdigest()==binary_sha and b[:4]==b'\x7fELF' and int.from_bytes(b[18:20],'little')==machine
      # Byte-identical official upstream binary, never augmented with private config.
      print(arch,'OFFICIAL_BINARY_SHA_MATCH',binary_sha)
     elif m.name.startswith('./usr/share/'):
      assert len(b)>0
     else:
      assert not SECRET_PAT.search(b),m.name
      if m.name=='./etc/config/'+PKG:
       for field in ('server','inner','dns'):assert ("option "+field+" ''").encode() in b
       assert b"option enabled '0'" in b
      if m.name=='./control':
       assert ('Architecture: '+arch).encode() in b and b'Depends: libc, procd, uci' in b
 print(arch,'EXPANDED_PACKAGE_ALLOWLIST_AND_NO_EMBEDDED_SECRET_PASS')
print('PRIVACY_STRUCTURAL_PASS')
