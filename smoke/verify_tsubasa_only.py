import sys,zipfile,hashlib,struct
apk,abi=sys.argv[1:3]
with zipfile.ZipFile(apk) as z:
 n=[s for s in z.namelist() if s.startswith('lib/') and s.endswith('.so')]
 assert n==[f'lib/{abi}/libgojni.so'],('unexpected native libs',n)
 b=z.read(n[0]); assert b[:4]==b'\x7fELF' and b[4:6]==b'\x02\x01'
 _,_,_,_,_,phoff,_,_,_,phsize,phnum,_,_,_=struct.unpack_from('<16sHHIQQQIHHHHHH',b)
 # PT_LOAD p_align plus offset/virtual address congruency.
 align=[]
 for i in range(phnum):
  t,flags,off,addr,paddr,filesz,memsz,a=struct.unpack_from('<IIQQQQQQ',b,phoff+i*phsize)
  if t==1: assert a>=16384 and (addr-off)%16384==0;align.append(a)
 assert align
 dex=b''.join(z.read(s) for s in z.namelist() if s.startswith('classes') and s.endswith('.dex'))
 for token in (b'ProxyCore',b'libsingbox_exec.so',b'libengine_guard.so',b'hev.htproxy'):
  assert token not in dex, token
 required=['assets/licenses/generated/LICENSE','assets/licenses/generated/NOTICE',
 'assets/licenses/generated/THIRD_PARTY_NOTICES.md','assets/licenses/generated/yamabiko-NOTICE.txt','assets/licenses/generated/tsubasa-NOTICE.txt',
 'assets/licenses/generated/SagerNet-gvisor-LICENSE.txt','assets/licenses/generated/google-btree-LICENSE.txt','assets/licenses/generated/golang-go-LICENSE.txt','assets/licenses/generated/golang-mobile-LICENSE.txt','assets/licenses/SnakeYAML-LICENSE.txt']
 assert all(x in z.namelist() for x in required),[x for x in required if x not in z.namelist()]
 print('TSUBASA_ONLY_NATIVE_ELF_16K_PASS',abi,hashlib.sha256(b).hexdigest(),len(b),align)
 print('NO_MIXED_ENGINE_NATIVE_OR_DEX_PASS')
 print('REQUIRED_NOTICE_ASSETS_PASS', len(required))
