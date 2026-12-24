package io.github.marcopengsys.tsubasaclient;
import java.io.*;
import java.util.*;
public final class RoutePlanTest {
    static void check(boolean x,String m){if(!x)throw new AssertionError(m);System.out.println("PASS "+m);}
    static void rejects(Runnable f,String m){try{f.run();throw new AssertionError(m);}catch(IllegalArgumentException expected){System.out.println("PASS "+m);}}
    public static void main(String[] args)throws Exception{
      check(RoutePlan.summarize(RoutePlan.ranges(Arrays.asList("1.0.0.123/24","1.0.0.0/25","1.0.1.0/24"))).equals(Collections.singletonList("1.0.0.0/23")),"normalize overlap and adjacency");
      check(RoutePlan.summarize(RoutePlan.ranges(Arrays.asList("0.0.0.0/1","128.0.0.0/1"))).equals(Collections.singletonList("0.0.0.0/0")),"unsigned IPv4 full range");
      check(RoutePlan.ip("255.255.255.255")==4294967295L,"max IPv4");
      rejects(()->RoutePlan.cidr("1.2.3.4/33"),"reject prefix >32");
      rejects(()->RoutePlan.cidr("1.2.3.256/24"),"reject invalid octet");
      rejects(()->RoutePlan.cidr("01.2.3.4/24"),"reject ambiguous leading zero");
      rejects(()->RoutePlan.cidr("example.com/24"),"reject hostname");
      List<String> synthetic=Arrays.asList("1.0.0.0/24","1.0.1.0/24","8.8.8.0/24");
      RoutePlan s=RoutePlan.create(true,35,synthetic,"10.77.0.2",30,Arrays.asList("10.77.0.1","8.8.8.8"));
      check(RoutePlan.contains(s.excluded,"1.0.0.0")&&RoutePlan.contains(s.excluded,"1.0.1.255")&&!RoutePlan.contains(s.excluded,"1.0.2.0"),"exact boundary");
      check(RoutePlan.contains(s.excluded,"192.168.98.1")&&RoutePlan.contains(s.excluded,"172.31.255.255")&&RoutePlan.contains(s.excluded,"169.254.1.1"),"LAN exclusions");
      check(!RoutePlan.contains(s.excluded,"127.0.0.1"),"loopback left to OS; Android Builder rejects explicit loopback route");
      check(!RoutePlan.contains(s.excluded,"10.77.0.1")&&!RoutePlan.contains(s.excluded,"10.77.0.3")&&RoutePlan.contains(s.excluded,"10.77.0.4"),"tunnel subnet protected");
      check(!RoutePlan.contains(s.excluded,"8.8.8.8")&&RoutePlan.contains(s.excluded,"8.8.8.7")&&RoutePlan.contains(s.excluded,"8.8.8.9"),"DNS singleton exception");
      check(RoutePlan.contains(s.included,"8.8.8.8")&&!RoutePlan.contains(s.included,"8.8.8.7")&&RoutePlan.contains(s.included,"255.255.255.255"),"complement boundary and DNS");
      check(RoutePlan.count(RoutePlan.ranges(s.excluded))+RoutePlan.count(RoutePlan.ranges(s.included))==RoutePlan.LIMIT,"exact partition");
      RoutePlan g=RoutePlan.create(false,26,null,null,0,null);
      check(g.excluded.isEmpty()&&g.included.equals(Collections.singletonList("0.0.0.0/0")),"global unchanged API26");
      rejects(()->RoutePlan.create(true,32,synthetic,"10.77.0.2",30,Collections.singletonList("10.77.0.1")),"older API split rejected");
      rejects(()->RoutePlan.create(true,35,Collections.emptyList(),"10.77.0.2",30,Collections.singletonList("10.77.0.1")),"empty country rejected");
      try {RoutePlan.loadCountry(new ByteArrayInputStream("1.0.0.0/24\n".getBytes("US-ASCII")));throw new AssertionError("bad asset");}catch(IllegalArgumentException ok){System.out.println("PASS wrong asset digest rejected");}
      List<String> country=RoutePlan.loadCountry(new FileInputStream(args[0]));
      check(country.size()==5497,"pinned real APNIC list");
      RoutePlan a=RoutePlan.create(true,35,country,"10.77.0.2",30,Collections.singletonList("10.77.0.1"));
      check(RoutePlan.contains(a.excluded,"1.0.1.1")&&!RoutePlan.contains(a.excluded,"1.0.0.1")&&RoutePlan.contains(a.included,"198.18.0.1"),"real CN and foreign classification");
      check(RoutePlan.contains(a.included,"10.77.0.1")&&!RoutePlan.contains(a.excluded,"10.77.0.1"),"actual DNS route exception");
      System.out.println("REAL_EXCLUDES="+a.excluded.size()+" EXACT_COMPLEMENT="+a.included.size()+" DIRECT_IPV4="+a.excludedAddresses);
    }
}
