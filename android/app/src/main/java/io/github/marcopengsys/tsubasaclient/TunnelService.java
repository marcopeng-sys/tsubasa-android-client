package io.github.marcopengsys.tsubasaclient;

import android.app.*;
import android.content.Intent;
import android.net.VpnService;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.system.ErrnoException;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import mobile.Mobile;
import mobile.PacketFlow;

public final class TunnelService extends VpnService {
    static volatile String status="Disconnected";
    static volatile boolean pathDegraded=false;
    static volatile String healthDetail="Path health: not running";
    static volatile String diagnostics=Diagnostics.report("idle","READY",0,"none");
    private final AtomicBoolean stopping=new AtomicBoolean(false), started=new AtomicBoolean(false);
    private volatile ParcelFileDescriptor adapter;
    private static final AtomicBoolean engineBusy = new AtomicBoolean(false);
    static boolean busy(){return engineBusy.get();}
    private static final String CHANNEL="tsubasa";
    private volatile boolean activeSplit,activeWechat,activeUdp;
    private volatile String underlay="UNKNOWN";
    private volatile ConnectivityManager.NetworkCallback underlayCallback;
    private final java.util.concurrent.atomic.AtomicInteger underlayChanges=new java.util.concurrent.atomic.AtomicInteger();
    private volatile String activeEngine="tsubasa";
    private volatile ProxyCore activeProxy;
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null && "disconnect".equals(intent.getAction())){if("notification".equals(intent.getStringExtra("origin")))android.util.Log.i("TsubasaDiag","NOTIFICATION_STOP_ACTION");requestStop(); return START_NOT_STICKY;}
        if(!started.compareAndSet(false,true)) return START_NOT_STICKY;
        if(!engineBusy.compareAndSet(false,true)){status="Previous connection is stopping; try again.";diagnostics=Diagnostics.report("service-start","ENGINE_BUSY",0,"none");stopSelf();return START_NOT_STICKY;}
        if(intent==null || intent.getStringExtra("config")==null){engineBusy.set(false);stopSelf();return START_NOT_STICKY;}
        String config=intent.getStringExtra("config");String selected=intent.getStringExtra("engine");activeEngine=selected==null?"tsubasa":selected;boolean split=intent.getBooleanExtra("cnSplit",false);boolean wechat=intent.getBooleanExtra("wechatDirect",false);boolean udp="tsubasa".equals(activeEngine)&&intent.getBooleanExtra("udpStreams",false);intent.removeExtra("config");intent.removeExtra("engine");intent.removeExtra("udpStreams");
        NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Tsubasa connection",NotificationManager.IMPORTANCE_LOW));
        activeSplit=split;activeWechat=wechat;activeUdp=udp;
        pathDegraded=false;if("tsubasa".equals(activeEngine)){startUnderlay();healthDetail="Path health pending · Underlay "+underlay;}else healthDetail="Relay readiness pending · remote path health not monitored";
        startForeground(1,notification("Connecting"));android.util.Log.i("TsubasaDiag","NOTIFICATION_STATE_CONNECTING");
        status="Connecting: "+activeEngine;diagnostics=Diagnostics.report("native-start","STARTING",0,"none");
        final String engine=activeEngine;
        new Thread(()->{if("tsubasa".equals(engine))runTunnel(config,split,wechat,udp);else runProxy(config,engine,split,wechat);},"vpn-worker").start();
        return START_NOT_STICKY;
    }
    private void runTunnel(String config,boolean split,boolean wechat,boolean udp){
        long startedAt=android.os.SystemClock.elapsedRealtime(); String phase="native-start";
        try{
            if(stopping.get())return;
            ProxyCore.cleanupStale(this);
            Mobile.logs();
            String json=Mobile.startTunnel(config,"",new PacketFlow(){
                @Override public void writePacket(byte[] packet){
                    ParcelFileDescriptor p=adapter;
                    if(p!=null&&!stopping.get())try{Os.write(p.getFileDescriptor(),packet,0,packet.length);}catch(ErrnoException e){if(e.errno!=OsConstants.EAGAIN&&e.errno!=OsConstants.EINTR)stopping.set(true);}catch(IOException e){stopping.set(true);}
                }
            });
            if(stopping.get())return;
            phase="adapter-settings";status="Preparing Android VPN";
            JSONObject s=new JSONObject(json);
            String tun=s.getString("address");int prefix=s.getInt("prefix");
            JSONArray dns=s.getJSONArray("dns"); if(dns.length()==0) throw new IOException("Missing DNS");
            java.util.List<String> dnsList=new java.util.ArrayList<>();for(int n=0;n<dns.length();n++)dnsList.add(dns.getString(n));
            phase="route-install";
            VpnSetup setup=establishVpn(split,wechat,tun,prefix,dnsList,s.getInt("mtu"),false);
            ParcelFileDescriptor fd=setup.fd;RoutePlan plan=setup.plan;long planMs=setup.planMs,establishMs=setup.establishMs;
            if(stopping.get())return;
            phase="packet-loop";status="Connected • IPv4 VPN\n"+(split?"CN/LAN direct (IP)":"Global")+ " • "+plan.excluded.size()+" excluded prefixes"+(wechat?"\nWeChat: always direct":"")+"\nUDP streams: "+(udp?"ON (experimental)":"OFF");
            notifyState("Connected");
            android.util.Log.i("TsubasaDiag","ROUTE_MODE="+(split?"CN_LAN":"GLOBAL")+" EXCLUDES="+plan.excluded.size()+" PLAN_MS="+planMs+" ESTABLISH_MS="+establishMs+" TOTAL_MS="+(android.os.SystemClock.elapsedRealtime()-startedAt));
            diagnostics=Diagnostics.report("connected","OK",android.os.SystemClock.elapsedRealtime()-startedAt,safeCoreLogs());
            new Thread(this::monitorHealth,"tsubasa-health").start();
            byte[] buffer=new byte[65535];
            StructPollfd poll=new StructPollfd();poll.fd=fd.getFileDescriptor();poll.events=(short)OsConstants.POLLIN;
            while(!stopping.get()&&Mobile.tunnelRunning()){
                poll.revents=0;
                if(Os.poll(new StructPollfd[]{poll},250)<=0)continue;
                if((poll.revents&OsConstants.POLLIN)==0)break;
                try{int n=Os.read(fd.getFileDescriptor(),buffer,0,buffer.length);if(n<0)break;if(n>0)Mobile.inputPacket(Arrays.copyOf(buffer,n));}
                catch(ErrnoException e){if(e.errno!=OsConstants.EAGAIN&&e.errno!=OsConstants.EINTR)throw e;}
            }
            if(!stopping.get()){status="Connection failed: packet loop ended";diagnostics=Diagnostics.report(phase,"CORE_OR_TUN_ENDED",android.os.SystemClock.elapsedRealtime()-startedAt,safeCoreLogs());}
        }catch(Exception e){
            if(!stopping.get()){status="Connection failed: "+phase+" / "+Diagnostics.category(e);diagnostics=Diagnostics.report(phase,Diagnostics.category(e),android.os.SystemClock.elapsedRealtime()-startedAt,safeCoreLogs());}
        }finally{
            stopping.set(true);closeAdapter();
            android.util.Log.i("TsubasaDiag","STOP_NATIVE_BEGIN");
            try { Mobile.stopTunnel(); android.util.Log.i("TsubasaDiag","STOP_NATIVE_DONE"); }
            catch(RuntimeException e){status="Connection failed: native stop";diagnostics=Diagnostics.report("native-stop",Diagnostics.category(e),android.os.SystemClock.elapsedRealtime()-startedAt,"none");android.util.Log.i("TsubasaDiag","STOP_NATIVE_ERROR");}
            finally {
                pathDegraded=false;stopUnderlay();healthDetail="Path monitoring stopped · Last underlay "+underlay;engineBusy.set(false);
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
                if(!status.startsWith("Connection failed")){status="Disconnected";diagnostics=Diagnostics.report("stopped","OK",android.os.SystemClock.elapsedRealtime()-startedAt,"none");}
            }
        }
    }
    private static final class VpnSetup {
        final ParcelFileDescriptor fd; final RoutePlan plan; final long planMs,establishMs;
        VpnSetup(ParcelFileDescriptor fd,RoutePlan plan,long planMs,long establishMs){this.fd=fd;this.plan=plan;this.planMs=planMs;this.establishMs=establishMs;}
    }
    private VpnSetup establishVpn(boolean split,boolean wechat,String tun,int prefix,java.util.List<String> dnsList,int mtu,boolean blocking)throws Exception{
            long planStart=android.os.SystemClock.elapsedRealtime();
            java.util.List<String> cn=split?RoutePlan.loadCountry(getAssets().open(RoutePlan.ASSET)):null;
            RoutePlan plan=RoutePlan.create(split,android.os.Build.VERSION.SDK_INT,cn,tun,prefix,dnsList);
            
            Builder b=new Builder().setSession("Tsubasa Client").setMtu(mtu).setBlocking(blocking)
                    .addAddress(tun,prefix).addRoute("0.0.0.0",0);
            if(split){
                if(android.os.Build.VERSION.SDK_INT<RoutePlan.MIN_SPLIT_API)throw new IOException("Invalid split Android API");
                int installed=0;
                for(String excluded:plan.excluded){
                    RoutePlan.Range r=RoutePlan.cidr(excluded);long a=r.lo;
                    byte[] address={(byte)(a>>>24),(byte)(a>>>16),(byte)(a>>>8),(byte)a};
                    int bits=Integer.parseInt(excluded.substring(excluded.indexOf('/')+1));
                    try{b.excludeRoute(new android.net.IpPrefix(java.net.InetAddress.getByAddress(address),bits));installed++;}
                    catch(IllegalArgumentException e){android.util.Log.i("TsubasaDiag","ROUTE_EXCLUDE_REJECT_INDEX="+installed+" PREFIX_LENGTH="+bits);throw e;}
                }
                // Forced tunnel DNS and connected inner network explicitly win; excluded set is already carved.
                RoutePlan.Range subnet=RoutePlan.cidr(tun+"/"+prefix);
                b.addRoute(RoutePlan.format(subnet.lo),prefix);
                for(String resolver:dnsList)b.addRoute(resolver,32);
            }
            long planMs=android.os.SystemClock.elapsedRealtime()-planStart;
            // All transport and intentional direct sockets originate in our own app.
            // Excluding only this app avoids recursing its sockets into the VPN.
            b.addDisallowedApplication(getPackageName());
            if(wechat)b.addDisallowedApplication(BuildConfig.WECHAT_PACKAGE);
            for(String resolver:dnsList)b.addDnsServer(resolver);
            // No IPv6 addresses/routes/allowFamily: Android blocks that family.
            
            long establishStart=android.os.SystemClock.elapsedRealtime();
            ParcelFileDescriptor fd=b.establish();
            long establishMs=android.os.SystemClock.elapsedRealtime()-establishStart;
            if(fd==null)throw new IOException("VPN not established");
            adapter=fd;
            return new VpnSetup(fd,plan,planMs,establishMs);

    }
    private void runProxy(String config,String kind,boolean split,boolean wechat){
        final long startedAt=android.os.SystemClock.elapsedRealtime(); String phase="proxy-start";
        ProxyCore core=null;
        try{
            core=new ProxyCore(this,stopping); activeProxy=core;
            if(stopping.get())return;
            core.start(config,kind); config=null;
            if(stopping.get())return;
            phase="route-install";status="Preparing Android VPN";
            VpnSetup setup=establishVpn(split,wechat,ProxyCore.TUN,ProxyCore.PREFIX,java.util.Collections.singletonList(ProxyCore.DNS),ProxyCore.MTU,false);
            if(stopping.get())return;
            phase="bridge-start";core.startBridge(setup.fd);
            if(stopping.get())return;
            phase="proxy-loop";
            status="Connected • IPv4 VPN\n"+(split?"CN/LAN direct (IP)":"Global")+" • "+setup.plan.excluded.size()+" excluded prefixes"+(wechat?"\nWeChat: always direct":"")+"\nProtocol: "+kind;
            healthDetail="Initial relay readiness verified · ongoing remote path health not monitored";
            notifyState("Connected");
            android.util.Log.i("TsubasaDiag","ROUTE_MODE="+(split?"CN_LAN":"GLOBAL")+" EXCLUDES="+setup.plan.excluded.size()+" PLAN_MS="+setup.planMs+" ESTABLISH_MS="+setup.establishMs+" TOTAL_MS="+(android.os.SystemClock.elapsedRealtime()-startedAt)+" ENGINE="+kind.toUpperCase(java.util.Locale.ROOT));
            diagnostics=Diagnostics.report("connected","OK",android.os.SystemClock.elapsedRealtime()-startedAt,"none");
            core.awaitStop();
        }catch(Exception|LinkageError e){
            if(!stopping.get()){
                String error=(e instanceof IOException && e.getMessage()!=null && e.getMessage().matches("[A-Z_]+"))?e.getMessage():Diagnostics.category(e);
                status="Connection failed: "+phase+" / "+error;
                android.util.Log.i("TsubasaDiag","PROXY_CONNECTION_FAILED "+error);
                diagnostics=Diagnostics.report(phase,error,android.os.SystemClock.elapsedRealtime()-startedAt,"none");
            }
        }finally{
            stopping.set(true);android.util.Log.i("TsubasaDiag","STOP_NATIVE_BEGIN");
            try{if(core!=null)core.close();android.util.Log.i("TsubasaDiag","STOP_NATIVE_DONE");}
            catch(Exception e){status="Connection failed: proxy stop";diagnostics=Diagnostics.report("proxy-stop","CORE_CLEANUP_FAILED",android.os.SystemClock.elapsedRealtime()-startedAt,"none");android.util.Log.i("TsubasaDiag","STOP_NATIVE_ERROR");}
            finally{activeProxy=null;closeAdapter();pathDegraded=false;healthDetail="Proxy path monitoring: not running";engineBusy.set(false);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
                if(!status.startsWith("Connection failed")){status="Disconnected";diagnostics=Diagnostics.report("stopped","OK",android.os.SystemClock.elapsedRealtime()-startedAt,"none");}
            }
        }
    }
    private Notification notification(String state){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop=new Intent(this,TunnelService.class).setAction("disconnect").putExtra("origin","notification");
        PendingIntent stopPending=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String text=state+" · "+(!"tsubasa".equals(activeEngine)?activeEngine+" · ":"")+(activeSplit?"CN/LAN direct":"Global")+(activeWechat?" · WeChat direct":"")+(activeUdp?" · UDP streams":"");
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("Tsubasa Client").setContentText(text).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Disconnect",stopPending).build()).build();
    }
    private void notifyState(String state){
        try{getSystemService(NotificationManager.class).notify(1,notification(state));android.util.Log.i("TsubasaDiag","NOTIFICATION_STATE_"+state.toUpperCase(java.util.Locale.ROOT));}
        catch(SecurityException denied){android.util.Log.i("TsubasaDiag","NOTIFICATION_NOT_VISIBLE");}
    }
    private void updateUnderlay(){
        String next="UNKNOWN";
        try{
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            Network n=cm.getActiveNetwork();NetworkCapabilities c=n==null?null:cm.getNetworkCapabilities(n);
            if(n==null) next="NONE";
            else if(c!=null){
                if(c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))next="VPN_OR_UNKNOWN";
                else if(c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))next="WIFI";
                else if(c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))next="CELLULAR";
                else if(c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))next="ETHERNET";
                else next="OTHER";
            }
        }catch(RuntimeException ignored){}
        String was=underlay;underlay=next;
        if(!was.equals(next)&&!was.equals("UNKNOWN")){
            underlayChanges.incrementAndGet();android.util.Log.i("TsubasaDiag","UNDERLAY_CHANGED "+was+" "+next);
        }
    }
    private void startUnderlay(){
        updateUnderlay();
        try{
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            ConnectivityManager.NetworkCallback cb=new ConnectivityManager.NetworkCallback(){
                @Override public void onAvailable(Network n){updateUnderlay();}
                @Override public void onLost(Network n){updateUnderlay();}
                @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities c){updateUnderlay();}
            };
            cm.registerDefaultNetworkCallback(cb);underlayCallback=cb;
        }catch(RuntimeException ignored){}
    }
    private void stopUnderlay(){
        ConnectivityManager.NetworkCallback cb=underlayCallback;underlayCallback=null;
        if(cb!=null)try{getSystemService(ConnectivityManager.class).unregisterNetworkCallback(cb);}catch(RuntimeException ignored){}
    }
    private void monitorHealth(){
        boolean priorDegraded=false;
        while(!stopping.get()&&Mobile.tunnelRunning()){
            updateUnderlay();
            try{
                JSONObject reply=new JSONObject(Mobile.tunnelControl("GET","/status",""));
                if(reply.optInt("status",503)!=200)throw new IOException("no status");
                JSONObject body=new JSONObject(reply.getString("body"));JSONArray paths=body.optJSONArray("paths");
                JSONObject stats=body.optJSONObject("stats");
                int total=paths==null?0:paths.length(),dead=0,active=0;long sent=0,received=0,rtt=-1;
                for(int i=0;i<total;i++){JSONObject p=paths.getJSONObject(i);if(p.optBoolean("dead"))dead++;if(p.optBoolean("active"))active++;sent+=p.optLong("sent",0);received+=p.optLong("received",0);long v=p.optLong("rtt_ms",0);if(v>0&&(rtt<0||v<rtt))rtt=v;}
                long up=stats==null?0:stats.optLong("bytes_up",0),down=stats==null?0:stats.optLong("bytes_down",0);
                boolean degraded=(total>0&&dead==total)||"NONE".equals(underlay);
                String estimate=degraded?"DEGRADED":(total==0?"UNKNOWN":"AVAILABLE");
                String sample="Path "+estimate+" · "+active+"/"+total+" active, "+dead+" dead · RTT "+(rtt<0?"?":rtt+"ms")+"\nUnderlay "+underlay+" (changes "+underlayChanges.get()+") · Rx/Tx "+down+"/"+up+" B · path packets "+received+"/"+sent+" · flags "+safeCoreLogs();
                if(!stopping.get()){
                    healthDetail=sample;pathDegraded=degraded;
                    android.util.Log.i("TsubasaDiag","HEALTH_SAMPLE state="+estimate+" total="+total+" active="+active+" dead="+dead+" underlay="+underlay+" rx="+received+" tx="+sent+" down="+down+" up="+up);
                    if(degraded!=priorDegraded){notifyState(degraded?"Path degraded":"Connected");priorDegraded=degraded;}
                }
            }catch(Exception e){if(!stopping.get()){healthDetail="Path health unavailable · Underlay "+underlay;android.util.Log.i("TsubasaDiag","HEALTH_SAMPLE_UNKNOWN");}}
            try{Thread.sleep(2500);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
        }
    }
    private static String safeCoreLogs(){try{return Diagnostics.logFlags(Mobile.logs());}catch(Exception ignored){return "unavailable";}}
    private synchronized void closeAdapter(){
        ParcelFileDescriptor p=adapter;adapter=null;
        if(p!=null)try{p.close();android.util.Log.i("TsubasaDiag","STOP_TUN_CLOSED");}catch(IOException ignored){android.util.Log.i("TsubasaDiag","STOP_TUN_CLOSE_ERROR");}
    }
    private void requestStop(){
        if(!stopping.compareAndSet(false,true))return;
        android.util.Log.i("TsubasaDiag","SERVICE_STOP_REQUEST");
        if(!started.get()){
            status="Disconnected";diagnostics=Diagnostics.report("stopped","OK",0,"none");stopSelf();return;
        }
        status="Disconnecting";notifyState("Disconnecting");diagnostics=Diagnostics.report("stop-requested","STOPPING",0,"none");
        // Never block the UI thread on descriptor I/O or native shutdown.
        // Only this service instance's adapter is closed; worker owns Mobile.stopTunnel.
        if("tsubasa".equals(activeEngine))new Thread(this::closeAdapter,"tsubasa-close-adapter").start();
        else { ProxyCore p=activeProxy;if(p!=null)new Thread(p::cancelConnect,"proxy-cancel-connect").start(); }
    }
    @Override public void onRevoke(){requestStop();super.onRevoke();}
    @Override public void onDestroy(){requestStop();super.onDestroy();}
}
