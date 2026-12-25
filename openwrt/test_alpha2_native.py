#!/usr/bin/env python3
"""Local-loopback native transport fixture; no VPS traffic, no real credential."""
import pathlib,tarfile,io,gzip,hashlib,tempfile,subprocess,socket,os,time,json,re,signal,threading
D=pathlib.Path(__file__).resolve().parent
p=D/'dist/tsubasa-openwrt-client_310.34-4_x86_64.ipk'
server=pathlib.Path(os.environ['TSUBASA_SYNTHETIC_SERVER'])
with tarfile.open(p) as t:
 with tarfile.open(fileobj=io.BytesIO(t.extractfile('./data.tar.gz').read())) as f:
  raw=f.extractfile('./usr/libexec/tsubasa-openwrt-client/yamabiko').read()
  assert hashlib.sha256(raw).hexdigest()=='583a9255e52249dcb47110975d66609a189760938a951fdcf7cd8057288b4475'
with tempfile.TemporaryDirectory(prefix='owta2-',dir='/tmp') as td:
 w=pathlib.Path(td); exe=w/'yamabiko';exe.write_bytes(raw);exe.chmod(0o555); (w/'control').mkdir(mode=0o700)
 def reserve_udp():
  s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM);s.bind(('127.0.0.1',0));return s,s.getsockname()[1]
 s,port=reserve_udp();s.close();up,up_port=reserve_udp();up.settimeout(.25);tcp=socket.socket();tcp.bind(('127.0.0.1',0));socks_port=tcp.getsockname()[1];tcp.close()
 pw=hashlib.sha256(b'Public alpha.2 loopback synthetic-only credential').hexdigest()
 cfg=w/'config.toml';cfg.write_text(f'mode = "proxy"\nsocks-listen = "127.0.0.1:{socks_port}"\ncontrol = "unix:control/status.sock"\npassword = "{pw}"\nexits = ["main=127.0.0.1:{port}"]\nactive = "main"\ntun-addr = "10.9.0.2/24"\ntransport = "udp"\npaths = 4\n[fec]\nenabled = true\n[obfs]\nenabled = true\n[apps]\nsmart-dns = "10.9.0.1"\n[route]\ndomestic = "none"\nipv6 = "block"\n[streams]\ntcp = true\nudp = false\n');cfg.chmod(0o400)
 env=os.environ.copy();env['TSUBASA_PASSWORD']=pw
 with (w/'server.log').open('wb') as sl,(w/'client.log').open('wb') as cl:
  sp=subprocess.Popen([str(server),'-listen',f'127.0.0.1:{port}','-upstream',f'127.0.0.1:{up_port}','-fec','-obfs'],env=env,stdout=sl,stderr=sl);cp=None
  try:
   time.sleep(.3);assert sp.poll() is None
   cp=subprocess.Popen([str(exe),'-config',str(cfg)],stdout=cl,stderr=cl)
   sock=w/'control/status.sock'; status=None
   for i in range(25):
    if cp.poll() is not None:
      print((w/'client.log').read_text(errors='replace')[-3000:].replace(pw,'<synthetic>'));print((w/'server.log').read_text(errors='replace')[-2000:].replace(pw,'<synthetic>'));raise AssertionError('native client exited')
    if sock.exists():
     proc=subprocess.run(['curl','-q','-fsS','--unix-socket',str(sock),'--max-time','2','http://localhost/status'],capture_output=True)
     if proc.returncode==0:
      status=json.loads(proc.stdout);rows=status.get('paths') or []
      if len(rows)==4 and any(p.get('rtt_ms',0)>0 or p.get('sent',0)>0 for p in rows): break
    time.sleep(1)
   assert status is not None and len(status.get('paths',[]))==4, 'native status path count not established'
   assert sock.stat().st_mode & 0o777==0o600,'control socket not owner-only'
   assert pw not in json.dumps(status),'status contained synthetic credential'
   print('PASS native x86 Yamabiko local Unix status, owner-only socket; actual four-path telemetry')
   print(json.dumps([{k:p[k] for k in ('id','active','active_in','dead','rtt_ms','sent','received','loss','loss_in') if k in p} for p in status['paths']],indent=2))
  finally:
   for proc in (cp,sp):
    if proc and proc.poll() is None:
     proc.terminate()
     try:proc.wait(3)
     except subprocess.TimeoutExpired:proc.kill();proc.wait()
   up.close()
