package io.github.marcopengsys.tsubasaclient;

import org.json.JSONObject;
import org.json.JSONException;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

/** Explicit node fields only. Never accept arbitrary executable core config. */
final class Profile {
    static final String TSUBASA="tsubasa", HY2="hysteria2", HY2_BW="hysteria2-bandwidth", REALITY="vless-reality", WS="vless-ws", TROJAN="trojan", VLESS_TCP_VISION="vless-tcp-vision";
    static final String[] SLOTS={TSUBASA, HY2, HY2_BW, REALITY, WS, TROJAN, VLESS_TCP_VISION};
    static String engine(String slot){return HY2_BW.equals(slot)?HY2:slot;}
    static boolean allowsExplicitUnsafeTls(String slot){String proto=engine(slot);return HY2.equals(proto)||TROJAN.equals(proto)||VLESS_TCP_VISION.equals(proto);}
    static String host(String value,String field) {
        value=value.trim();
        if(value.length()>253 || value.isEmpty())throw bad(field);
        if(value.matches("[0-9.]+")){
            String[] parts=value.split("\\.",-1);
            if(parts.length!=4)throw bad(field);
            for(String part:parts){if(!part.matches("0|[1-9][0-9]{0,2}")||Integer.parseInt(part)>255)throw bad(field);}
        }else{
            for(String label:value.split("\\.",-1))
                if(!label.matches("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"))throw bad(field);
        }
        return value;
    }
    private static IllegalArgumentException bad(String field){return new IllegalArgumentException("Invalid "+field);}
    static int integer(String text,String field,int min,int max){
        if(!text.matches("[0-9]{1,9}"))throw bad(field);
        int n=Integer.parseInt(text);if(n<min||n>max)throw bad(field);return n;
    }
    static String value(String text,String label,int min,int max){
        if(text.length()<min || text.length()>max || text.chars().anyMatch(c->c<32||c==127))throw bad(label);
        return text;
    }
    static String[] endpoint(String addr){
        addr=addr.trim();int colon=addr.lastIndexOf(':');
        if(colon<1||addr.indexOf(':')!=colon)throw bad("server hostname:port (IPv4 or DNS)");
        return new String[]{host(addr.substring(0,colon),"server hostname"),Integer.toString(integer(addr.substring(colon+1),"server port",1,65535))};
    }
    /** Same validated Tsubasa fields for manual Connect and user-provided profiles. */
    static String[] validateTsubasa(JSONObject form)throws JSONException{
        String addr=form.getString("endpoint").trim(),pw=form.getString("password"),tun=form.getString("inner").trim(),resolver=form.getString("dns").trim();
        String[] ep=endpoint(addr);value(pw,"server password",16,256);
        if(!resolver.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw bad("assigned DNS IPv4");
        host(resolver,"assigned DNS");
        if(!tun.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}/[0-9]{1,2}"))throw bad("assigned IPv4/CIDR");
        host(tun.substring(0,tun.indexOf('/')),"inner IPv4");integer(tun.substring(tun.indexOf('/')+1),"inner prefix",1,32);
        return new String[]{ep[0],ep[1],pw,tun,resolver};
    }
    static JSONObject make(String slot,JSONObject form,boolean unsafeConfirmed) throws JSONException{
        String proto=engine(slot);if(!HY2.equals(proto)&&!REALITY.equals(proto)&&!WS.equals(proto)&&!TROJAN.equals(proto)&&!VLESS_TCP_VISION.equals(proto))throw bad("protocol");
        String[] addr=endpoint(form.getString("endpoint"));String sni=host(form.getString("sni"),"TLS server name");
        boolean udp=form.optBoolean("udp",true),insecure=form.optBoolean("insecure",false);
        if(insecure && (!allowsExplicitUnsafeTls(proto)||!unsafeConfirmed))throw bad("TLS warning approval");
        JSONObject tls=new JSONObject().put("enabled",true).put("server_name",sni).put("insecure",insecure);
        if(BuildConfig.MULTICORE_TEST && !form.optString("testCa").isEmpty()){
            String b64=value(form.getString("testCa"),"synthetic CA",1,16384);
            try{
                byte[] pem=Base64.getDecoder().decode(b64);
                java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(new java.io.ByteArrayInputStream(pem));
                tls.put("certificate",new org.json.JSONArray().put(new String(pem,java.nio.charset.StandardCharsets.US_ASCII)));
            }catch(Exception invalid){throw bad("synthetic CA");}
        }
        JSONObject out=new JSONObject().put("type",HY2.equals(proto)?"hysteria2":TROJAN.equals(proto)?"trojan":"vless").put("tag","proxy").put("server",addr[0]).put("server_port",Integer.parseInt(addr[1])).put("tls",tls);
        if(!udp)out.put("network","tcp");
        if(HY2.equals(proto)){
            out.put("password",value(form.getString("password"),"HY2 password",1,512));
            String obfs=value(form.optString("obfsPassword"),"obfuscation password",0,512);
            if(!obfs.isEmpty())out.put("obfs",new JSONObject().put("type","salamander").put("password",obfs));
            if(HY2_BW.equals(slot)){
                out.put("up_mbps",integer(form.getString("up"),"upload Mbps",1,10000));
                out.put("down_mbps",integer(form.getString("down"),"download Mbps",1,10000));
            }
        }else if(TROJAN.equals(proto)){
            out.put("password",value(form.getString("password"),"Trojan password",1,512));
        }else{
            String uuid=form.getString("uuid");
            if(!uuid.matches("[0-9A-Fa-f]{8}(?:-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}"))throw bad("UUID");
            out.put("uuid",UUID.fromString(uuid).toString());
            if(REALITY.equals(proto)){
                String key=form.getString("publicKey"),sid=form.optString("shortId");
                if(!key.matches("[A-Za-z0-9_-]{43}")||Base64.getUrlDecoder().decode(key).length!=32)throw bad("REALITY public key");
                if(!sid.matches("(?:[0-9A-Fa-f]{2}){0,8}"))throw bad("REALITY short ID");
                out.put("flow","xtls-rprx-vision");
                tls.put("utls",new JSONObject().put("enabled",true).put("fingerprint","chrome"));
                tls.put("reality",new JSONObject().put("enabled",true).put("public_key",key).put("short_id",sid.toLowerCase(Locale.ROOT)));
            }else if(VLESS_TCP_VISION.equals(proto)){
                // Bare TCP TLS Vision; do not add optional REALITY, WebSocket or uTLS fields absent from this profile type.
                out.put("flow","xtls-rprx-vision");
            }else{
                String path=value(form.getString("wsPath"),"WebSocket path",1,2048);
                if(!path.startsWith("/")||path.contains("#")||path.chars().anyMatch(c->Character.isWhitespace(c)))throw bad("WebSocket path");
                String h=form.getString("wsHost");int sep=h.lastIndexOf(':');
                if(sep>=0){String[] parsed=endpoint(h);h=parsed[0]+":"+parsed[1];}
                else h=host(h,"WebSocket Host");
                out.put("transport",new JSONObject().put("type","ws").put("path",path).put("headers",new JSONObject().put("Host",h)));
                String encoding=form.optString("packetEncoding","xudp");
                if(!encoding.equals("xudp")&&!encoding.equals("packetaddr")&&!encoding.equals(""))throw bad("packet encoding");
                // Explicit empty disables packet encoding; omission gives sing-box default xudp.
                out.put("packet_encoding",encoding);
            }
        }
        return out;
    }
}
