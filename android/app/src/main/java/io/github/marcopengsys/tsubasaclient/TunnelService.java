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
    static volatile String healthDetail="Path health: not running\n"+HealthSnapshot.unavailable();
    static volatile String diagnostics=Diagnostics.report("idle","READY",0,"none");
    private final AtomicBoolean stopping=new AtomicBoolean(false), started=new AtomicBoolean(false);
    private volatile ParcelFileDescriptor adapter;
    private volatile PreciseAdapter precise;
    private static final AtomicBoolean engineBusy = new AtomicBoolean(false);
    static boolean busy(){return engineBusy.get();}
    private static final String CHANNEL="tsubasa";
    private volatile boolean activeWechat,activeUdp;
    private volatile String activePreset=RoutePlan.GLOBAL;
    private volatile int activeBypassCount;
    private volatile String underlay="UNKNOWN";
    private volatile ConnectivityManager.NetworkCallback underlayCallback;
    private final java.util.concurrent.atomic.AtomicInteger underlayChanges=new java.util.concurrent.atomic.AtomicInteger();
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null && "disconnect".equals(intent.getAction())){if("notification".equals(intent.getStringExtra("origin")))android.util.Log.i("TsubasaDiag","NOTIFICATION_STOP_ACTION");requestStop(); return START_NOT_STICKY;}
        if(!started.compareAndSet(false,true)) return START_NOT_STICKY;
        if(!engineBusy.compareAndSet(false,true)){status="Previous connection is stopping; try again.";diagnostics=Diagnostics.report("service-start","ENGINE_BUSY",0,"none");stopSelf();return START_NOT_STICKY;}
        if(intent==null || intent.getStringExtra("config")==null){engineBusy.set(false);stopSelf();return START_NOT_STICKY;}
        String config=intent.getStringExtra("config");String preset=intent.getStringExtra("routePreset");if(!RoutePlan.isPreset(preset))preset=RoutePlan.GLOBAL; final String selectedPreset=preset;java.util.ArrayList<String> requested=intent.getStringArrayListExtra("bypassApps");boolean udp=intent.getBooleanExtra("udpStreams",false);intent.removeExtra("config");intent.removeExtra("udpStreams");intent.removeExtra("bypassApps");
        final java.util.ArrayList<String> bypass;try{bypass=AppBypassSettings.resolve(this,requested);}catch(IllegalArgumentException e){status="Invalid app bypass selection";engineBusy.set(false);stopSelf();return START_NOT_STICKY;}
        NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Tsubasa connection",NotificationManager.IMPORTANCE_LOW));
        activePreset=selectedPreset;activeWechat=bypass.contains(BuildConfig.WECHAT_PACKAGE);activeBypassCount=bypass.size();activeUdp=udp;
        pathDegraded=false;startUnderlay();healthDetail="Path health pending · Underlay "+underlay+"\n"+HealthSnapshot.unavailable();
        startForeground(1,notification("Connecting"));android.util.Log.i("TsubasaDiag","NOTIFICATION_STATE_CONNECTING");
        status="Connecting: Tsubasa";diagnostics=Diagnostics.report("native-start","STARTING",0,"none");
        new Thread(()->runTunnel(config,selectedPreset,bypass,udp),"vpn-worker").start();
        return START_NOT_STICKY;
    }
    private void runTunnel(String config,String preset,java.util.List<String> bypass,boolean udp){
        boolean split=!RoutePlan.GLOBAL.equals(preset);boolean wechat=bypass.contains(BuildConfig.WECHAT_PACKAGE);
        long startedAt=android.os.SystemClock.elapsedRealtime(); String phase="native-start";
        try{
            if(stopping.get())return;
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
            VpnSetup setup=establishVpn(preset,bypass,tun,prefix,dnsList,s.getInt("mtu"),false);
            ParcelFileDescriptor fd=setup.fd;RoutePlan plan=setup.plan;long planMs=setup.planMs,establishMs=setup.establishMs;
            if(stopping.get())return;
            if(split){precise=new PreciseAdapter(this,fd,s.getInt("mtu"),plan.excluded,dnsList,stopping);precise.startDirect();}
            phase="packet-loop";status="Connected • IPv4 VPN\n"+(split?RoutePlan.display(preset)+" (app + IP)":"Global")+ " • 0 system excluded prefixes"+(wechat?"\nWeChat: always direct":"")+"\nApp bypass: "+bypass.size()+" selected"+"\nUDP streams: "+(udp?"ON (experimental)":"OFF");
            notifyState("Connected");
            android.util.Log.i("TsubasaDiag","ROUTE_MODE="+(RoutePlan.CN_LAN.equals(preset)?"CN_LAN":RoutePlan.LAN_ONLY.equals(preset)?"LAN_ONLY":"GLOBAL")+" EXCLUDES=0 INTERNAL="+plan.excluded.size()+" PLAN_MS="+planMs+" ESTABLISH_MS="+establishMs+" TOTAL_MS="+(android.os.SystemClock.elapsedRealtime()-startedAt));
            diagnostics=Diagnostics.report("connected","OK",android.os.SystemClock.elapsedRealtime()-startedAt,safeCoreLogs());
            new Thread(this::monitorHealth,"tsubasa-health").start();
            byte[] buffer=new byte[65535];
            StructPollfd poll=new StructPollfd();poll.fd=fd.getFileDescriptor();poll.events=(short)OsConstants.POLLIN;
            while(!stopping.get()&&Mobile.tunnelRunning()){
                poll.revents=0;
                if(Os.poll(new StructPollfd[]{poll},250)<=0)continue;
                if((poll.revents&OsConstants.POLLIN)==0)break;
                try{int n=Os.read(fd.getFileDescriptor(),buffer,0,buffer.length);if(n<0)break;if(n>0){if(precise!=null)precise.dispatch(buffer,n);else Mobile.inputPacket(Arrays.copyOf(buffer,n));}}
                catch(ErrnoException e){if(e.errno!=OsConstants.EAGAIN&&e.errno!=OsConstants.EINTR)throw e;}
            }
            if(!stopping.get()){status="Connection failed: packet loop ended";diagnostics=Diagnostics.report(phase,"CORE_OR_TUN_ENDED",android.os.SystemClock.elapsedRealtime()-startedAt,safeCoreLogs());}
        }catch(Exception e){
            if(!stopping.get()){status="Connection failed: "+phase+" / "+Diagnostics.category(e);diagnostics=Diagnostics.report(phase,Diagnostics.category(e),android.os.SystemClock.elapsedRealtime()-startedAt,safeCoreLogs());}
        }finally{
            stopping.set(true);closePrecise();closeAdapter();
            android.util.Log.i("TsubasaDiag","STOP_NATIVE_BEGIN");
            try { Mobile.stopTunnel(); android.util.Log.i("TsubasaDiag","STOP_NATIVE_DONE"); }
            catch(RuntimeException e){status="Connection failed: native stop";diagnostics=Diagnostics.report("native-stop",Diagnostics.category(e),android.os.SystemClock.elapsedRealtime()-startedAt,"none");android.util.Log.i("TsubasaDiag","STOP_NATIVE_ERROR");}
            finally {
                pathDegraded=false;stopUnderlay();healthDetail="Path monitoring stopped · Last underlay "+underlay+"\n"+HealthSnapshot.unavailable();engineBusy.set(false);
                stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
                if(!status.startsWith("Connection failed")){status="Disconnected";diagnostics=Diagnostics.report("stopped","OK",android.os.SystemClock.elapsedRealtime()-startedAt,"none");}
            }
        }
    }
    private static final class VpnSetup {
        final ParcelFileDescriptor fd; final RoutePlan plan; final long planMs,establishMs;
        VpnSetup(ParcelFileDescriptor fd,RoutePlan plan,long planMs,long establishMs){this.fd=fd;this.plan=plan;this.planMs=planMs;this.establishMs=establishMs;}
    }
    private VpnSetup establishVpn(String preset,java.util.List<String> bypass,String tun,int prefix,java.util.List<String> dnsList,int mtu,boolean blocking)throws Exception{
            long planStart=android.os.SystemClock.elapsedRealtime();
            java.util.List<String> cn=RoutePlan.CN_LAN.equals(preset)?RoutePlan.loadCountry(getAssets().open(RoutePlan.ASSET)):null;
            RoutePlan plan=RoutePlan.createPreset(preset,android.os.Build.VERSION.SDK_INT,cn,tun,prefix,dnsList);
            
            Builder b=new Builder().setSession("Tsubasa Client").setMtu(mtu).setBlocking(blocking)
                    .addAddress(tun,prefix).addRoute("0.0.0.0",0);
            // Full device route except explicitly bypassed apps. Internal policy classifies flows.
            long planMs=android.os.SystemClock.elapsedRealtime()-planStart;
            // All transport and intentional direct sockets originate in our own app.
            // Excluding only this app avoids recursing its sockets into the VPN.
            b.addDisallowedApplication(getPackageName());
            for(String pkg:bypass){if(AppBypassSettings.eligible(this,pkg))b.addDisallowedApplication(pkg);else throw new IOException("App bypass changed before connection");}
            for(String resolver:dnsList)b.addDnsServer(resolver);
            // No IPv6 addresses/routes/allowFamily: Android blocks that family.
            
            long establishStart=android.os.SystemClock.elapsedRealtime();
            ParcelFileDescriptor fd=b.establish();
            long establishMs=android.os.SystemClock.elapsedRealtime()-establishStart;
            if(fd==null)throw new IOException("VPN not established");
            adapter=fd;
            return new VpnSetup(fd,plan,planMs,establishMs);

    }
    private Notification notification(String state){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop=new Intent(this,TunnelService.class).setAction("disconnect").putExtra("origin","notification");
        PendingIntent stopPending=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        String text=state+" · "+RoutePlan.display(activePreset)+(activeWechat?" · WeChat direct":"")+(activeBypassCount>0?" · "+activeBypassCount+" bypass app(s)":"")+(activeUdp?" · UDP streams":"");
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_notification_wing).setContentTitle("Tsubasa Client").setContentText(text).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Disconnect",stopPending).build()).build();
    }
    private void notifyState(String state){
        try{getSystemService(NotificationManager.class).notify(1,notification(state));android.util.Log.i("TsubasaDiag","NOTIFICATION_STATE_"+state.toUpperCase(java.util.Locale.ROOT));}
        catch(SecurityException denied){android.util.Log.i("TsubasaDiag","NOTIFICATION_NOT_VISIBLE");}
    }
    private synchronized void updateUnderlay(){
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
            underlayChanges.incrementAndGet();if(!stopping.get())healthDetail="Path health pending · Underlay "+next+"\n"+HealthSnapshot.unavailable();android.util.Log.i("TsubasaDiag","UNDERLAY_CHANGED "+was+" "+next);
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
        boolean priorDegraded=false;int sampleGeneration=underlayChanges.get();
        while(!stopping.get()&&Mobile.tunnelRunning()){
            updateUnderlay();
            try{
                JSONObject reply=new JSONObject(Mobile.tunnelControl("GET","/status",""));
                if(reply.optInt("status",503)!=200)throw new IOException("no status");
                JSONObject body=new JSONObject(reply.getString("body"));
                JSONObject stats=body.optJSONObject("stats");
                int generation=underlayChanges.get();
                boolean fresh=generation==sampleGeneration&&!"NONE".equals(underlay);
                // Suppress the first snapshot after a network change. Later values
                // are the native rolling *session* estimates, not a new-link test.
                sampleGeneration=generation;
                HealthSnapshot h=HealthSnapshot.read(body,fresh);
                long up=stats==null?0:stats.optLong("bytes_up",0),down=stats==null?0:stats.optLong("bytes_down",0);
                boolean degraded=(h.total>0&&h.dead==h.total)||"NONE".equals(underlay);
                String estimate=degraded?"DEGRADED":(h.total==0?"UNKNOWN":"AVAILABLE");
                String sample="Path "+estimate+" · "+h.active+"/"+h.total+" active, "+h.dead+" dead · Tunnel RTT (min) "+(h.minRtt<0?"—":h.minRtt+"ms")+"\nUnderlay "+underlay+" (changes "+generation+") · Rx/Tx "+down+"/"+up+" B · path packets "+h.received+"/"+h.sent+" · flags "+safeCoreLogs()+"\n"+h.detail;
                synchronized(this){if(!stopping.get()&&generation==underlayChanges.get()){
                    healthDetail=sample;pathDegraded=degraded;
                    android.util.Log.i("TsubasaDiag","HEALTH_SAMPLE state="+estimate+" total="+h.total+" active="+h.active+" dead="+h.dead+" underlay="+underlay+" rx="+h.received+" tx="+h.sent+" down="+down+" up="+up);
                    if(degraded!=priorDegraded){notifyState(degraded?"Path degraded":"Connected");priorDegraded=degraded;}
                }}
            }catch(Exception e){synchronized(this){if(!stopping.get()){healthDetail="Path health unavailable · Underlay "+underlay+"\n"+HealthSnapshot.unavailable();android.util.Log.i("TsubasaDiag","HEALTH_SAMPLE_UNKNOWN");}}}
            try{Thread.sleep(2500);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
        }
    }
    private static String safeCoreLogs(){try{return Diagnostics.logFlags(Mobile.logs());}catch(Exception ignored){return "unavailable";}}
    private void closePrecise(){PreciseAdapter p=precise;precise=null;if(p!=null)try{p.close();}catch(Exception e){android.util.Log.i("TsubasaDiag","PRECISE_CLOSE_ERROR");}}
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
        synchronized(this){healthDetail="Path monitoring stopping\n"+HealthSnapshot.unavailable();}status="Disconnecting";notifyState("Disconnecting");diagnostics=Diagnostics.report("stop-requested","STOPPING",0,"none");
        // Never block the UI thread on descriptor I/O or native shutdown.
        // Only this service instance's adapter is closed; worker owns Mobile.stopTunnel.
        new Thread(this::closeAdapter,"tsubasa-close-adapter").start();
    }
    @Override public void onRevoke(){requestStop();super.onRevoke();}
    @Override public void onDestroy(){requestStop();super.onDestroy();}
}
