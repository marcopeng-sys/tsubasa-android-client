package io.github.marcopengsys.tsubasaclient;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Exact unsigned IPv4 ranges. Country classification is allocation-based, not domain/geolocation. */
final class RoutePlan {
    static final String GLOBAL="global",LAN_ONLY="lan",CN_LAN="cn-lan";
    static final String ASSET="cn-ipv4-apnic-20261224.txt";
    static final String COUNTRY_SHA256="ccd42133c1fb4c972808b530978d88b40e7ee4438797e2d62502a0668b45d02b";
    static final int COUNTRY_PREFIXES=5497;
    static final long COUNTRY_ADDRESSES=342940160L;
    static final int MIN_SPLIT_API=33;
    static final long LIMIT=1L<<32;
    static final List<String> LAN=Collections.unmodifiableList(Arrays.asList("10.0.0.0/8","172.16.0.0/12","192.168.0.0/16","169.254.0.0/16"));
    static final class Range {
        final long lo,hi; Range(long lo,long hi){if(lo<0||hi<lo||hi>=LIMIT)throw invalid("range");this.lo=lo;this.hi=hi;}
        long length(){return hi-lo+1;}
    }
    final boolean split;
    final List<String> excluded, included;
    final long excludedAddresses;
    private RoutePlan(boolean split,List<String> excluded,List<String> included,long n){
        this.split=split;this.excluded=Collections.unmodifiableList(excluded);this.included=Collections.unmodifiableList(included);this.excludedAddresses=n;
    }
    private static IllegalArgumentException invalid(String reason){return new IllegalArgumentException("Invalid routing configuration: "+reason);}
    static long ip(String value){
        if(value==null)throw invalid("IPv4");
        String[] p=value.split("\\.",-1); if(p.length!=4)throw invalid("IPv4");
        long v=0;
        for(String s:p){if(s.isEmpty()||s.length()>3||(s.length()>1&&s.charAt(0)=='0'))throw invalid("IPv4 octet");int x=0;for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c<'0'||c>'9')throw invalid("IPv4 octet");x=x*10+c-'0';}if(x>255)throw invalid("IPv4 octet");v=(v<<8)|x;}
        return v;
    }
    static Range cidr(String value){
        if(value==null)throw invalid("CIDR");
        String[] p=value.split("/",-1); if(p.length!=2||!p[1].matches("0|[1-9][0-9]?"))throw invalid("CIDR");
        int bits=Integer.parseInt(p[1]); if(bits>32)throw invalid("CIDR length");
        long len=1L<<(32-bits),start=ip(p[0])/len*len;
        return new Range(start,start+len-1);
    }
    static String format(long v){return (v>>>24)+"."+((v>>>16)&255)+"."+((v>>>8)&255)+"."+(v&255);}
    static List<Range> merge(Collection<Range> input){
        List<Range> sorted=new ArrayList<>(input);sorted.sort(Comparator.comparingLong(r->r.lo));
        List<Range> out=new ArrayList<>();
        for(Range r:sorted){
            if(out.isEmpty()||r.lo>out.get(out.size()-1).hi+1){out.add(r);continue;}
            Range top=out.remove(out.size()-1);out.add(new Range(top.lo,Math.max(top.hi,r.hi)));
        }return out;
    }
    static List<Range> subtract(List<Range> source,List<Range> cuts){
        List<Range> out=new ArrayList<>();
        for(Range r:source){
            long p=r.lo;
            for(Range c:cuts){if(c.hi<p)continue;if(c.lo>r.hi)break;
                if(c.lo>p)out.add(new Range(p,Math.min(r.hi,c.lo-1)));
                p=Math.max(p,c.hi+1);if(p>r.hi)break;
            }
            if(p<=r.hi)out.add(new Range(p,r.hi));
        }return out;
    }
    static List<String> summarize(Collection<Range> ranges){
        List<String> out=new ArrayList<>();
        for(Range r:ranges){long p=r.lo;while(p<=r.hi){
            long alignment=p==0?LIMIT:Long.lowestOneBit(p);
            long fit=Long.highestOneBit(r.hi-p+1),size=Math.min(alignment,fit);
            int bits=32-Long.numberOfTrailingZeros(size);
            out.add(format(p)+"/"+bits);p+=size;
        }}return out;
    }
    static List<Range> ranges(Collection<String> cidrs){List<Range> out=new ArrayList<>();for(String s:cidrs)out.add(cidr(s));return merge(out);}
    static long count(Collection<Range> ranges){long n=0;for(Range r:ranges)n+=r.length();return n;}
    static boolean contains(Collection<String> list,String address){long a=ip(address);for(String s:list){Range r=cidr(s);if(r.lo<=a&&a<=r.hi)return true;}return false;}
    static List<String> loadCountry(InputStream in) throws IOException {
        if(in==null)throw invalid("country asset missing");
        byte[] data;try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=input.read(buf))!=-1){out.write(buf,0,n);if(out.size()>262144)throw invalid("country asset too large");}data=out.toByteArray();
        }
        StringBuilder hash=new StringBuilder();
        try{for(byte b:MessageDigest.getInstance("SHA-256").digest(data))hash.append(String.format(Locale.ROOT,"%02x",b&255));}catch(Exception e){throw new IOException("Country hash unavailable",e);}
        if(!COUNTRY_SHA256.contentEquals(hash))throw invalid("country asset digest");
        String text=new String(data,StandardCharsets.US_ASCII);if(!text.endsWith("\n"))throw invalid("country asset newline");
        List<String> lines=Arrays.asList(text.substring(0,text.length()-1).split("\n",-1));
        List<Range> merged=ranges(lines);
        if(lines.size()!=COUNTRY_PREFIXES||count(merged)!=COUNTRY_ADDRESSES||!summarize(merged).equals(lines))throw invalid("country asset structure");
        return Collections.unmodifiableList(lines);
    }
    static boolean isPreset(String preset){return GLOBAL.equals(preset)||LAN_ONLY.equals(preset)||CN_LAN.equals(preset);}
    static String display(String preset){return LAN_ONLY.equals(preset)?"Precise LAN":CN_LAN.equals(preset)?"Precise CN/LAN":"Global";}
    static RoutePlan create(boolean split,int sdk,List<String> country,String tun,int prefix,List<String> dns){
        return createPreset(split?CN_LAN:GLOBAL,sdk,country,tun,prefix,dns);
    }
    static RoutePlan createPreset(String preset,int sdk,List<String> country,String tun,int prefix,List<String> dns){
        if(!isPreset(preset))throw invalid("routing preset");
        if(GLOBAL.equals(preset))return new RoutePlan(false,new ArrayList<>(),new ArrayList<>(Collections.singletonList("0.0.0.0/0")),0);
        if(sdk<MIN_SPLIT_API)throw invalid("CN split requires Android 13 or newer");
        if(dns==null||dns.isEmpty()||(CN_LAN.equals(preset)&&(country==null||country.isEmpty())))throw invalid("country/DNS missing");
        List<Range> d=new ArrayList<>(ranges(LAN));if(CN_LAN.equals(preset))d.addAll(ranges(country));d=merge(d);
        List<Range> protect=new ArrayList<>();protect.add(cidr(tun+"/"+prefix));for(String addr:dns){long a=ip(addr);protect.add(new Range(a,a));}
        List<Range> direct=subtract(d,merge(protect));long n=count(direct);
        if(n<=0||n>=LIMIT)throw invalid("unexpected route coverage");
        List<String> exclude=summarize(direct);
        // Exact complement is used for independent coverage checks; not installed on pre-33.
        List<Range> complement=subtract(Collections.singletonList(new Range(0,LIMIT-1)),direct);
        if(count(complement)+n!=LIMIT||exclude.size()>8192)throw invalid("route count/coverage");
        List<String> include=summarize(complement);
        for(String addr:dns)if(contains(exclude,addr)||!contains(include,addr))throw invalid("DNS exception");
        return new RoutePlan(true,exclude,include,n);
    }
}
