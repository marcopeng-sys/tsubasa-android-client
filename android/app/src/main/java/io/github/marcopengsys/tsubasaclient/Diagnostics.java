package io.github.marcopengsys.tsubasaclient;
import java.util.Locale;
final class Diagnostics {
    private Diagnostics(){}
    static String category(Throwable e) {
        String m=String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if(e instanceof SecurityException || m.contains("permission denied")||m.contains("not permitted")) return "PERMISSION";
        if(m.contains("escape"))return "TOML_ESCAPE";
        if(m.contains("unknown field")||m.contains("configuration")||m.contains("invalid")||m.contains("toml")||m.contains("parse")||e instanceof IllegalArgumentException) return "CONFIG_INVALID";
        if(m.contains("not established"))return "VPN_NOT_ESTABLISHED";
        if(m.contains("timed out")||m.contains("timeout")||m.contains("did not come up")||m.contains("no answer"))return "HANDSHAKE_TIMEOUT";
        if(m.contains("authentication")||m.contains("password")||m.contains("key mismatch"))return "AUTH_OR_KEY";
        if(m.contains("unreachable")||m.contains("refused")||m.contains("no route")||m.contains("no such host"))return "NETWORK_UNREACHABLE";
        if(m.contains("bind")||m.contains("address already in use"))return "SOCKET_BIND";
        return e instanceof java.io.IOException?"IO_ERROR":e instanceof IllegalStateException?"STATE_ERROR":"CORE_OR_PLATFORM_ERROR";
    }
    static String logFlags(String raw) {
        String s=raw==null?"":raw.toLowerCase(Locale.ROOT);
        StringBuilder b=new StringBuilder();
        for (String key:new String[]{"session","handshake","stream","calibrat","timeout","error","fec","udp","adapter"})
            if(s.contains(key)){if(b.length()>0)b.append(','); b.append(key);}
        return b.length()==0?"none":b.toString();
    }
    static String report(String phase,String category,long ms,String flags){
        return "App 0.1.0-dev.11 | Tsubasa 310.34 / sing-box 1.14.11 | Phase "+phase+" | Code "+category+" | elapsed "+ms+"ms | flags "+flags;
    }
}
