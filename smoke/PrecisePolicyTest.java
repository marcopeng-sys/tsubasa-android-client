package io.github.marcopengsys.tsubasaclient;
import java.util.*;
final class PrecisePolicyTest {
    static int uid=12000;
    static class O implements PrecisePolicy.Owner {
        public int owner(PrecisePolicy.Flow f){return uid;}
        public boolean permitsDirect(int v){return v==12000;}
    }
    static byte[] packet(int proto,int srcPort,int dstPort,int flags,int seq){
        byte[] b=new byte[proto==6?40:28];b[0]=0x45;b[3]=(byte)b.length;b[9]=(byte)proto;b[12]=10;b[15]=2;b[16]=10;b[19]=3;b[20]=(byte)(srcPort>>>8);b[21]=(byte)srcPort;b[22]=(byte)(dstPort>>>8);b[23]=(byte)dstPort;
        if(proto==6){b[27]=(byte)seq;b[32]=0x50;b[33]=(byte)flags;}else b[25]=8;
        return b;
    }
    static void eq(PrecisePolicy p,byte[] b,int expected,long t){int a=p.route(b,b.length,t);if(a!=expected)throw new AssertionError("expected "+expected+" actual "+a);}
    public static void main(String[] args){
        PrecisePolicy p=new PrecisePolicy(Arrays.asList("10.0.0.0/8"),Arrays.asList("10.0.0.53"),new O());
        byte[] a=packet(6,4000,443,2,1);eq(p,a,1,1);
        uid=12001;eq(p,a,2,2); // changed owner on same SYN cannot use direct
        eq(p,packet(6,4000,443,2,2),0,3); // recycled tuple new SYN protects app
        eq(p,packet(6,4001,443,2,1),0,4);
        uid=-1;eq(p,packet(6,4002,443,2,1),0,5);
        uid=12000;eq(p,packet(6,4003,53,2,1),0,6);
        eq(p,packet(6,4004,853,2,1),0,7);
        eq(p,packet(6,4005,443,16,1),0,8); // unknown midstream
        byte[] frag=packet(6,4006,443,2,1);frag[6]=0x20;eq(p,frag,0,9);
        byte[] d=packet(17,4007,443,0,0);eq(p,d,1,10);uid=-1;eq(p,d,2,11);uid=12001;eq(p,d,2,12);
        uid=12000;byte[] foreign=packet(17,4008,443,0,0);foreign[16]=8;eq(p,foreign,0,13);
        byte[] dns=packet(17,4009,443,0,0);dns[19]=53;eq(p,dns,0,14);
        System.out.println("PRECISE_POLICY_CONTRACT_PASS unknown="+p.unknown);
    }
}
