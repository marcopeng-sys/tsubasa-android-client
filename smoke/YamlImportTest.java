package io.github.marcopengsys.tsubasaclient;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

/** Desktop smoke against the actual parser and profile contract; synthetic nodes only. */
public final class YamlImportTest {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);System.out.println("PASS "+label);}
    static void failDocument(String yaml,String label)throws Exception{
        boolean thrown=false;try{YamlImport.parse(yaml);}catch(YamlImport.Rejected expected){thrown=true;}check(thrown,label);
    }
    static String trojan(String name,boolean insecure){
        return "  - {name: "+name+", type: trojan, server: test.example, port: 443, sni: test.example, password: synthetic-only, udp: true, skip-cert-verify: "+insecure+"}\n";
    }
    static String vision(String name,boolean insecure){
        return "  - {name: "+name+", type: vless, server: test.example, port: 443, servername: test.example, uuid: '11111111-2222-4333-8444-555555555555', udp: true, tls: true, flow: xtls-rprx-vision, skip-cert-verify: "+insecure+"}\n";
    }
    public static void main(String[] args)throws Exception{
        String nine="proxies:\n";
        for(int i=0;i<5;i++)nine+=trojan("fake-trojan-"+i,true);
        for(int i=0;i<4;i++)nine+=vision("fake-vision-"+i,true);
        YamlImport.Result a=YamlImport.parse(nine);
        check(a.accepted.size()==9&&a.skipped.isEmpty(),"synthetic nine-node shape: five Trojan, four VLESS Vision");
        check(a.accepted.stream().filter(x->x.slot.equals(Profile.TROJAN)).count()==5&&a.accepted.stream().filter(x->x.slot.equals(Profile.VLESS_TCP_VISION)).count()==4,"same-type entries preserved");
        for(YamlImport.Item i:a.accepted){
            check(i.insecure(),"unsafe flag preserved");
            boolean refused=false;
            try{Profile.make(i.slot,i.form,false);}catch(IllegalArgumentException expected){refused=true;}
            check(refused,"unverified TLS requires explicit connection approval");
            JSONObject out=Profile.make(i.slot,i.form,true);
            check(out.getJSONObject("tls").getBoolean("insecure"),"explicit approval reaches exact TLS setting");
        }
        String rest="proxies:\n"+
            "  - {name: hy2-a, type: hysteria2, server: example.org, port: 443, password: fake, sni: example.org, obfs: salamander, obfs-password: fake-salamander}\n"+
            "  - {name: hy2-b, type: hysteria2, server: example.org, port: 8443, password: fake, sni: example.org, up: '20 Mbps', down: 40}\n"+
            "  - {name: ws, type: vless, server: example.org, port: 443, uuid: '11111111-2222-4333-8444-555555555555', servername: example.org, tls: true, udp: true, network: ws, packet-encoding: xudp, ws-opts: {path: /abc, headers: {Host: example.org}}}\n"+
            "  - {name: reality, type: vless, server: example.org, port: 443, uuid: '11111111-2222-4333-8444-555555555555', servername: example.org, tls: true, udp: true, flow: xtls-rprx-vision, client-fingerprint: chrome, reality-opts: {public-key: 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA', short-id: 'abcd'}}\n";
        YamlImport.Result b=YamlImport.parse(rest+"rules: [MATCH,DIRECT]\nproxy-providers: {ignored: {url: 'https://example.org/fake-token'}}\n");
        check(b.accepted.size()==4&&b.otherSectionsIgnored,"four compatible old types, ignore non-node sections");
        for(YamlImport.Item i:b.accepted)check(!Profile.make(i.slot,i.form,false).getJSONObject("tls").getBoolean("insecure"),"secure default "+i.slot);
        check(b.accepted.stream().anyMatch(i->i.slot.equals(Profile.HY2_BW)&&i.form.optString("up").equals("20")),"Mbps exact unit conversion");
        check(YamlImport.parse("["+trojan("a",false).trim().substring(2)+"]").accepted.size()==1,"direct proxy list accepted");
        check(YamlImport.parse("proxies:\n"+trojan("valid",false)+"  - {name: other, type: ss}\n").skipped.size()==1,"unsupported protocol explicitly skipped");
        check(YamlImport.parse("proxies:\n"+trojan("bad",false).replace("port: 443","port: 65536")).skipped.size()==1,"invalid port rejected");
        check(YamlImport.parse("proxies:\n"+trojan("bad",false).replace("test.example","bad host")).skipped.size()==1,"invalid host rejected");
        check(YamlImport.parse("proxies:\n"+trojan("bad",false).replace("udp: true","udp: false")).skipped.size()==1,"UDP false rejected");
        check(YamlImport.parse("proxies:\n"+trojan("bad",false).replace("port: 443","port: 443, fingerprint: something")).skipped.size()==1,"unsupported pinning never ignored");
        check(YamlImport.parse("proxies:\n"+vision("bad",false).replace("tls: true","tls: false")).skipped.size()==1,"insecure transport rejected");
        check(YamlImport.parse(rest.replace("network: ws","network: grpc")).skipped.size()==1,"unsupported VLESS transport rejected");
        check(YamlImport.parse(rest.replace("packet-encoding: xudp","packet-encoding: xudp, skip-cert-verify: true")).skipped.size()==1,"WS unverified TLS rejected");
        failDocument("proxies: []\nproxies: []","duplicate root key rejected");
        failDocument("proxies:\n"+trojan("bad",false).replace("port: 443","port: 443, port: 444"),"duplicate node key rejected");
        failDocument("proxies: &anchor []","anchor rejected");
        failDocument("proxies: [*anchor]","alias rejected");
        failDocument("proxies: !!java.net.URL ['https://example.org']","custom tag rejected");
        failDocument("proxies: []\n---\nproxies: []","multiple documents rejected");
        failDocument("proxies: [{<<: {name: test}}]","merge key rejected");
        failDocument("proxies: ["+"[".repeat(30)+"0"+"]".repeat(30)+"]","nesting bound");
        failDocument("proxies: [x,] garbage","malformed YAML rejected");
        failDocument("proxy-providers: {a: {url: 'https://example.org'}}","remote-only provider rejected");
        failDocument("proxies: []\nnotes: "+"x".repeat(YamlImport.MAX_BYTES),"size bound");
        boolean badEncoding=false;
        try{YamlImport.read(new ByteArrayInputStream(new byte[]{(byte)0xc3,0x28}));}catch(YamlImport.Rejected expected){badEncoding=true;}
        check(badEncoding,"strict UTF-8 decode");
        for(String invalid:List.of("http://example.org/a","file:///sdcard/a","https://name:token@example.org/a","https://example.org/a#fragment","javascript:alert(1)")){
            boolean rejected=false;try{SubscriptionInput.validated(invalid);}catch(YamlImport.Rejected expected){rejected=true;}
            check(rejected,"invalid URL scheme/user-info/fragment");
        }
        check(SubscriptionInput.validated("https://example.org/fake-token").getScheme().equals("https"),"manual HTTPS URL accepted structurally; not fetched");
        String owner="proxies:\n  - {name: example-tsubasa, type: tsubasa, server: example.org, port: 24443, password: 'synthetic-16+-character-password', inner: '10.77.0.2/30', dns: '10.77.0.1', udp-streams: false}\n";
        YamlImport.Result own=YamlImport.parse(owner);
        check(own.accepted.size()==1&&own.accepted.get(0).slot.equals(Profile.TSUBASA),"example Tsubasa entry accepted");
        check(!own.accepted.get(0).form.getBoolean("udpStreams"),"imported Tsubasa UDP opt-in defaults off");
        String[] validated=Profile.validateTsubasa(own.accepted.get(0).form);
        check(validated[0].equals("example.org")&&validated[1].equals("24443")&&validated[3].equals("10.77.0.2/30")&&validated[4].equals("10.77.0.1"),"shared Tsubasa connection validator");
        check(YamlImport.parse(owner.replace("10.77.0.2/30","10.77.0.2/33")).skipped.size()==1,"example invalid prefix rejected");
        check(YamlImport.parse(owner.replace("10.77.0.1","999.99.64.1")).skipped.size()==1,"example invalid DNS rejected");
        check(YamlImport.parse(owner.replace("synthetic-16+-character-password","short")).skipped.size()==1,"example short password rejected");
        check(YamlImport.parse(owner.replace("udp-streams: false","udp-streams: false, transport: tcp")).skipped.size()==1,"example unsupported transport never ignored");
        check(YamlImport.parse(owner.replace("udp-streams: false","udp-streams: true")).accepted.get(0).form.getBoolean("udpStreams"),"explicit example UDP flag remains per profile");
        String ascii21="AbCdEf0123._~-GhIjK90",ascii16="0123456789.Ab_-~";
        check(ascii21.length()==21&&ascii16.length()==16,"synthetic test credential lengths");
        JSONObject hy=new JSONObject().put("endpoint","example.org:443").put("sni","example.org").put("udp",true).put("password",ascii21).put("obfsPassword",ascii16);
        JSONObject hyCore=Profile.make(Profile.HY2,hy,false);
        check(hyCore.getString("password").equals(ascii21)&&hyCore.getJSONObject("obfs").getString("password").equals(ascii16),"exact ordinary HY2 credential shape preserved");
        System.out.println("YAML_IMPORT_HOST_TESTS_PASS");
    }
}
