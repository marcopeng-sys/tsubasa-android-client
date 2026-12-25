#!/usr/bin/env python3
"""Actual OpenWrt x86-64 serial test, no production networking."""
import socket,time,re,sys,pathlib,os,hashlib
sock=socket.socket(socket.AF_UNIX,socket.SOCK_STREAM)
for _ in range(60):
    try:sock.connect(sys.argv[1]);break
    except OSError:time.sleep(1)
else:raise RuntimeError("QEMU serial socket not ready")
sock.settimeout(.5)
log=pathlib.Path("ipk-evidence/openwrt-vm.txt")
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
    print("OPENWRT_VM_PASS "+s,flush=True)
    with log.open("a") as f:f.write("OPENWRT_VM_PASS "+s+"\n")
end=time.monotonic()+150;out=b""
while time.monotonic()<end:
    out+=recv()
    if b"Please press Enter" in out or re.search(rb"root@OpenWrt:.*# ",out):send("\n");break
else:
    log.write_bytes(out);raise RuntimeError("OpenWrt boot not ready")
time.sleep(2)
cmd("cat /etc/openwrt_release; opkg print-architecture; grep -F \"DISTRIB_RELEASE='24.10.1'\" /etc/openwrt_release")
mark("actual OpenWrt 24.10.1 x86_64 boot")
# Isolated VM LAN host bridge; never changes user's router.
cmd("for i in $(seq 1 40); do ip link show br-lan >/dev/null 2>&1 && break; sleep 1; done; ip link show; if ip link show br-lan >/dev/null 2>&1; then dev=br-lan; else dev=eth0; fi; ip link set \"$dev\" up && ip addr add 10.0.2.15/24 dev \"$dev\" && ip route replace default via 10.0.2.2 dev \"$dev\"",55)
cmd("wget -O /tmp/pkg.ipk http://10.0.2.2:18081/tsubasa-openwrt-client_310.34-4_x86_64.ipk",60)
cmd("uci export network | sha256sum > /tmp/network.before; uci export firewall | sha256sum > /tmp/firewall.before; uci export dhcp | sha256sum > /tmp/dhcp.before; ip route show > /tmp/routes.before")
cmd("opkg install /tmp/pkg.ipk && opkg list-installed | grep '^tsubasa-openwrt-client ' && id tsubasa-openwrt-client")
cmd("test \"$(uci -q get tsubasa-openwrt-client.main.enabled)\" = 0 && test \"$(uci -q get tsubasa-openwrt-client.main.server)\" = \"\" && test \"$(uci -q get tsubasa-openwrt-client.main.inner)\" = \"\" && test \"$(uci -q get tsubasa-openwrt-client.main.dns)\" = \"\"")
cmd("test -x /usr/libexec/tsubasa-openwrt-client/yamabiko && test -x /usr/libexec/tsubasa-openwrt-client/render.sh && test -s /usr/share/tsubasa-openwrt-client/LICENSE && test -s /usr/share/tsubasa-openwrt-client/NOTICE")
cmd("! pidof yamabiko && ! /etc/init.d/tsubasa-openwrt-client enabled")
cmd("echo '583a9255e52249dcb47110975d66609a189760938a951fdcf7cd8057288b4475  /usr/libexec/tsubasa-openwrt-client/yamabiko' | sha256sum -c - && /usr/libexec/tsubasa-openwrt-client/yamabiko -version | grep 310.34")
mark("opkg install exact binary/default disabled/dedicated user")
cmd("test \"$(ls -ldn /etc/tsubasa-openwrt-client | awk '{print $1\":\"$3}')\" = drwx------:0 && uci set tsubasa-openwrt-client.main.enabled=1 && uci set tsubasa-openwrt-client.main.server=10.0.2.2 && uci set tsubasa-openwrt-client.main.inner=10.9.0.2/24 && uci set tsubasa-openwrt-client.main.dns=10.9.0.1 && uci commit tsubasa-openwrt-client")
cmd("/etc/init.d/tsubasa-openwrt-client start || true; sleep 1; ! pidof yamabiko")
mark("missing protected PSK fails closed")
# Deterministic synthetic PSK ONLY, not user data. Fixture never reaches production.
psk=hashlib.sha256(b"Tsubasa OpenWrt alpha synthetic fixture").hexdigest()
cmd("umask 077; printf '%s\\n' '"+psk+"' >/etc/tsubasa-openwrt-client/psk; chmod 600 /etc/tsubasa-openwrt-client/psk; /etc/init.d/tsubasa-openwrt-client start")
cmd("for i in $(seq 1 20); do netstat -lnt | grep -q '127.0.0.1:1089' && break; sleep 1; done; netstat -lnt | grep '127.0.0.1:1089' && ! netstat -lnt | grep -E '0.0.0.0:1089|:::1089' && pidof yamabiko && test \"$(ls -ldn /var/run/tsubasa-openwrt-client/config.toml | awk '{print $1\":\"$3}')\" = -r--------:\"$(id -u tsubasa-openwrt-client)\"",30)
cmd("p=$(pidof yamabiko); test \"$(awk '$1==\"Uid:\" {print $2}' /proc/$p/status)\" = \"$(id -u tsubasa-openwrt-client)\"")
mark("procd service started dedicated non-root UID, loopback only and protected runtime config")
cmd("! wget -T 3 -O /tmp/direct http://198.18.0.1:18080/ && test \"$(uci -q get tsubasa-openwrt-client.main.enabled)\" = 1",15)
mark("direct fixture access blocked")
# Independent test-only x86 static probe, bounded socket timeout; stock BusyBox lacks timeout.
cmd("wget -O /tmp/socks_probe http://10.0.2.2:18081/socks_probe && chmod 700 /tmp/socks_probe && /tmp/socks_probe",40)
mark("actual SOCKS5 TCP data via official isolated Tsubasa stream server")
cmd("test \"$(uci export network | sha256sum)\" = \"$(cat /tmp/network.before)\" && test \"$(uci export firewall | sha256sum)\" = \"$(cat /tmp/firewall.before)\" && test \"$(uci export dhcp | sha256sum)\" = \"$(cat /tmp/dhcp.before)\" && test \"$(ip route show)\" = \"$(cat /tmp/routes.before)\"")
mark("network/firewall/dhcp UCI and routes unchanged")
cmd("/etc/init.d/tsubasa-openwrt-client stop; for i in $(seq 1 12); do ! pidof yamabiko && break; sleep 1; done; ! pidof yamabiko && ! netstat -lnt | grep '127.0.0.1:1089' && test ! -e /var/run/tsubasa-openwrt-client/config.toml",20)
mark("service stop and runtime credential cleanup")
cmd("uci set tsubasa-openwrt-client.main.enabled=0; uci commit tsubasa-openwrt-client; opkg remove tsubasa-openwrt-client && ! pidof yamabiko && test -f /etc/tsubasa-openwrt-client/psk && ! opkg list-installed | grep '^tsubasa-openwrt-client '")
mark("opkg remove preserves operator-owned PSK; no active service")
print("OPENWRT_IPK_X86_VM_ALL_PASS",flush=True)
