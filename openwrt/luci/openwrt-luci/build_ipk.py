#!/usr/bin/env python3
"""Deterministic architecture-independent LuCI companion IPK, no bundled native/core secrets."""
import argparse,pathlib,tarfile,gzip,io,hashlib,json
BASE=pathlib.Path(__file__).resolve().parent
NAME='luci-app-tsubasa-client'
VERSION='0.1.1-1'
def sha(b):return hashlib.sha256(b).hexdigest()
def tgz(mapping,dirs=False):
 b=io.BytesIO()
 with gzip.GzipFile(fileobj=b,mode='wb',mtime=0,filename='') as g:
  with tarfile.open(fileobj=g,mode='w',format=tarfile.GNU_FORMAT) as t:
   if dirs:
    ds={str(p) for name in mapping for p in pathlib.PurePosixPath(name).parents if str(p)!='.'}
    for name in sorted(ds,key=lambda x:(x.count('/'),x)):
     m=tarfile.TarInfo('./'+name+'/');m.type=tarfile.DIRTYPE;m.mode=0o755;m.mtime=0;m.uid=m.gid=0;t.addfile(m)
   for name,(data,mode) in sorted(mapping.items()):
    m=tarfile.TarInfo('./'+name);m.size=len(data);m.mode=mode;m.mtime=0;m.uid=m.gid=0
    t.addfile(m,io.BytesIO(data))
 return b.getvalue()
def main(out):
 data={};ctl={}
 for p in (BASE/'files').rglob('*'):
  if not p.is_file():continue
  n=p.relative_to(BASE/'files').as_posix(); b=p.read_bytes()
  if n.startswith('CONTROL/'):ctl[n.split('/',1)[1]]=(b,0o755)
  else:data[n]=(b,0o755 if n.startswith('usr/libexec/rpcd/') else 0o644)
 for p in (BASE/'LICENSE',BASE/'NOTICE'):
  data['usr/share/'+NAME+'/'+p.name]=(p.read_bytes(),0o644)
 ctl['control']=(f"""Package: {NAME}
Version: {VERSION}
Architecture: all
Depends: luci-base, rpcd, uci, jshn, curl, yq, tsubasa-openwrt-client (>= 310.34-4)
Installed-Size: {sum(len(b) for b,_ in data.values())}
Section: luci
Priority: optional
License: PolyForm-Noncommercial-1.0.0
Maintainer: Independent Tsubasa OpenWrt Client contributors
Description: Authenticated LuCI companion for the existing Tsubasa OpenWrt client
""".encode(),0o644)
 ctl['files-sha256sum']=(b''.join(f'{sha(b)}  /{n}\n'.encode() for n,(b,_) in sorted(data.items())),0o644)
 ipk=tgz({'debian-binary':(b'2.0\n',0o644),'control.tar.gz':(tgz(ctl),0o644),'data.tar.gz':(tgz(data,True),0o644)})
 out.mkdir(parents=True,exist_ok=True);p=out/f'{NAME}_{VERSION}_all.ipk';p.write_bytes(ipk)
 with tarfile.open(p,'r:gz') as t:
  with tarfile.open(fileobj=io.BytesIO(t.extractfile('./data.tar.gz').read()),mode='r:gz') as d:
   assert {m.name for m in d.getmembers() if m.isfile()}=={'./'+n for n in data}
   assert d.getmember('./usr/libexec/rpcd/tsubasa.client').mode==0o755
 print(p.name,len(ipk),sha(ipk))
if __name__=='__main__':
 p=argparse.ArgumentParser();p.add_argument('out',type=pathlib.Path);main(p.parse_args().out)
