package io.github.marcopengsys.tsubasaclient;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import org.json.JSONObject;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.events.*;
import org.yaml.snakeyaml.nodes.*;
import org.yaml.snakeyaml.representer.Representer;

/** Bounded Clash/Mihomo node reader: never executes a config or constructs YAML objects. */
final class YamlImport {
    static final int MAX_BYTES=512*1024, MAX_EVENTS=24000, MAX_NODES=16000, MAX_DEPTH=24, MAX_PROXIES=250;
    static final class Item {
        final String name,slot; final JSONObject form;
        Item(String name,String slot,JSONObject form){this.name=name;this.slot=slot;this.form=form;}
        boolean insecure(){return form.optBoolean("insecure",false);}
    }
    static final class Result {
        final List<Item> accepted=new ArrayList<>();
        final List<String> skipped=new ArrayList<>();
        boolean otherSectionsIgnored;
    }
    static final class Rejected extends Exception {
        Rejected(String safe){super(safe);}
    }
    private static Rejected reject(String text){return new Rejected(text);}

    static Result read(InputStream input)throws IOException,Rejected{
        if(input==null)throw reject("File unavailable");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] chunk=new byte[8192];
        long deadline=System.nanoTime()+20_000_000_000L;
        try {
            for(int n;(n=input.read(chunk))!=-1;){
                if(System.nanoTime()>deadline)throw reject("Input read timed out");
                if(n==0)continue;
                if(n>MAX_BYTES-out.size())throw reject("File exceeds 512 KiB");
                out.write(chunk,0,n);
            }
            byte[] bytes=out.toByteArray();
            try{
                String value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
                if(value.startsWith("\uFEFF"))value=value.substring(1);
                return parse(value);
            }catch(CharacterCodingException bad){throw reject("File is not valid UTF-8");}
            finally{Arrays.fill(bytes,(byte)0);}
        }finally{Arrays.fill(chunk,(byte)0);}
    }
    static Result parse(String content)throws Rejected{
        if(content==null||content.length()>MAX_BYTES||content.codePointCount(0,content.length())>MAX_BYTES)throw reject("File exceeds parser limit");
        LoaderOptions options=new LoaderOptions();
        options.setAllowDuplicateKeys(false);options.setAllowRecursiveKeys(false);options.setMergeOnCompose(false);
        options.setMaxAliasesForCollections(0);options.setNestingDepthLimit(MAX_DEPTH);options.setCodePointLimit(MAX_BYTES);
        DumperOptions dump=new DumperOptions();
        Yaml yaml=new Yaml(new SafeConstructor(options),new Representer(dump),dump,options);
        Object root;
        try{
            int depth=0,events=0,documents=0;
            for(Event event:yaml.parse(new StringReader(content))){
                if(++events>MAX_EVENTS)throw reject("YAML event limit exceeded");
                if(event instanceof DocumentStartEvent&&++documents>1)throw reject("Multiple YAML documents not supported");
                if(event instanceof AliasEvent)throw reject("YAML aliases are not supported");
                if(event instanceof NodeEvent&&((NodeEvent)event).getAnchor()!=null)throw reject("YAML anchors are not supported");
                if(event instanceof ScalarEvent&&((ScalarEvent)event).getTag()!=null ||
                   event instanceof CollectionStartEvent&&((CollectionStartEvent)event).getTag()!=null)throw reject("Explicit YAML tags are not supported");
                if(event instanceof CollectionStartEvent&&++depth>MAX_DEPTH)throw reject("YAML nesting limit exceeded");
                if(event instanceof CollectionEndEvent&&--depth<0)throw reject("Malformed YAML nesting");
            }
            if(documents!=1||depth!=0)throw reject("Expected one YAML document");
            Node node=yaml.compose(new StringReader(content));
            root=convert(node,0,new int[]{0});
        }catch(Rejected safe){throw safe;}
        catch(RuntimeException bad){throw reject("Malformed YAML or parser limit exceeded");}
        List<?> list;
        Result result=new Result();
        if(root instanceof Map){
            Map<?,?> top=(Map<?,?>)root;
            if(!(top.get("proxies") instanceof List))throw reject("No local inline proxies list; remote providers are not supported");
            list=(List<?>)top.get("proxies");result.otherSectionsIgnored=top.size()>1;
        }else if(root instanceof List)list=(List<?>)root;
        else throw reject("Expected a proxies list or Clash configuration");
        if(list.size()>MAX_PROXIES)throw reject("More than 250 nodes; choose a smaller file");
        if(list.isEmpty())throw reject("No nodes in file");
        int number=0;
        for(Object node:list){
            number++;
            String name="Node #"+number;
            try{
                Map<String,Object> m=mapping(node);
                name=name(m);
                result.accepted.add(toItem(m,name));
            }catch(Rejected safe){result.skipped.add((name.equals("Node #"+number)?name:"Node #"+number+" ("+name+")")+" — "+safe.getMessage());}
            catch(Exception invalid){result.skipped.add((name.equals("Node #"+number)?name:"Node #"+number+" ("+name+")")+" — Invalid or incompatible profile values");}
        }
        return result;
    }
    private static Object convert(Node node,int depth,int[] count)throws Rejected{
        if(node==null||depth>MAX_DEPTH||++count[0]>MAX_NODES)throw reject("YAML node/depth limit exceeded");
        if(node instanceof ScalarNode){
            ScalarNode s=(ScalarNode)node;
            if(s.getValue().length()>8192)throw reject("YAML scalar too large");
            Tag tag=s.getTag();
            // Never resolve objects, timestamps, binaries or unknown tags.
            if(!tag.equals(Tag.STR)&&!tag.equals(Tag.BOOL)&&!tag.equals(Tag.INT)&&!tag.equals(Tag.FLOAT)&&!tag.equals(Tag.NULL))
                throw reject("Unsupported YAML scalar tag");
            return tag.equals(Tag.NULL)?null:s.getValue();
        }
        if(node instanceof SequenceNode){
            if(!node.getTag().equals(Tag.SEQ))throw reject("Unsupported sequence tag");
            ArrayList<Object> out=new ArrayList<>();
            for(Node n:((SequenceNode)node).getValue())out.add(convert(n,depth+1,count));
            return out;
        }
        if(node instanceof MappingNode){
            if(!node.getTag().equals(Tag.MAP))throw reject("Unsupported mapping tag");
            LinkedHashMap<String,Object> out=new LinkedHashMap<>();
            for(NodeTuple t:((MappingNode)node).getValue()){
                ++count[0];if(count[0]>MAX_NODES)throw reject("YAML node limit exceeded");
                Node k=t.getKeyNode();
                if(!(k instanceof ScalarNode)||!k.getTag().equals(Tag.STR))throw reject("Non-string or merge mapping key");
                String key=((ScalarNode)k).getValue();
                if(key.length()>128||key.equals("<<")||out.containsKey(key))throw reject("Duplicate, merge or oversized mapping key");
                out.put(key,convert(t.getValueNode(),depth+1,count));
            }
            return out;
        }
        throw reject("Unsupported YAML node");
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> mapping(Object value)throws Rejected{
        if(!(value instanceof Map))throw reject("Node is not a mapping");
        return (Map<String,Object>)value;
    }
    private static String scalar(Map<String,Object> m,String key,String fallback)throws Rejected{
        if(!m.containsKey(key)){
            if(fallback!=null)return fallback;
            throw reject("Required field missing: "+key);
        }
        Object value=m.get(key);
        if(!(value instanceof String))throw reject("Non-scalar field: "+key);
        return (String)value;
    }
    private static boolean bool(Map<String,Object> m,String key,boolean fallback)throws Rejected{
        if(!m.containsKey(key))return fallback;
        String value=scalar(m,key,null);
        if(!value.equals("true")&&!value.equals("false"))throw reject("Expected true/false: "+key);
        return value.equals("true");
    }
    private static void allow(Map<String,Object> m,String... fields)throws Rejected{
        Set<String> valid=new HashSet<>(Arrays.asList(fields));
        for(String key:m.keySet())if(!valid.contains(key))throw reject("Unsupported field; no settings were silently ignored");
    }
    private static String name(Map<String,Object> m)throws Rejected{
        String n=scalar(m,"name",null).trim();
        if(n.isEmpty()||n.codePointCount(0,n.length())>80||n.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||c==0x2028||c==0x2029))
            throw reject("Invalid node name");
        return n;
    }
    private static String sni(Map<String,Object> m)throws Rejected{
        String a=scalar(m,"sni",""),b=scalar(m,"servername","");
        if(!a.isEmpty()&&!b.isEmpty()&&!a.equals(b))throw reject("Conflicting TLS server names");
        String name=a.isEmpty()?b:a;
        if(name.isEmpty())throw reject("Explicit TLS server name required");
        return name;
    }
    private static String mbps(String s)throws Rejected{
        String n=s.trim().replaceFirst("(?i)\\s*mbps$","").trim();
        if(!n.matches("[0-9]{1,5}"))throw reject("Bandwidth must be integral Mbps");
        return n;
    }
    private static Item toItem(Map<String,Object> m,String name)throws Exception{
        String type=scalar(m,"type",null);
        if(type.equals("tsubasa")){
            // Explicit user-provided profiles schema; not a standard Clash proxy type.
            allow(m,"name","type","server","port","password","inner","dns","udp-streams");
            JSONObject form=new JSONObject().put("endpoint",scalar(m,"server",null)+":"+scalar(m,"port",null))
                .put("password",scalar(m,"password",null)).put("inner",scalar(m,"inner",null)).put("dns",scalar(m,"dns",null))
                .put("udpStreams",bool(m,"udp-streams",false));
            Profile.validateTsubasa(form);
            if(form.toString().getBytes(StandardCharsets.UTF_8).length>4096)throw reject("Profile exceeds encrypted record limit");
            return new Item(name,Profile.TSUBASA,form);
        }
        if(!type.equals("hysteria2")&&!type.equals("trojan")&&!type.equals("vless"))throw reject("Unsupported protocol");
        boolean insecure=bool(m,"skip-cert-verify",false);
        if(!bool(m,"udp",type.equals("hysteria2")))throw reject("Explicit UDP required for this IPv4 VPN");
        JSONObject f=new JSONObject().put("endpoint",scalar(m,"server",null)+":"+scalar(m,"port",null))
            .put("sni",sni(m)).put("udp",true).put("insecure",insecure);
        String slot;
        if(type.equals("hysteria2")){
            allow(m,"name","type","server","port","password","sni","servername","udp","skip-cert-verify","obfs","obfs-password","up","down");
            String obfs=scalar(m,"obfs",""),obfsPw=scalar(m,"obfs-password","");
            if(!obfs.isEmpty()&&!obfs.equals("salamander")||obfs.isEmpty()!=obfsPw.isEmpty())throw reject("Unsupported or incomplete HY2 obfuscation");
            f.put("password",scalar(m,"password",null)).put("obfsPassword",obfsPw);
            boolean bandwidth=m.containsKey("up")||m.containsKey("down");
            if(bandwidth)f.put("up",mbps(scalar(m,"up",null))).put("down",mbps(scalar(m,"down",null)));
            slot=bandwidth?Profile.HY2_BW:Profile.HY2;
        }else if(type.equals("trojan")){
            allow(m,"name","type","server","port","password","sni","servername","udp","skip-cert-verify","network");
            if(!scalar(m,"network","tcp").equals("tcp"))throw reject("Only Trojan TCP TLS is supported");
            f.put("password",scalar(m,"password",null));slot=Profile.TROJAN;
        }else{
            if(!bool(m,"tls",false))throw reject("VLESS TLS must be enabled");
            f.put("uuid",scalar(m,"uuid",null));
            String network=scalar(m,"network","tcp"),flow=scalar(m,"flow","");
            if(network.equals("tcp")&&flow.equals("xtls-rprx-vision")&&m.containsKey("reality-opts")){
                allow(m,"name","type","server","port","uuid","sni","servername","udp","tls","skip-cert-verify","network","flow","reality-opts","client-fingerprint");
                if(insecure)throw reject("Unverified TLS not supported for REALITY");
                if(!scalar(m,"client-fingerprint",null).equals("chrome"))throw reject("REALITY requires explicit chrome fingerprint");
                Map<String,Object> reality=mapping(m.get("reality-opts"));allow(reality,"public-key","short-id");
                f.put("publicKey",scalar(reality,"public-key",null)).put("shortId",scalar(reality,"short-id",""));slot=Profile.REALITY;
            }else if(network.equals("tcp")&&flow.equals("xtls-rprx-vision")){
                allow(m,"name","type","server","port","uuid","sni","servername","udp","tls","skip-cert-verify","network","flow");
                slot=Profile.VLESS_TCP_VISION;
            }else if(network.equals("ws")&&flow.isEmpty()){
                allow(m,"name","type","server","port","uuid","sni","servername","udp","tls","skip-cert-verify","network","flow","ws-opts","packet-encoding");
                if(insecure)throw reject("Unverified TLS not supported for WebSocket");
                Map<String,Object> ws=mapping(m.get("ws-opts"));allow(ws,"path","headers");
                Map<String,Object> headers=mapping(ws.get("headers"));allow(headers,"Host","host");
                if(headers.containsKey("Host")&&headers.containsKey("host"))throw reject("Duplicate WebSocket Host");
                String host=scalar(headers,headers.containsKey("Host")?"Host":"host",null);
                f.put("wsPath",scalar(ws,"path",null)).put("wsHost",host).put("packetEncoding",scalar(m,"packet-encoding",""));slot=Profile.WS;
            }else throw reject("Unsupported VLESS flow or transport");
        }
        // The actual connection uses this same validated profile path; this only validates.
        // Unsafe HY2/Trojan/Vision entries remain flagged, and UI must ask at every Connect.
        Profile.make(slot,f,insecure);
        if(f.toString().getBytes(StandardCharsets.UTF_8).length>4096)throw reject("Profile exceeds encrypted record limit");
        return new Item(name,slot,f);
    }
}
