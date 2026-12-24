package io.github.marcopengsys.tsubasaclient;
import android.content.Context;
import android.net.ConnectivityManager;
import android.os.ParcelFileDescriptor;
import android.system.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import mobile.Mobile;
/** One original adapter; direct stack and existing backend see disjoint outbound flows. */
final class PreciseAdapter implements AutoCloseable {
    final PrecisePolicy policy; final ParcelFileDescriptor tun;
    final AtomicBoolean stop; final int mtu;
    private boolean directRunning;
    private long direct,proxy,dropped;
    PreciseAdapter(Context c,ParcelFileDescriptor t,int mtu,List<String> direct,List<String> dns,AtomicBoolean stop) {
        this.tun=t;this.mtu=mtu;this.stop=stop;
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        policy=new PrecisePolicy(direct,dns,new PrecisePolicy.Owner(){
            public int owner(PrecisePolicy.Flow f){
                try{return cm.getConnectionOwnerUid(f.proto,addr(f.src,f.sport),addr(f.dst,f.dport));}
                catch(Exception e){return -1;}
            }
            public boolean permitsDirect(int uid){
                try{
                    String[] packages=c.getPackageManager().getPackagesForUid(uid);
                    if(packages==null||packages.length==0)return false;
                    for(String p:packages){
                        if(p==null||p.equals("com.openai.chatgpt")||p.equals("jp.naver.line.android")||
                           p.equals("com.google.android.gms")||p.equals("com.google.android.gsf")||
                           p.equals("com.android.vending"))return false;
                    }
                    return true;
                }catch(RuntimeException e){return false;}
            }
        });
    }
    private static InetSocketAddress addr(long a,int port)throws UnknownHostException{
        return new InetSocketAddress(InetAddress.getByAddress(new byte[]{(byte)(a>>>24),(byte)(a>>>16),(byte)(a>>>8),(byte)a}),port);
    }
    void startDirect()throws Exception {
        Mobile.startDirect(mtu,packet->writeTun(packet,packet.length));
        directRunning=true;
    }
    private synchronized void writeTun(byte[] packet,int n){
        if(stop.get())return;
        try{Os.write(tun.getFileDescriptor(),packet,0,n);}
        catch(ErrnoException e){if(e.errno!=OsConstants.EAGAIN&&e.errno!=OsConstants.EINTR)stop.set(true);}
        catch(IOException e){stop.set(true);}
    }
    void dispatch(byte[] packet,int n)throws Exception{
        int route=policy.route(packet,n,android.os.SystemClock.elapsedRealtime());
        if(route==PrecisePolicy.DIRECT){direct++;Mobile.inputDirect(Arrays.copyOf(packet,n));return;}
        if(route==PrecisePolicy.DROP){dropped++;return;}
        proxy++;
        Mobile.inputPacket(Arrays.copyOf(packet,n));
    }
    public void close()throws IOException{
        if(directRunning){directRunning=false;Mobile.stopDirect();}
        android.util.Log.i("TsubasaDiag","PRECISE_COUNTERS DIRECT="+direct+" PROXY="+proxy+" DROP="+dropped+" UNKNOWN="+policy.unknown);
    }
}
