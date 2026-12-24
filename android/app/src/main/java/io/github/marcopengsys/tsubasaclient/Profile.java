package io.github.marcopengsys.tsubasaclient;

import org.json.JSONObject;
import org.json.JSONException;

/** Explicit node fields only. Never accept arbitrary executable core config. */
final class Profile {
    static final String TSUBASA="tsubasa";
    static final String[] SLOTS={TSUBASA};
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
}
