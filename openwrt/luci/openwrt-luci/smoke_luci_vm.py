#!/usr/bin/env python3
"""Actual OpenWrt x86-64 serial test, no production networking."""
import socket,time,re,sys,pathlib,os,hashlib,json,urllib.request,urllib.parse,shutil
sock=socket.socket(socket.AF_UNIX,socket.SOCK_STREAM)
for _ in range(60):
    try:sock.connect(sys.argv[1]);break
    except OSError:time.sleep(1)
else:raise RuntimeError("QEMU serial socket not ready")
sock.settimeout(.5)
log=pathlib.Path("luci-evidence/openwrt-vm.txt")
log.parent.mkdir(exist_ok=True)
def recv():
    try:return sock.recv(65536)
    except TimeoutError:return b""
def send(s):sock.sendall(s.encode())
def cmd(s,seconds=30,ok=True):
    marker="__MBF_RC_"+str(time.monotonic_ns())+"__"
    send(s+"; printf '\\n"+marker+"%s\\n' \"$?\"\n")
    end=time.monotonic()+seconds;out=b""
    while time.monotonic()<end:
        out+=recv();m=re.search(rb"\r?\n"+marker.encode()+rb"(\d+)\r?\n",out)
        if m:
            txt=out.decode(errors="replace")
            with log.open("a") as f:f.write(txt)
            if ok and int(m.group(1))!=0:raise RuntimeError("VM command failed: "+s[:100])
            return int(m.group(1)),txt
    with log.open("a") as f:f.write(out.decode(errors="replace"))
    raise RuntimeError("VM command timeout")
def mark(s):
    print("LUCI_VM_PASS "+s,flush=True)
    with log.open("a") as f:f.write("LUCI_VM_PASS "+s+"\n")
end=time.monotonic()+150;out=b""
while time.monotonic()<end:
    out+=recv()
    if b"Please press Enter" in out or re.search(rb"root@OpenWrt:.*# ",out):send("\n");break
else:
    log.write_bytes(out);raise RuntimeError("OpenWrt boot not ready")
time.sleep(2)
# Isolated VM setup and authenticated browser regression.
from playwright.sync_api import sync_playwright,expect
cmd("cat /etc/openwrt_release; opkg print-architecture; grep -F \"DISTRIB_RELEASE='24.10.1'\" /etc/openwrt_release")
mark("OpenWrt 24.10.1 x86_64 boot")
cmd("for i in $(seq 1 40); do ip link show br-lan >/dev/null 2>&1 && break; sleep 1; done; if ip link show br-lan >/dev/null 2>&1; then dev=br-lan; else dev=eth0; fi; ip link set \"$dev\" up && ip addr add 10.0.2.15/24 dev \"$dev\" && ip route replace default via 10.0.2.2 dev \"$dev\"",55)
# Pinned image already includes LuCI; its guest has no external feed access.
cmd("opkg list-installed | grep -E '^(luci-base|rpcd|uhttpd) '")
# Runner downloads only signed official package lists and dependency closure.
# The disposable guest independently verifies the original feed signatures.
cmd("grep -Eq '^option[[:space:]]+check_signature' /etc/opkg.conf && cp /etc/opkg/distfeeds.conf /tmp/alpha2-distfeeds.before && printf 'src/gz alpha2_base http://10.0.2.2:18081/feeds/base\\nsrc/gz alpha2_packages http://10.0.2.2:18081/feeds/packages\\n' >/etc/opkg/distfeeds.conf")
rc,out=cmd("opkg update",120)
assert out.count("Signature check passed.")>=2, "Guest did not verify both official feed signatures"
cmd("opkg install curl yq",120)
cmd("curl --version | grep -F UnixSockets && yq --version && grep -Eq '^option[[:space:]]+check_signature' /etc/opkg.conf")
mark("guest verified signed offline package feeds, curl UnixSockets and yq dependencies")
# Test-only HTTP loopback forwarding; no public access.
cmd("uci set uhttpd.main.redirect_https=0; uci commit uhttpd; /etc/init.d/uhttpd restart")
# Disposable authenticated admin password in the isolated VM only.
lab_pw='Tsubasa-LuCI-Fixture-2026'
def wait_for_prompt(pattern,seconds=15):
 end=time.monotonic()+seconds;out=b""
 while time.monotonic()<end:
  out+=recv()
  if re.search(pattern,out,re.I): return out
 raise RuntimeError("disposable password prompt timeout")
# Stock OpenWrt BusyBox has passwd but not chpasswd; exercise explicit interactive prompts.
send("passwd root; printf '\\n__FIXTURE_PASSWD_RC__%s\\n' \"$?\"\n")
wait_for_prompt(rb'new password:')
send(lab_pw+"\n")
wait_for_prompt(rb'retype password:|repeat password:')
send(lab_pw+"\n")
wait_for_prompt(rb'\r?\n__FIXTURE_PASSWD_RC__0\r?\n')
mark("disposable VM root password configured by passwd")
# Add a deliberately restricted login for negative ACL tests, only in the isolated VM.
cmd("uci set rpcd.lucifixture=login; uci set rpcd.lucifixture.username=fixtureviewer; uci set rpcd.lucifixture.password='$p$root'; uci add_list rpcd.lucifixture.read=luci-app-tsubasa-client; uci commit rpcd")
cmd("uci export network | sha256sum > /tmp/network.before; uci export firewall | sha256sum > /tmp/firewall.before; uci export dhcp | sha256sum > /tmp/dhcp.before; ip route show > /tmp/routes.before")
cmd("wget -O /tmp/base.ipk http://10.0.2.2:18081/tsubasa-openwrt-client_310.34-4_x86_64.ipk",60)
cmd("wget -O /tmp/luci.ipk http://10.0.2.2:18081/luci-app-tsubasa-client_0.1.1-1_all.ipk",60)
cmd("opkg install /tmp/base.ipk /tmp/luci.ipk && opkg list-installed | grep -E '^(tsubasa-openwrt-client|luci-app-tsubasa-client) '",45)
cmd("for i in $(seq 1 15); do ubus list | grep -Fxq tsubasa.client && break; sleep 1; done; ubus -v list tsubasa.client && ! pidof yamabiko")
mark("opkg installed base and companion; custom RPC registered; no automatic client start")
# No PSK exists yet; inspect both script stdout and direct ubus invocation. These are
# read-only methods, invoked only inside the disposable VM. Capture both failures too.
for method in ('status','settings','path_status'):
 for label,command in [('script',"printf '{}' | /usr/libexec/rpcd/tsubasa.client call "+method),('ubus',"ubus call tsubasa.client "+method+" '{}'")]:
  rc,out=cmd(command,15,ok=False)
  print("RPC_DIRECT "+label+" "+method+" rc="+str(rc)+" "+out[-1800:].replace('\\r',' '),flush=True)
# Assert script stdout is pure JSON, no merged stderr and no incidental jshn warning.
cmd("printf '{}' | /usr/libexec/rpcd/tsubasa.client call status > /tmp/tsb-status.out 2>/tmp/tsb-status.err; rc=$?; cat /tmp/tsb-status.out; test \"$rc\" = 0 && test ! -s /tmp/tsb-status.err && test \"$(jsonfilter -i /tmp/tsb-status.out -e '@.state')\" = stopped && test \"$(jsonfilter -i /tmp/tsb-status.out -e '@.ok')\" = true")
mark("direct stopped status shell emits only valid JSON")
URL='http://127.0.0.1:18082'
ZERO='0'*32
psk=hashlib.sha256(b'Tsubasa OpenWrt alpha synthetic fixture').hexdigest()
def rpc_raw(sid,obj,method,params={}):
 data=json.dumps({'jsonrpc':'2.0','id':1,'method':'call','params':[sid,obj,method,params]}).encode()
 with urllib.request.urlopen(urllib.request.Request(URL+'/ubus',data=data,headers={'Content-Type':'application/json'}),timeout=8) as r:
  a=json.loads(r.read())
 assert isinstance(a,dict) and a.get('jsonrpc')=='2.0' and a.get('id')==1, 'invalid JSON-RPC envelope'
 return a
def rpc(sid,obj,method,params={}):
 a=rpc_raw(sid,obj,method,params)
 assert 'error' not in a and isinstance(a.get('result'),list) and a['result'], 'expected valid ubus result array'
 return a['result']
def assert_denied(sid,obj,method,params={}):
 a=rpc_raw(sid,obj,method,params)
 # uHTTPd access gate uses JSON-RPC -32002; ubus permission-denied is status 6.
 e=a.get('error')
 expected_error=(isinstance(e,dict) and e.get('code')==-32002 and e.get('message')=='Access denied' and 'result' not in a)
 expected_status=(a.get('result')==[6] and 'error' not in a)
 assert expected_error or expected_status, f'expected permission denied: {obj}.{method}'
 # Only print actual verified deny envelope: expected shapes cannot contain a PSK/session.
 print('ACL_DENIAL '+obj+'.'+method+' '+json.dumps({'jsonrpc':a['jsonrpc'],'id':a['id'],**({'error':{'code':e['code'],'message':e['message']}} if expected_error else {'result':a['result']})}),flush=True)
for i in range(30):
 try:
  a=rpc(ZERO,'session','login',{'username':'root','password':lab_pw});break
 except Exception:time.sleep(1)
else:raise RuntimeError('LuCI HTTP ubus not reachable')
assert a and a[0]==0 and a[1].get('ubus_rpc_session')
admin=a[1]['ubus_rpc_session']
assert_denied(ZERO,'tsubasa.client','status')
assert_denied(ZERO,'tsubasa.client','path_status')
assert_denied(ZERO,'tsubasa.client','set_psk',{'psk':psk})
viewer=rpc(ZERO,'session','login',{'username':'fixtureviewer','password':lab_pw})
assert viewer and viewer[0]==0 and viewer[1].get('ubus_rpc_session')
viewer=viewer[1]['ubus_rpc_session']
def positive_probe(sid,label,method):
 a=rpc_raw(sid,'tsubasa.client',method)
 # Report actual ubus status and legal payload shape, no session or arbitrary data.
 r=a.get('result'); e=a.get('error')
 if isinstance(r,list) and r and isinstance(r[0],int):
  print('ACL_POSITIVE '+label+' '+method+' result_code='+str(r[0])+' keys='+str(sorted(r[1].keys()) if len(r)>1 and isinstance(r[1],dict) else []),flush=True)
 elif isinstance(e,dict):
  print('ACL_POSITIVE '+label+' '+method+' error_code='+str(e.get('code')),flush=True)
 return isinstance(r,list) and len(r)>1 and r[0]==0 and isinstance(r[1],dict) and r[1].get('ok') is True
viewer_status=positive_probe(viewer,'viewer','status')
assert positive_probe(viewer,'viewer','path_status')
admin_status=positive_probe(admin,'admin','status')
admin_settings=positive_probe(admin,'admin','settings')
assert_denied(viewer,'tsubasa.client','set_psk',{'psk':psk})
assert_denied(viewer,'tsubasa.client','start')
assert_denied(viewer,'uci','get',{'config':'network'})
assert_denied(viewer,'file','exec',{'command':'/bin/true','params':[]})
mark("HTTP ubus rejects anonymous and read-only writes; confined ACL")
assert viewer_status and admin_status and admin_settings, 'authorized status/settings RPC failed; see RPC_DIRECT and ACL_POSITIVE'
settings=rpc(admin,'tsubasa.client','settings'); status=rpc(admin,'tsubasa.client','status')
assert settings[0]==0 and status[0]==0
assert psk not in json.dumps(settings) and psk not in json.dumps(status)
assert rpc(admin,'tsubasa.client','path_status')==[0,{'ok':True,'source':'unavailable','paths':[]}]
mark("settings/status do not return PSK")

browser_path=shutil.which('google-chrome') or shutil.which('chromium') or shutil.which('chromium-browser')
assert browser_path, 'No installed browser'
with sync_playwright() as pw:
 browser=pw.chromium.launch(executable_path=browser_path,headless=True,args=['--no-sandbox','--disable-dev-shm-usage'])
 page=browser.new_page(viewport={'width':1280,'height':1000},device_scale_factor=1,locale='en-US')
 errs=[]; secret_response=[]; secret_console=[]
 page.on('pageerror',lambda error:errs.append(str(error)))
 page.on('console',lambda m:secret_console.append(True) if psk in m.text else None)
 def inspect_response(r):
  if '/ubus' in r.url:
   try:
    if psk in r.text():secret_response.append(True)
   except Exception:pass
 page.on('response',inspect_response)
 path=URL+'/cgi-bin/luci/admin/services/tsubasa-client'
 page.goto(path,wait_until='domcontentloaded')
 page.locator('input[name=luci_username]').fill('root')
 page.locator('input[name=luci_password]').fill(lab_pw)
 # Stock LuCI bootstrap 2ac26e5 puts a type-less "Log in" button outside form;
 # its real browser click callback submits form. Wait for the actual POST.
 try:
  with page.expect_navigation(wait_until='domcontentloaded',timeout=30000):
   page.get_by_role('button',name='Log in',exact=True).click(timeout=10000)
  expect(page.locator('#tsubasa-client-dashboard')).to_be_visible(timeout=30000)
 except Exception:
  print("BROWSER_LOGIN_DIAG path="+urllib.parse.urlsplit(page.url).path+" login_fields="+str(page.locator('input[name=luci_password]').count())+" dashboard="+str(page.locator('#tsubasa-client-dashboard').count())+" js_errors="+str(len(errs)),flush=True)
  raise
 expect(page.locator('#tsb-state')).to_have_text('Stopped')
 expect(page.locator('#tsb-psk')).to_have_attribute('type','password')
 expect(page.locator('#tsb-psk')).to_have_value('')
 mark("authenticated real LuCI dashboard rendered; default stopped; masked PSK input")
 page.screenshot(path='luci-evidence/luci-dashboard-synthetic-stopped.png',full_page=True)
 page.locator('#tsb-start').click()
 expect(page.locator('#tsb-message')).to_contain_text('rejected')
 # Actual browser local YAML import: reject, preview and explicitly load; never auto-enable.
 page.locator('#tsb-yaml-text').fill('proxies:\n  - name: Invalid\n    type: tsubasa\n    server: 999.0.0.1\n')
 page.get_by_role('button',name='Preview pasted YAML').click()
 expect(page.locator('#tsb-import-note')).to_contain_text('Import rejected')
 yaml_fixture='proxies:\n  - name: Synthetic fixture\n    type: tsubasa\n    server: 10.0.2.2\n    port: 15300\n    password: '+psk+'\n    inner: 10.9.0.2/24\n    dns: 10.9.0.1\n    paths: 4\n    udp-streams: false\n'
 page.locator('#tsb-yaml-text').fill(yaml_fixture)
 page.get_by_role('button',name='Preview pasted YAML').click()
 expect(page.locator('#tsb-import-note')).to_contain_text('1 compatible Tsubasa')
 expect(page.locator('#tsb-server')).to_have_value('')
 page.get_by_role('button',name='Load fields for review').click()
 expect(page.locator('#tsb-server')).to_have_value('10.0.2.2')
 expect(page.locator('#tsb-psk')).to_have_value(psk)
 expect(page.locator('#tsb-enabled')).not_to_be_checked()
 cmd("test \"$(uci -q get tsubasa-openwrt-client.main.enabled)\" = 0 && test -z \"$(uci -q get tsubasa-openwrt-client.main.server)\" && ! test -f /etc/tsubasa-openwrt-client/psk && ! pidof yamabiko")
 mark("browser YAML rejected malformed, previewed and loaded valid fixture without config write or auto-connect")
 page.locator('#tsb-enabled').check()
 page.locator('#tsb-server').fill('bad')
 page.locator('#tsb-inner').fill('10.9.0.2/24')
 page.locator('#tsb-dns').fill('10.9.0.1')
 page.locator('#tsb-save').click()
 expect(page.locator('#tsb-message')).to_contain_text('rejected')
 page.locator('#tsb-server').fill('10.0.2.2')
 page.locator('#tsb-port').fill('15300')
 page.locator('#tsb-socks_port').fill('1089')
 page.locator('#tsb-paths').fill('4')
 page.locator('#tsb-save').click()
 expect(page.locator('#tsb-message')).to_contain_text('Settings saved')
 expect(page.locator('#tsb-state')).to_have_text('Stopped')
 cmd("test \"$(uci -q get tsubasa-openwrt-client.main.enabled)\" = 1 && test \"$(uci -q get tsubasa-openwrt-client.main.server)\" = 10.0.2.2 && ! pidof yamabiko")
 mark("browser configuration validation and save observed; Save did not start")
 page.locator('#tsb-psk').fill('not-hex')
 page.locator('#tsb-save-psk').click()
 expect(page.locator('#tsb-message')).to_contain_text('rejected')
 expect(page.locator('#tsb-psk')).to_have_value('')
 page.locator('#tsb-psk').fill(psk)
 page.locator('#tsb-save-psk').click()
 expect(page.locator('#tsb-message')).to_contain_text('New PSK stored')
 expect(page.locator('#tsb-psk')).to_have_value('')
 expect(page.locator('#tsb-credential')).to_have_text('Configured (not displayed)')
 cmd("test \"$(ls -ldn /etc/tsubasa-openwrt-client/psk | awk '{print $1\":\"$3}')\" = -rw-------:0 && test -z \"$(find /etc/tsubasa-openwrt-client -name '.request.*')\"")
 expected=hashlib.sha256((psk+'\n').encode()).hexdigest()
 cmd("echo '"+expected+"  /etc/tsubasa-openwrt-client/psk' | sha256sum -c -")
 assert psk not in json.dumps(rpc(admin,'tsubasa.client','settings'))
 assert psk not in json.dumps(rpc(admin,'tsubasa.client','status'))
 assert not secret_response and not secret_console
 mark("write-only PSK masked, never returned or logged in browser; fixed root0600 file and request cleanup verified")
 page.locator('#tsb-apply').click()
 expect(page.locator('#tsb-message')).to_contain_text('Apply requested')
 expect(page.locator('#tsb-state')).to_have_text('Stopped')
 page.locator('#tsb-start').click()
 expect(page.locator('#tsb-message')).to_contain_text('Start requested')
 expect(page.locator('#tsb-state')).to_have_text('Local SOCKS service ready',timeout=30000)
 cmd("netstat -lnt | grep '127.0.0.1:1089' && ! netstat -lnt | grep -E '0.0.0.0:1089|:::1089' && pidof yamabiko")
 cmd("p=$(pidof yamabiko); test \"$(awk '$1==\"Uid:\"{print $2}' /proc/$p/status)\" = \"$(id -u tsubasa-openwrt-client)\"")
 cmd("! wget -T 3 -O /tmp/direct http://198.18.0.1:18080/",15)
 cmd("wget -O /tmp/socks_probe http://10.0.2.2:18081/socks_probe && chmod 700 /tmp/socks_probe && /tmp/socks_probe",40)
 mark("browser Start -> actual loopback nonroot SOCKS TCP transfer; direct fixture blocked")
 # Verify the live, fixed-socket native four-path RPC and browser presentation.
 cmd("d=/var/run/tsubasa-openwrt-client; test -S $d/control/status.sock && ls -ldn $d/control/status.sock $d/control $d/config.toml")
 cmd("d=/var/run/tsubasa-openwrt-client; test \"$(ls -ldn $d/control/status.sock | awk '{print $1\":\"$3}')\" = \"srw-------:$(id -u tsubasa-openwrt-client)\"")
 cmd("d=/var/run/tsubasa-openwrt-client; test \"$(ls -ldn $d/control | awk '{print $1\":\"$3}')\" = \"drwx------:$(id -u tsubasa-openwrt-client)\"")
 cmd("d=/var/run/tsubasa-openwrt-client; test \"$(ls -ldn $d/config.toml | awk '{print $1\":\"$3}')\" = \"-r--------:$(id -u tsubasa-openwrt-client)\"")
 # Compare actual core status through the same socket to the confined RPC projection.
 rc, native_diag = cmd("curl -q -fsS --unix-socket /var/run/tsubasa-openwrt-client/control/status.sock --max-time 3 http://localhost/status | yq -p=json -o=json -I=0 '.paths | map({\"id\": .id, \"rtt_ms\": .rtt_ms, \"sent\": .sent, \"received\": .received, \"active\": .active, \"dead\": .dead})' -",15,ok=False)
 print("NATIVE_PROJECTION_DIAG",rc,native_diag[-1800:],flush=True)
 for attempt in range(25):
  m=rpc(admin,'tsubasa.client','path_status')
  assert m[0]==0 and isinstance(m[1],dict), 'path_status must return JSON object'
  paths=m[1].get('paths',[])
  if attempt in (0,24):
   print("NATIVE_RPC_DIAG", json.dumps({"ok": m[1].get("ok"),"source":m[1].get("source"),"paths":[{k:p.get(k) for k in ("id","rtt_ms","sent","received","active","dead")} for p in paths]}),flush=True)
  # Millisecond resolution may report valid 0ms on the isolated loopback fixture.
  # Still require actual sampled activity, four unique rows and numeric native RTT.
  if m[1].get('source')=='native' and len(paths)==4 and any(type(x.get('rtt_ms')) is int and x['rtt_ms']>=0 and type(x.get('sent')) is int and x['sent']>0 and type(x.get('received')) is int and x['received']>0 for x in paths): break
  time.sleep(1)
 else: raise AssertionError('native RTT and actual packet activity not sampled')
 assert set(m[1])=={'ok','source','paths'}
 allowed={'id','active','active_in','dead','rtt_ms','sent','received','loss','loss_in'}
 assert all(set(p)==allowed for p in paths) and len({p['id'] for p in paths})==4
 assert psk not in json.dumps(m)
 assert rpc(viewer,'tsubasa.client','path_status')[0]==0
 expect(page.get_by_text('Live native Yamabiko measurements',exact=False)).to_be_visible(timeout=15000)
 expect(page.locator('#tsubasa-client-dashboard tbody tr')).to_have_count(4)
 mark("native Unix owner-only socket and real four-path RTT, row schema and authenticated LuCI display verified")

 page.evaluate('window.scrollTo(0, 0)')
 page.wait_for_timeout(350)
 page.screenshot(path='luci-evidence/luci-dashboard-synthetic-running.png',full_page=False)
 assert psk not in page.content()
 page.locator('#tsb-apply').click()
 expect(page.locator('#tsb-message')).to_contain_text('Apply requested')
 expect(page.locator('#tsb-state')).to_have_text('Local SOCKS service ready',timeout=30000)
 page.locator('#tsb-stop').click()
 expect(page.locator('#tsb-message')).to_contain_text('Stop requested')
 expect(page.locator('#tsb-state')).to_have_text('Stopped',timeout=30000)
 cmd("for i in $(seq 1 10); do ! pidof yamabiko && break; sleep 1; done; ! pidof yamabiko && test ! -e /var/run/tsubasa-openwrt-client/config.toml && ! netstat -lnt | grep '127.0.0.1:1089'",20)
 mark("browser Apply/Stop observed; runtime credential cleanup and service stop")
 assert rpc(admin,'tsubasa.client','path_status')==[0,{'ok':True,'source':'unavailable','paths':[]}]
 expect(page.get_by_text('Live native Yamabiko measurements',exact=False)).to_have_count(0,timeout=15000)
 mark("stopped path telemetry unavailable, not stale")
 assert not secret_response and not secret_console and not any(psk in x for x in errs)
 browser.close()
cmd("test \"$(uci export network | sha256sum)\" = \"$(cat /tmp/network.before)\" && test \"$(uci export firewall | sha256sum)\" = \"$(cat /tmp/firewall.before)\" && test \"$(uci export dhcp | sha256sum)\" = \"$(cat /tmp/dhcp.before)\" && test \"$(ip route show)\" = \"$(cat /tmp/routes.before)\"")
mark("system network, firewall, DHCP, routes unchanged")
cmd("opkg remove luci-app-tsubasa-client && opkg list-installed | grep '^tsubasa-openwrt-client ' && test -f /etc/tsubasa-openwrt-client/psk && ! pidof yamabiko",45)
cmd("for i in $(seq 1 10); do ! ubus list | grep -Fxq tsubasa.client && break; sleep 1; done; ! ubus list | grep -Fxq tsubasa.client")
mark("companion uninstall preserves base client and operator PSK; RPC removed")
print("LUCI_ACTUAL_VM_BROWSER_ALL_PASS",flush=True)
