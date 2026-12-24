package io.github.marcopengsys.tsubasaclient;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import hev.htproxy.TProxyService;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/** One owned, local, authenticated SOCKS process + one TUN bridge. Never logs profiles. */
final class ProxyCore implements AutoCloseable {
    static final String TUN="10.77.0.2";
    static final int PREFIX=24,MTU=1380;
    static final String DNS=BuildConfig.MULTICORE_TEST?"198.18.0.1":"1.1.1.1";
    private static final String TAG="TsubasaDiag";
    private final Context context;
    private final AtomicBoolean stop;
    private final File root;
    private File config,bridgeConfig;
    private java.lang.Process process;
    private boolean bridge=false;
    private volatile Socket connectingSocket;
    private int port;
    private String user,pass;
    ProxyCore(Context c,AtomicBoolean stop){context=c;this.stop=stop;root=c.getNoBackupFilesDir();}

    static void cleanupStale(Context c)throws IOException{
        File dir=c.getNoBackupFilesDir();File[] files=dir.listFiles((d,n)->n.startsWith("proxy-core-session-")||n.startsWith("proxy-bridge-session-"));
        if(files==null)throw new IOException("PRIVATE_DIR");
        for(File f:files)if(!f.delete())throw new IOException("STALE_CONFIG_CLEANUP");
    }
    private static String random(){byte[] b=new byte[18];new SecureRandom().nextBytes(b);StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    private static void check(boolean ok,String code)throws IOException{if(!ok)throw new IOException(code);}
    private void ensureRunning()throws IOException{check(!stop.get(),"STOP_REQUESTED");check(process!=null&&process.isAlive(),"CORE_EXITED");}
    private File privateWrite(String prefix,String suffix,String data)throws IOException{
        File f=File.createTempFile(prefix,suffix,root);
        try{
            check(f.setReadable(false,false)&&f.setWritable(false,false)&&f.setReadable(true,true)&&f.setWritable(true,true),"CONFIG_MODE");
            try(FileOutputStream out=new FileOutputStream(f,false)){out.write(data.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            return f;
        }catch(IOException ex){f.delete();throw ex;}
    }
    private static boolean testIpv4(String host){try{RoutePlan.ip(host);return true;}catch(IllegalArgumentException e){return false;}}
    void start(String raw,String kind)throws Exception{
        cleanupStale(context);
        check(raw!=null&&raw.length()>5&&raw.length()<24000,"PROFILE_SIZE");
        JSONObject o=new JSONObject(raw);
        String type=o.getString("type");
        check(("hysteria2".equals(kind)&&"hysteria2".equals(type))||("trojan".equals(kind)&&"trojan".equals(type))||(("vless-reality".equals(kind)||"vless-ws".equals(kind)||"vless-tcp-vision".equals(kind))&&"vless".equals(type)),"PROFILE_ENGINE_MISMATCH");
        check("proxy".equals(o.getString("tag"))&&o.getInt("server_port")>0&&o.getInt("server_port")<65536,"PROFILE_SHAPE");
        check(!"tcp".equals(o.optString("network")),"PROFILE_UDP_REQUIRED");
        JSONObject tls=o.getJSONObject("tls");
        check(tls.optBoolean("enabled",false)&&!tls.optString("server_name").isEmpty(),"TLS_REQUIRED");
        // No arbitrary core input: only this internal profile converter's single outbound is used.
        if(tls.has("certificate")&&!BuildConfig.MULTICORE_TEST)throw new IOException("TEST_CA_FORBIDDEN");
        if(BuildConfig.MULTICORE_TEST && tls.optBoolean("insecure")){
            // Only the separately asserted explicit-approval import experiment may
            // use a local self-signed synthetic peer. All regular secure and remote
            // negative fixtures keep certificate validation on; no real address.
            int testPort=o.getInt("server_port");
            check("10.0.2.2".equals(o.getString("server"))&&
                (("trojan".equals(kind)&&testPort==18447)||("vless-tcp-vision".equals(kind)&&testPort==18448)),"TEST_TLS_REQUIRED");
        }
        if(tls.optBoolean("insecure")&&!Profile.allowsExplicitUnsafeTls(kind))throw new IOException("UNSAFE_TLS_PROFILE_TYPE");
        if("vless-reality".equals(kind))check(tls.getJSONObject("reality").optBoolean("enabled")&&"xtls-rprx-vision".equals(o.optString("flow")),"REALITY_REQUIRED");
        if("vless-ws".equals(kind))check("ws".equals(o.getJSONObject("transport").getString("type"))&&!tls.optBoolean("insecure"),"WS_TLS_REQUIRED");
        if("vless-tcp-vision".equals(kind))check("xtls-rprx-vision".equals(o.optString("flow"))&&!o.has("transport")&&!tls.has("reality"),"TCP_TLS_VISION_REQUIRED");
        if("trojan".equals(kind))check(!o.optString("password").isEmpty()&&!o.has("transport")&&!tls.has("reality")&&!o.has("flow"),"TROJAN_TLS_REQUIRED");
        String host=o.getString("server");
        // Only the selected proxy peer hostname is bootstrapped on the underlying Android network.
        // Client/application DNS subsequently traverses this VPN; SNI/Host remain unchanged.
        if(!testIpv4(host)){
            check(host.matches("(?i)[a-z0-9][a-z0-9.-]{0,252}")&&!host.endsWith("."),"PEER_HOST");
            InetAddress[] candidates=InetAddress.getAllByName(host);
            String ip=null;for(InetAddress a:candidates)if(a instanceof Inet4Address){ip=a.getHostAddress();break;}
            check(ip!=null,"PEER_NO_IPV4");
            o.put("server",ip);
        }
        check(!stop.get(),"STOP_REQUESTED");
        try(ServerSocket socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){port=socket.getLocalPort();}
        user="s"+random();pass=random();
        JSONObject inbound=new JSONObject().put("type","mixed").put("tag","private-in").put("listen","127.0.0.1").put("listen_port",port)
           .put("users",new JSONArray().put(new JSONObject().put("username",user).put("password",pass)));
        JSONObject full=new JSONObject().put("inbounds",new JSONArray().put(inbound)).put("outbounds",new JSONArray().put(o))
           .put("log",new JSONObject().put("disabled",true)).put("route",new JSONObject().put("final","proxy"));
        config=privateWrite("proxy-core-session-",".json",full.toString());
        File libDir=new File(context.getApplicationInfo().nativeLibraryDir),exe=new File(libDir,"libsingbox_exec.so"),guard=new File(libDir,"libengine_guard.so");
        check(exe.canExecute()&&guard.canExecute(),"NATIVE_EXEC_POLICY");
        process=new ProcessBuilder(guard.getAbsolutePath(),exe.getAbsolutePath(),"run","-c",config.getAbsolutePath()).redirectErrorStream(true).start();
        final java.lang.Process own=process;
        Thread drain=new Thread(()->{try(InputStream in=own.getInputStream()){byte[] buffer=new byte[2048];while(in.read(buffer)!=-1){}}catch(IOException ignored){}},"proxy-log-drain");drain.setDaemon(true);drain.start();
        boolean ready=false;
        for(int i=0;i<60&&!stop.get();i++){
            ensureRunning();
            try{verifyAuth();ready=true;break;}catch(IOException e){Thread.sleep(150);}
        }
        check(ready,"SOCKS_START_OR_AUTH");
        Log.i(TAG,"SOCKS_AUTH_GATE_PASS");
        check(config.delete(),"CORE_CONFIG_DELETE");config=null;
        verifyRemote();
        Log.i(TAG,"PROXY_CONNECT_GATE_PASS");
        ensureRunning();
        String hev="tunnel:\n  mtu: "+MTU+"\n  ipv4: "+TUN+"\n  icmp: 'off'\nsocks5:\n  port: "+port+"\n  address: 127.0.0.1\n  udp: 'udp'\n  username: '"+user+"'\n  password: '"+pass+"'\nmisc:\n  log-level: error\n  log-file: '/dev/null'\n";
        bridgeConfig=privateWrite("proxy-bridge-session-",".yml",hev);
        user=null;pass=null;
    }
    void startBridge(ParcelFileDescriptor tun)throws Exception{
        ensureRunning();
        check(TProxyService.TProxyStartService(bridgeConfig.getAbsolutePath(),tun.getFd()),"HEV_START_FAILED");bridge=true;
        for(int i=0;i<50&&!TProxyService.TProxyIsRunning()&&!stop.get();i++)Thread.sleep(100);
        check(TProxyService.TProxyIsRunning(),"HEV_NOT_RUNNING");
        Log.i(TAG,"HEV_STARTED");
    }
    void awaitStop()throws Exception{
        while(!stop.get()){
            check(process!=null&&process.isAlive(),"CHILD_EXITED_EARLY");
            check(TProxyService.TProxyIsRunning(),"HEV_EXITED_EARLY");
            Thread.sleep(150);
        }
    }
    private static byte[] exact(InputStream in,int n)throws IOException{byte[] b=new byte[n];int pos=0;while(pos<n){int k=in.read(b,pos,n-pos);if(k<0)throw new EOFException();pos+=k;}return b;}
    private Socket auth()throws IOException{
        Socket s=new Socket();
        try{
            s.connect(new InetSocketAddress("127.0.0.1",port),1000);s.setSoTimeout(1000);
            InputStream in=s.getInputStream();OutputStream out=s.getOutputStream();
            out.write(new byte[]{5,1,2});out.flush();byte[] b=exact(in,2);check(b[0]==5&&b[1]==2,"SOCKS_AUTH_METHOD");
            byte[] ub=user.getBytes(StandardCharsets.US_ASCII),pb=pass.getBytes(StandardCharsets.US_ASCII);
            out.write(new byte[]{1,(byte)ub.length});out.write(ub);out.write(pb.length);out.write(pb);out.flush();b=exact(in,2);check(b[0]==1&&b[1]==0,"SOCKS_AUTH_STATUS");
            return s;
        }catch(IOException e){try{s.close();}catch(IOException ignored){}throw e;}
    }
    private void verifyAuth()throws IOException{
        try(Socket s=new Socket()){
            s.connect(new InetSocketAddress("127.0.0.1",port),1000);s.setSoTimeout(1000);s.getOutputStream().write(new byte[]{5,1,0});
            byte[] b=exact(s.getInputStream(),2);check(b[0]==5&&b[1]==(byte)255,"SOCKS_UNAUTH_ACCEPTED");
        }
        try(Socket s=auth()){}
    }
    void cancelConnect(){Socket s=connectingSocket;if(s!=null)try{s.close();}catch(IOException ignored){}}
    private void verifyRemote()throws Exception{
        try(Socket s=auth()){
            connectingSocket=s;ensureRunning();
            s.setSoTimeout(9000);String target=BuildConfig.MULTICORE_TEST?"198.18.0.1":"1.1.1.1";int targetPort=BuildConfig.MULTICORE_TEST?18081:443;
            byte[] a=InetAddress.getByName(target).getAddress();check(a.length==4,"PROBE_ADDRESS");
            OutputStream out=s.getOutputStream();InputStream in=s.getInputStream();
            out.write(new byte[]{5,1,0,1});out.write(a);out.write((byte)(targetPort>>>8));out.write((byte)targetPort);out.flush();
            byte[] hdr=exact(in,4);check(hdr[0]==5&&hdr[1]==0,"REMOTE_DIAL_FAILED");
            int addressLength=hdr[3]==1?4:hdr[3]==4?16:hdr[3]==3?(exact(in,1)[0]&255):0;check(addressLength>0,"SOCKS_REPLY");exact(in,addressLength+2);
            if(BuildConfig.MULTICORE_TEST){
                out.write("GET /engine-ready HTTP/1.1\r\nHost: synthetic\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));out.flush();
                ByteArrayOutputStream buf=new ByteArrayOutputStream();byte[] b=new byte[512];for(int n;(n=in.read(b))!=-1;){buf.write(b,0,n);check(buf.size()<=8192,"PROBE_RESPONSE_LIMIT");}
                check(buf.toString("UTF-8").contains("SYNTHETIC_ORIGIN /engine-ready"),"REMOTE_PROBE_MISMATCH");
            }else{
                // Public known TLS endpoint deliberately proves actual end-to-end relay, without sending credentials in request.
                SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
                try(SSLSocket ssl=(SSLSocket)factory.createSocket(s,"cloudflare-dns.com",443,true)){
                    ssl.setSoTimeout(9000);SSLParameters params=ssl.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");ssl.setSSLParameters(params);ssl.startHandshake();
                }
            }
        }finally{connectingSocket=null;}
    }
    @Override public void close()throws IOException{
        IOException failure=null;
        if(bridge){
            try{long[] stats=TProxyService.TProxyGetStats();if(stats!=null&&stats.length>=4)Log.i(TAG,"HEV_COUNTERS "+stats[0]+" "+stats[1]+" "+stats[2]+" "+stats[3]);if(!TProxyService.TProxyStopService())failure=new IOException("HEV_STOP_FAILED");else Log.i(TAG,"HEV_STOPPED");}
            catch(Throwable e){failure=new IOException("HEV_CLEANUP_FAILED");}
            bridge=false;
        }
        if(process!=null){
            process.destroy();
            try{if(!process.waitFor(4,TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor(4,TimeUnit.SECONDS);}}catch(InterruptedException ignored){process.destroyForcibly();Thread.currentThread().interrupt();}
            if(process.isAlive())failure=new IOException("CORE_STOP_FAILED");else Log.i(TAG,"CHILD_EXITED");
            process=null;
        }
        if(config!=null&&!config.delete())failure=new IOException("CORE_CONFIG_CLEANUP");
        if(bridgeConfig!=null&&!bridgeConfig.delete())failure=new IOException("BRIDGE_CONFIG_CLEANUP");
        user=null;pass=null;config=null;bridgeConfig=null;
        if(failure!=null)throw failure;
    }
}
