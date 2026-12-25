#!/bin/sh
# Strict, fixed-shape configuration; credentials never passed as argument value.
set -eu
[ "$#" = 8 ] || exit 2
server="$1"; port="$2"; inner="$3"; dns="$4"; socks="$5"; paths="$6"; udp="$7"; pskfile="$8"
ipv4() { printf '%s\n' "$1" | awk -F. 'NF==4 { for(i=1;i<=4;i++) if($i !~ /^(0|[1-9][0-9]?)?[0-9]$/ || length($i)>3 || ($i ~ /^0[0-9]/) || $i+0>255) exit 1; ok=1 } END { if(!ok) exit 1 }'; }
validnum() { case "$1" in ''|*[!0-9]*) return 1;; esac; [ "${#1}" -le 5 ] && [ "$1" -ge "$2" ] && [ "$1" -le "$3" ]; }
ipv4 "$server" && ipv4 "$dns" || exit 2
case "$inner" in */*) ip="${inner%/*}"; prefix="${inner##*/}";; *) exit 2;; esac
ipv4 "$ip" && validnum "$prefix" 1 32 || exit 2
validnum "$port" 1 65535 && validnum "$socks" 1024 65535 && validnum "$paths" 1 4 || exit 2
case "$udp" in 0) stream=false;; 1) stream=true;; *) exit 2;; esac
[ -f "$pskfile" ] && [ ! -L "$pskfile" ] || exit 3
[ "$(ls -ldn "$pskfile" | awk 'NR==1 {print $1 ":" $3}')" = "-rw-------:0" ] || exit 3
psk="$(cat "$pskfile")"
[ "${#psk}" -eq 64 ] || exit 3
case "$psk" in *[!a-fA-F0-9]*) exit 3;; esac
printf 'mode = "proxy"\nsocks-listen = "127.0.0.1:%s"\ncontrol = "unix:control/status.sock"\npassword = "%s"\nexits = ["main=%s:%s"]\nactive = "main"\ntun-addr = "%s"\ntransport = "udp"\npaths = %s\n[fec]\nenabled = true\n[obfs]\nenabled = true\n[apps]\nsmart-dns = "%s"\n[route]\ndomestic = "none"\nipv6 = "block"\n[streams]\ntcp = true\nudp = %s\n' "$socks" "$psk" "$server" "$port" "$inner" "$paths" "$dns" "$stream"
