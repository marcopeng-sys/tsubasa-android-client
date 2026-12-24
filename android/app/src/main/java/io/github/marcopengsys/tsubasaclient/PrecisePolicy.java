package io.github.marcopengsys.tsubasaclient;
import java.util.*;
/** Standalone precise route policy: original IPv4 tuple + app ownership, before either native backend.
 * Unknown/ambiguous ownership cannot produce DIRECT. Never inspect payload or log tuple. */
final class PrecisePolicy {
    static final int PROXY=0,DIRECT=1,DROP=2;
    interface Owner { int owner(Flow f); boolean permitsDirect(int uid); }
    static final class Flow {
        final long src,dst,seq; final int proto,sport,dport,flags;
        Flow(long s,long d,int p,int a,int b,int f,long seq){src=s;dst=d;proto=p;sport=a;dport=b;flags=f;this.seq=seq;}
        public boolean equals(Object o){if(!(o instanceof Flow))return false;Flow f=(Flow)o;return src==f.src&&dst==f.dst&&proto==f.proto&&sport==f.sport&&dport==f.dport;}
        public int hashCode(){return Objects.hash(src,dst,proto,sport,dport);}
    }
    private static long ipv4(byte[] a,int k){return ((long)(a[k]&255)<<24)|((long)(a[k+1]&255)<<16)|((a[k+2]&255)<<8)|(a[k+3]&255);}
    private static int u16(byte[] a,int k){return ((a[k]&255)<<8)|(a[k+1]&255);}
    static Flow parse(byte[] a,int n){
        if(n<20 || (a[0]>>>4&15)!=4) return null;
        int h=(a[0]&15)*4, p=a[9]&255,len=u16(a,2);
        if(h<20||h+4>n||len>n||len<h+4|| (u16(a,6)&0x3fff)!=0 || (p!=6&&p!=17))return null;
        if(p==6&&(len<h+20|| (a[h+12]>>>4&15)<5 || h+(a[h+12]>>>4&15)*4>len))return null;
        if(p==17&&(len<h+8||u16(a,h+4)<8||u16(a,h+4)>len-h))return null;
        int s=u16(a,h),d=u16(a,h+2);if(s==0||d==0)return null;
        return new Flow(ipv4(a,12),ipv4(a,16),p,s,d,p==6?a[h+13]&255:0,p==6?ipv4(a,h+4):0);
    }
    final List<RoutePlan.Range> direct;
    final Owner owner;
    private final LinkedHashMap<Flow,Entry> flows=new LinkedHashMap<>(512,.75f,true);
    private static final int MAX_FLOWS=8192;
    private static final class Entry { final int route,uid;final long seq;long touched;Entry(int r,int u,long t,long s){route=r;uid=u;touched=t;seq=s;} }
    long unknown;
    private final Set<Long> dns=new HashSet<>();
    PrecisePolicy(List<String> ranges,List<String> resolvers,Owner o){direct=RoutePlan.ranges(ranges);owner=o;for(String s:resolvers)dns.add(RoutePlan.ip(s));}
    private boolean country(long addr){
        int l=0,h=direct.size()-1;while(l<=h){int m=(l+h)>>>1;RoutePlan.Range r=direct.get(m);if(addr<r.lo)h=m-1;else if(addr>r.hi)l=m+1;else return true;}return false;
    }
    int route(byte[] a,int n,long now){
        Flow f=parse(a,n);if(f==null || !country(f.dst)||dns.contains(f.dst)||f.dport==53||f.dport==853)return PROXY;
        boolean syn=f.proto==6&&(f.flags&0x12)==0x02;
        Entry e=flows.get(f);
        long ttl=f.proto==6?600000L:60000L;
        if(e!=null&&((syn&&f.seq!=e.seq)||now-e.touched>ttl)){flows.remove(f);e=null;}
        // We never create a DIRECT path from midstream TCP. For UDP each datagram
        // revalidates identity, so recycled UDP source tuples cannot leak.
        if(e!=null){
            e.touched=now;
            if(e.route==PROXY)return PROXY;
            if(f.proto==17||syn){int actual=owner.owner(f);if(actual<10000)unknown++;if(actual!=e.uid||!owner.permitsDirect(e.uid))return DROP;}
            return DIRECT;
        }
        if(f.proto==6&&!syn)return PROXY;
        if(flows.size()>=MAX_FLOWS){
            Iterator<Map.Entry<Flow,Entry>> it=flows.entrySet().iterator();
            while(it.hasNext()){Map.Entry<Flow,Entry> v=it.next();long t=v.getKey().proto==6?600000L:60000L;if(now-v.getValue().touched>t)it.remove();else break;}
            if(flows.size()>=MAX_FLOWS)return PROXY;
        }
        int uid=owner.owner(f);if(uid<10000)unknown++;
        int route=uid>=10000&&owner.permitsDirect(uid)?DIRECT:PROXY;
        flows.put(f,new Entry(route,uid,now,f.seq));
        return route;
    }
}
