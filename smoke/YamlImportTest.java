package io.github.marcopengsys.tsubasaclient;
import java.io.*;
import java.util.*;
public final class YamlImportTest {
 static void check(boolean ok,String label) { if(!ok) throw new AssertionError(label); System.out.println("PASS "+label); }
 static void rejected(String yaml,String name)throws Exception{try{YamlImport.parse(yaml);throw new AssertionError(name);}catch(YamlImport.Rejected expected){System.out.println("PASS "+name);}}
 public static void main(String[] args)throws Exception{
  String one="proxies:\n  - {name: test, type: tsubasa, server: example.invalid, port: 24443, password: synthetic-password-only, inner: '10.77.0.2/30', dns: 10.77.0.1}\n";
  YamlImport.Result ok=YamlImport.parse(one);
  check(ok.accepted.size()==1&&ok.skipped.isEmpty(),"only Tsubasa accepted");
  check(!ok.accepted.get(0).form.getBoolean("udpStreams"),"UDP opt-in false");
  check(YamlImport.parse(one.replace("dns: 10.77.0.1","dns: 10.77.0.1, udp-streams: true")).accepted.get(0).form.getBoolean("udpStreams"),"explicit UDP opt-in true");
  check(Profile.validateTsubasa(ok.accepted.get(0).form)[0].equals("example.invalid"),"shared connect validator");
  for(String proto:List.of("trojan","hysteria2","vless","ss","wireguard","socks5")){
    YamlImport.Result res=YamlImport.parse(one+"  - {name: unsupported, type: "+proto+"}\n");
    check(res.accepted.size()==1&&res.skipped.size()==1,"unsupported skipped: "+proto);
  }
  check(YamlImport.parse(one.replace("24443","65536")).skipped.size()==1,"invalid port rejected");
  check(YamlImport.parse(one.replace("10.77.0.2/30","10.77.0.2/33")).skipped.size()==1,"invalid prefix rejected");
  check(YamlImport.parse(one.replace("synthetic-password-only","short")).skipped.size()==1,"short password rejected");
  check(YamlImport.parse(one.replace("10.77.0.1","999.77.0.1")).skipped.size()==1,"invalid DNS rejected");
  check(YamlImport.parse(one.replace("dns: 10.77.0.1","dns: 10.77.0.1, skip-cert-verify: true")).skipped.size()==1,"arbitrary field rejected");
  rejected("proxies: []\nproxies: []","duplicate root rejected");
  rejected("proxies: &anchor []","YAML anchor rejected");
  rejected("proxies: [*anchor]","YAML alias rejected");
  rejected("proxies: !!java.net.URL ['https://example.org']","unsafe custom tag rejected");
  rejected("proxies: []\n---\nproxies: []","multiple documents rejected");
  rejected("proxies: ["+"[".repeat(30)+"0"+"]".repeat(30)+"]","nesting bound");
  rejected("proxies: []\nnotes: "+"x".repeat(YamlImport.MAX_BYTES),"size bound");
  for(String bad:List.of("http://example.org/a","file:///sdcard/a","https://name:secret@example.org/a","https://example.org/a#fragment")){
    try{SubscriptionInput.validated(bad);throw new AssertionError("invalid URL");}catch(YamlImport.Rejected expected){System.out.println("PASS invalid subscription URL rejected");}
  }
  check(SubscriptionInput.validated("https://example.org/test").getScheme().equals("https"),"HTTPS URL accepted structurally, not fetched");
  System.out.println("TSUBASA_ONLY_IMPORT_TESTS_PASS");
 }
}
