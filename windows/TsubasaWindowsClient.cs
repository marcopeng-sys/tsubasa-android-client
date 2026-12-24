using System;
using System.IO;
using System.Text;
using System.Collections.Generic;
using System.Globalization;
using System.Text.RegularExpressions;
using System.Net;
using System.Linq;
using System.Diagnostics;
using System.Drawing;
using System.Windows.Forms;
using System.Security.AccessControl;
using System.Security.Principal;
using System.Security.Cryptography;
using System.Runtime.InteropServices;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using YamlDotNet.Core;
using YamlDotNet.Core.Events;

namespace Tsubasa.Windows.Client {
    // Representation only: no deserializer, type construction, includes, or remote URL.
    internal sealed class BoundedYaml {
        const int MaxNodes=16000, MaxDepth=24, MaxBytes=512*1024;
        readonly IParser parser; int count;
        BoundedYaml(string text) { parser=new Parser(new StringReader(text)); parser.MoveNext(); }
        ParsingEvent Take() {
            var e=parser.Current; if(e==null || ++count>24000) throw Error("YAML event limit");
            parser.MoveNext(); return e;
        }
        static InvalidDataException Error(string message) { return new InvalidDataException(message); }
        T Expect<T>() where T:ParsingEvent {
            var e=Take() as T; if(e==null) throw Error("Malformed YAML structure"); return e;
        }
        object Node(int depth) {
            if(depth>MaxDepth || count>MaxNodes) throw Error("YAML structure limit");
            var e=parser.Current;
            if(e is AnchorAlias) throw Error("YAML aliases refused");
            var n=e as NodeEvent;
            if(n!=null && (!n.Anchor.IsEmpty || !n.Tag.IsEmpty)) throw Error("YAML anchors/tags refused");
            if(e is Scalar) {
                string s=Expect<Scalar>().Value;
                if(s.Length>16384) throw Error("YAML scalar limit");
                return s;
            }
            if(e is SequenceStart) {
                Take(); var a=new List<object>();
                while(!(parser.Current is SequenceEnd)) { if(a.Count>=MaxNodes)throw Error("YAML sequence limit");a.Add(Node(depth+1)); }
                Take(); return a;
            }
            if(e is MappingStart) {
                Take(); var m=new Dictionary<string,object>(StringComparer.Ordinal);
                while(!(parser.Current is MappingEnd)) {
                    var k=Node(depth+1) as string;
                    if(k==null || k.Length==0 || k.Length>128 || k=="<<" || m.ContainsKey(k)) throw Error("Invalid or duplicate mapping key");
                    m.Add(k,Node(depth+1));
                }
                Take(); return m;
            }
            throw Error("Unsupported YAML event");
        }
        internal static Dictionary<string,object> Parse(string text) {
            if(Encoding.UTF8.GetByteCount(text)>MaxBytes) throw Error("YAML file exceeds 512 KiB");
            var p=new BoundedYaml(text);p.Expect<StreamStart>();p.Expect<DocumentStart>();
            var value=p.Node(0) as Dictionary<string,object>;
            p.Expect<DocumentEnd>();p.Expect<StreamEnd>();
            if(value==null || p.parser.Current!=null) throw Error("Expected single YAML mapping");
            return value;
        }
        internal static string ReadFile(string path) {
            using(var f=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read)) {
                if(f.Length>MaxBytes || f.Length==0)throw Error("YAML file empty or exceeds 512 KiB");
                var b=new byte[(int)f.Length];int n=0,r;
                while(n<b.Length && (r=f.Read(b,n,b.Length-n))>0)n+=r;
                if(n!=b.Length||f.ReadByte()!=-1)throw Error("YAML changed during read");
                string s=new UTF8Encoding(false,true).GetString(b);
                return s.TrimStart('\uFEFF');
            }
        }
    }
    internal sealed class Profile {
        internal string Name,Host,Password,Inner,Dns; internal int Port; internal bool Udp;
        public override string ToString(){return Name+"  •  Tsubasa";}
        static string Field(Dictionary<string,object> m,string key,string def=null) {
            object o; if(!m.TryGetValue(key,out o)){if(def!=null)return def;throw new InvalidDataException("Missing "+key);}
            var s=o as string;
            if(s==null)throw new InvalidDataException("Invalid "+key);
            return s;
        }
        static bool Ipv4(string s) {
            var a=s.Split('.');return a.Length==4 && a.All(x=>Regex.IsMatch(x,@"^(0|[1-9][0-9]{0,2})$")&&int.Parse(x,CultureInfo.InvariantCulture)<=255);
        }
        static bool Hostname(string h){
            if(h.Length>253||h.Length==0)return false;
            if(Regex.IsMatch(h,@"^[0-9.]+$"))return Ipv4(h);
            return h.Split('.').All(x=>Regex.IsMatch(x,@"^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$"));
        }
        static bool Clean(string s,int min,int max){return s.Length>=min && s.Length<=max && !s.Any(c=>Char.IsControl(c)||char.IsSurrogate(c)||c=='\u2028'||c=='\u2029');}
        static int Int(string s,int lo,int hi) {
            int v;if(!Regex.IsMatch(s,@"^[0-9]{1,9}$")||!int.TryParse(s,NumberStyles.None,CultureInfo.InvariantCulture,out v)||v<lo||v>hi)throw new InvalidDataException("Invalid number");
            return v;
        }
        internal static Profile From(Dictionary<string,object> m) {
            var allowed=new HashSet<string>(new[]{"name","type","server","port","password","inner","dns","udp-streams"},StringComparer.Ordinal);
            if(m.Keys.Any(k=>!allowed.Contains(k)))throw new InvalidDataException("Unsupported Tsubasa field");
            var p=new Profile {Name=Field(m,"name"),Host=Field(m,"server"),Port=Int(Field(m,"port"),1,65535),Password=Field(m,"password"),Inner=Field(m,"inner"),Dns=Field(m,"dns")};
            if(!Clean(p.Name,1,96)||!Clean(p.Password,16,256)||!Hostname(p.Host)||!Ipv4(p.Dns))throw new InvalidDataException("Invalid Tsubasa profile");
            var a=p.Inner.Split('/');if(a.Length!=2||!Ipv4(a[0]))throw new InvalidDataException("Invalid assigned IPv4/CIDR");
            Int(a[1],1,32);
            string udp=Field(m,"udp-streams","false");
            if(udp!="true"&&udp!="false")throw new InvalidDataException("Invalid UDP streams flag");
            p.Udp=udp=="true";return p;
        }
        internal static List<Profile> Import(string text,out int skipped) {
            var root=BoundedYaml.Parse(text);object nodes;var accepted=new List<Profile>();skipped=0;
            if(!root.TryGetValue("proxies",out nodes)||!(nodes is List<object>))throw new InvalidDataException("Missing profiles list");
            var seq=(List<object>)nodes;if(seq.Count>250)throw new InvalidDataException("Too many profiles");
            foreach(var o in seq) {
                var m=o as Dictionary<string,object>;
                if(m==null){skipped++;continue;}
                try{if(Field(m,"type")!="tsubasa"){skipped++;continue;}accepted.Add(From(m));}
                catch(InvalidDataException){skipped++;}
            }
            return accepted;
        }
        static string Q(string s){return "\""+s.Replace("\\","\\\\").Replace("\"","\\\"")+"\"";}
        // Global routing: no country list, no automatic name classification, no DNS leakage claim.
        // Upstream retains on-link routes and controls its own adapter lifecycle.
        internal string Toml(string active="main",int testSocksPort=0) {
            return "# Tsubasa client configuration. Credentials are plaintext; keep private.\n"+
                "password = "+Q(Password)+"\nexits = ["+Q(active+"="+Host+":"+Port.ToString(CultureInfo.InvariantCulture))+"]\nactive = "+Q(active)+"\n"+(testSocksPort>0?"socks-listen = "+Q("127.0.0.1:"+testSocksPort.ToString(CultureInfo.InvariantCulture))+"\n":"")+
                "transport = \"udp\"\ntun-addr = "+Q(Inner)+"\ntun = \"yamabiko0\"\ndns = ["+Q(Dns)+"]\npaths = 4\ncontrol = \"unix:yamabiko.sock\"\n\n"+
                "[fec]\nenabled = true\n\n[obfs]\nenabled = true\nprefix = \"tls\"\n\n[route]\ndomestic = \"none\"\nipv6 = \"block\"\n\n[names]\nenabled = false\nauto = false\nremember = false\n\n[apps]\nenabled = false\n\n[streams]\ntcp = true\nudp = "+(Udp?"true":"false")+"\n";
        }
    }
    internal static class PrivateConfig {
        internal static FileSecurity Acl() {
            var acl=new FileSecurity();acl.SetAccessRuleProtection(true,false);
            var user=WindowsIdentity.GetCurrent().User;
            foreach(var sid in new[]{user,new SecurityIdentifier(WellKnownSidType.LocalSystemSid,null),new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid,null)})
                acl.AddAccessRule(new FileSystemAccessRule(sid,FileSystemRights.FullControl,AccessControlType.Allow));
            return acl;
        }
        internal static void Write(string target,string text,bool replace) {
            if(File.Exists(target)&&(!replace||(File.GetAttributes(target)&FileAttributes.ReparsePoint)!=0))throw new IOException("Existing file not replaced");
            string temp=Path.Combine(Path.GetDirectoryName(target),".profile-"+Guid.NewGuid().ToString("N")+".tmp");
            try {
                using(var fs=new FileStream(temp,FileMode.CreateNew,FileSystemRights.Write,FileShare.None,4096,FileOptions.WriteThrough,Acl()))
                using(var w=new StreamWriter(fs,new UTF8Encoding(false)))w.Write(text);
                if(File.Exists(target)) {if(!replace)throw new IOException("Config already exists");File.Replace(temp,target,null);File.SetAccessControl(target,Acl());}
                else File.Move(temp,target);
                if(!File.GetAccessControl(target).AreAccessRulesProtected)throw new IOException("Could not protect config ACL");
            }finally{if(File.Exists(temp))File.Delete(temp);}
        }
    }

    internal static class Store {
        static readonly byte[] Entropy=Encoding.UTF8.GetBytes("Tsubasa.Windows.Client/v1");
        internal static JavaScriptSerializer Json(){return new JavaScriptSerializer{MaxJsonLength=1048576,RecursionLimit=24};}
        internal static string Root(){return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"TsubasaWindowsClient");}
        internal static HashSet<string> Sids(){
            return new HashSet<string>(new[]{WindowsIdentity.GetCurrent().User.Value,new SecurityIdentifier(WellKnownSidType.LocalSystemSid,null).Value,new SecurityIdentifier(WellKnownSidType.BuiltinAdministratorsSid,null).Value},StringComparer.Ordinal);
        }
        internal static void PrivateDir(string path) {
            var sids=Sids();
            if(!Directory.Exists(path)){
                var acl=new DirectorySecurity();acl.SetAccessRuleProtection(true,false);
                foreach(var sid in sids)acl.AddAccessRule(new FileSystemAccessRule(new SecurityIdentifier(sid),FileSystemRights.FullControl,InheritanceFlags.ContainerInherit|InheritanceFlags.ObjectInherit,PropagationFlags.None,AccessControlType.Allow));
                Directory.CreateDirectory(path,acl);
            }
            if((File.GetAttributes(path)&FileAttributes.ReparsePoint)!=0)throw new IOException("Private directory is a reparse point");
            var existing=Directory.GetAccessControl(path);
            if(!existing.AreAccessRulesProtected)throw new IOException("Private directory ACL is not protected");
            foreach(FileSystemAccessRule rule in existing.GetAccessRules(true,true,typeof(SecurityIdentifier)))
                if(rule.AccessControlType==AccessControlType.Allow&&!sids.Contains(rule.IdentityReference.Value))throw new IOException("Private directory contains unapproved ACL");
        }
        internal static void Write(string file,object obj){
            string json=Json().Serialize(obj);byte[] clear=Encoding.UTF8.GetBytes(json),cipher=null;
            try{cipher=ProtectedData.Protect(clear,Entropy,DataProtectionScope.CurrentUser);PrivateConfig.Write(file,Convert.ToBase64String(cipher),File.Exists(file));}
            finally{Array.Clear(clear,0,clear.Length);if(cipher!=null)Array.Clear(cipher,0,cipher.Length);}
        }
        internal static Dictionary<string,object> Read(string file){
            if(!File.Exists(file))return null;
            if((File.GetAttributes(file)&FileAttributes.ReparsePoint)!=0||new FileInfo(file).Length>2*1024*1024)throw new IOException("Protected record unavailable");
            byte[] cipher=Convert.FromBase64String(File.ReadAllText(file)),clear=null;
            try{clear=ProtectedData.Unprotect(cipher,Entropy,DataProtectionScope.CurrentUser);return Json().DeserializeObject(Encoding.UTF8.GetString(clear)) as Dictionary<string,object>;}
            finally{Array.Clear(cipher,0,cipher.Length);if(clear!=null)Array.Clear(clear,0,clear.Length);}
        }
        static Dictionary<string,object> Map(Profile p){
            return new Dictionary<string,object>{{"name",p.Name},{"type","tsubasa"},{"server",p.Host},{"port",p.Port.ToString(CultureInfo.InvariantCulture)},{"password",p.Password},{"inner",p.Inner},{"dns",p.Dns},{"udp-streams",p.Udp?"true":"false"}};
        }
        internal static void SaveCatalog(string root,List<Profile> items,int selected){
            if(items.Count>250)throw new IOException("Catalog limit");
            Write(Path.Combine(root,"profiles.dat"),new Dictionary<string,object>{{"schema","catalog-v1"},{"selected",selected.ToString(CultureInfo.InvariantCulture)},{"profiles",items.Select(Map).ToArray()}});
        }
        internal static List<Profile> LoadCatalog(string root,out int selected){
            selected=0;var outp=new List<Profile>();var r=Read(Path.Combine(root,"profiles.dat"));if(r==null)return outp;
            if(!r.ContainsKey("schema")||(string)r["schema"]!="catalog-v1")throw new IOException("Catalog schema");
            var entries=r["profiles"] as object[];if(entries==null||entries.Length>250)throw new IOException("Catalog structure");
            foreach(var entry in entries){var m=entry as Dictionary<string,object>;if(m==null)throw new IOException("Catalog record");outp.Add(Profile.From(m));}
            int n;if(int.TryParse((string)r["selected"],out n)&&n>=0&&n<outp.Count)selected=n;return outp;
        }
    }
    internal static class Identity {
        [DllImport("kernel32.dll",SetLastError=true)] static extern IntPtr OpenProcess(uint access,bool inherit,int pid);
        [DllImport("kernel32.dll",SetLastError=true,CharSet=CharSet.Unicode)] static extern bool QueryFullProcessImageName(IntPtr proc,int flags,StringBuilder path,ref int len);
        [DllImport("kernel32.dll",SetLastError=true)] static extern bool GetProcessTimes(IntPtr proc,out long creation,out long exit,out long kernel,out long user);
        [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr h);
        internal static bool Try(int pid,out string path,out long creation){
            path=null;creation=0;IntPtr h=OpenProcess(0x1000,false,pid);if(h==IntPtr.Zero)return false;
            try{var b=new StringBuilder(32768);int n=b.Capacity;long e,k,u;if(!QueryFullProcessImageName(h,0,b,ref n)||!GetProcessTimes(h,out creation,out e,out k,out u))return false;path=b.ToString();return true;}
            finally{CloseHandle(h);}
        }
        internal static bool Exists(int pid){if(pid<=0)return false;try{using(var p=Process.GetProcessById(pid))return !p.HasExited;}catch(ArgumentException){return false;}catch{return true;}}
        internal static bool OtherCore(){return Process.GetProcessesByName("yamabiko").Length>0;}
        internal static string Hash(string path){using(var f=File.OpenRead(path))using(var h=SHA256.Create())return BitConverter.ToString(h.ComputeHash(f)).Replace("-","").ToLowerInvariant();}
    }
    internal sealed class TrackSnapshot {
        internal string Id,State,Rtt,LossOut,LossIn,Sent,Received;
        internal bool Carrying;
    }
    internal sealed class Snapshot {
        internal bool Waiting,Confirmed;internal string Active,Version,WaitingDetail,Rtt,MinRtt,Capacity,Loss,Repair,Tracks,Drops,MaxWire,Secured,Connections;
        internal double? BytesUp,BytesDown;
        internal List<TrackSnapshot> PathRows=new List<TrackSnapshot>();
        static Dictionary<string,object> D(object o){return o as Dictionary<string,object>??new Dictionary<string,object>();}
        static object V(Dictionary<string,object> d,string key){object v;return d.TryGetValue(key,out v)?v:null;}
        static string S(Dictionary<string,object> d,string key){return V(d,key) as string??"";}
        static double? N(Dictionary<string,object> d,string key){
            var v=V(d,key);if(v==null||v is bool||v is string)return null;
            try{double x=Convert.ToDouble(v,CultureInfo.InvariantCulture);return double.IsNaN(x)||double.IsInfinity(x)||x<0?(double?)null:x;}catch{return null;}
        }
        static string Format(double? n,string pattern,string suffix,bool measured){
            return n.HasValue&&(!measured||n.Value>0)?n.Value.ToString(pattern,CultureInfo.InvariantCulture)+suffix:"—";
        }
        static string Fraction(double? n){return n.HasValue&&n.Value<=1?Format(n*100,"0.00","%",false):"—";}
        internal static string Bytes(double? n){
            if(!n.HasValue)return "—";
            double x=n.Value;string[] units={"B","KiB","MiB","GiB","TiB"};int k=0;
            while(x>=1024&&k<units.Length-1){x/=1024;k++;}
            return x.ToString(k==0?"0":"0.0",CultureInfo.InvariantCulture)+" "+units[k];
        }
        internal static string Rate(double? now,double? before,double secs){
            if(!now.HasValue||!before.HasValue||now<before||secs<=0.2||secs>15)return "—";
            return Bytes((now.Value-before.Value)/secs)+"/s";
        }
        internal static Snapshot Parse(string json,string token){
            var j=D(Store.Json().DeserializeObject(json));var st=D(V(j,"stats"));var waiting=V(j,"waiting") as Dictionary<string,object>;
            string active=S(j,"active"),ver=S(j,"version");var rtt=N(st,"rtt_ms");var min=N(st,"min_rtt_ms");var bw=N(st,"btlbw_mbps");
            var loss=N(st,"loss_pct");var rec=N(st,"recovered");var delivered=N(st,"delivered");var lo=N(st,"window_lo");var hi=N(st,"window_hi");
            var paths=V(j,"paths") as object[];double? connections=null;
            // Use only the selected, core-reported active server; never the host OS connection table.
            var servers=V(j,"servers") as object[];
            if(servers!=null)foreach(var server in servers){
                var m=D(server);
                if(Equals(V(m,"in_use"),true)&&string.Equals(S(m,"name").Split('=')[0],token,StringComparison.Ordinal)){
                    connections=N(m,"connections");if(paths==null||paths.Length==0)paths=V(m,"paths") as object[];break;
                }
            }
            int up=0;var rows=new List<TrackSnapshot>();
            if(paths!=null)foreach(var p in paths.Take(32)){
                var m=D(p);bool outOn=Equals(V(m,"active"),true),inOn=Equals(V(m,"active_in"),true),dead=Equals(V(m,"dead"),true);
                bool carrying=!dead&&(outOn||inOn);if(carrying)up++;
                double? rt=N(m,"rtt_ms"),lossOut=N(m,"loss"),lossIn=N(m,"loss_in");
                string state=dead?"Dead":outOn&&inOn?"Up + down":outOn?"Up":inOn?"Down":N(m,"loss").HasValue||N(m,"loss_in").HasValue?"Standby":V(m,"active") is bool?"Measuring":"—";
                rows.Add(new TrackSnapshot{Id=Format(N(m,"id"),"0","",false),State=state,Rtt=Format(rt,"0"," ms",true),LossOut=Fraction(lossOut),LossIn=Fraction(lossIn),Sent=Format(N(m,"sent"),"0","",false),Received=Format(N(m,"received"),"0","",false),Carrying=carrying});
            }
            bool proof=(rtt.HasValue&&rtt.Value>0)||Equals(V(st,"secured"),true)||up>0||(N(st,"bytes_up")??0)>0||(N(st,"bytes_down")??0)>0;
            bool matched=string.Equals(active.Split('=')[0],token,StringComparison.Ordinal);
            // Loss estimate is pre-repair source-datagram shortfall (FEC Decoder.Loss).
            // No separate residual/FEC-failure metric is exported. Zero until samples exist.
            return new Snapshot{Waiting=waiting!=null,Active=active,Version=ver,WaitingDetail=waiting==null?"":"The core is waiting for the selected server.",
              Confirmed=waiting==null&&matched&&proof,Rtt=Format(rtt,"0.0"," ms",true),MinRtt=Format(min,"0.0"," ms",true),Capacity=Format(bw,"0.0"," Mbit/s",true),
              Loss=loss.HasValue&&loss.Value<=100&&(loss.Value>0||(delivered??0)>0)?Format(loss,"0.00","%",false):"—",
              Repair=rec.HasValue&&delivered.HasValue&&rec<=delivered?Format(rec,"0","",false)+" / "+Format(delivered,"0","",false):"—",
              Tracks=rows.Count>0?up+"/"+rows.Count:"—",PathRows=rows,BytesUp=N(st,"bytes_up"),BytesDown=N(st,"bytes_down"),
              MaxWire=Format(N(st,"max_wire"),"0"," B",true),Secured=V(st,"secured") is bool?(Equals(V(st,"secured"),true)?"PQ keys active":"PQ keys not yet reported active"):"—",
              Connections=Format(connections,"0","",false),
              Drops=lo.HasValue&&hi.HasValue?(lo==0&&hi==0?"none":Format(lo,"0","",false)+"–"+Format(hi,"0"," B",false)):"—"};
        }
    }
    internal static class LocalControl {
        static string Arg(string s){if(s.IndexOf('"')>=0||s.IndexOf('\r')>=0||s.IndexOf('\n')>=0)throw new IOException("Invalid local path");return "\""+s+"\"";}
        internal static string RunCurl(string arguments,int seconds){
            string exe=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.System),"curl.exe");
            if(!File.Exists(exe))throw new IOException("Windows system curl unavailable");
            var si=new ProcessStartInfo(exe,arguments){UseShellExecute=false,CreateNoWindow=true,RedirectStandardOutput=true,RedirectStandardError=true,WindowStyle=ProcessWindowStyle.Hidden};
            using(var p=Process.Start(si)){
                var output=p.StandardOutput.ReadToEndAsync();var error=p.StandardError.ReadToEndAsync();
                if(!p.WaitForExit((seconds+2)*1000)){try{p.Kill();}catch{}throw new IOException("Local control timed out");}
                if(p.ExitCode!=0)throw new IOException("Local control unavailable (curl "+p.ExitCode+")");
                string text=output.GetAwaiter().GetResult();error.GetAwaiter().GetResult();
                if(text.Length>262144)throw new IOException("Local reply exceeds bound");return text;
            }
        }
        internal static string Request(string socket,bool quit){
            if(Encoding.UTF8.GetByteCount(socket)>107)throw new IOException("Control socket path too long");
            // Only the private per-session Unix domain socket, never a TCP API.
            return RunCurl("-q --noproxy \"*\" --unix-socket "+Arg(socket)+" --silent --show-error --fail --max-time 4 --max-filesize 262144 "+(quit?"-X POST ":"")+(quit?"http://localhost/quit":"http://localhost/status"),4);
        }
        internal static string TestProxy(int port,string destination){
            return RunCurl("-q --noproxy \"\" --proxy socks5h://127.0.0.1:"+port+" --silent --show-error --fail --max-time 12 "+Arg(destination),12);
        }
    }
    internal sealed class Session {
        internal string Root,Name,Id,CorePath;internal int Pid;internal long Creation;internal bool Uncertain;
        internal string Dir {get{return Path.Combine(Root,Id);}}
        internal string Config {get{return Path.Combine(Dir,"yamabiko.toml");}}
        internal string Log {get{return Path.Combine(Dir,"yamabiko.log");}}
        internal string Socket {get{return Path.Combine(Dir,"yamabiko.sock");}}
        internal string Token {get{return "tsw-"+Id.Substring(2);}}
        internal string Journal {get{return Path.Combine(Root,"session.dat");}}
        internal static string Core(){return Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"yamabiko.exe");}
        static string Quote(string s){if(s.IndexOf('"')>=0)throw new IOException("Unsupported local path");return "\""+s+"\"";}
        internal static void VerifyNative(){
            string a=Core(),b=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"wintun.dll");
            if(Identity.Hash(a)!="94740a667ac04a3bde958191ebd6a147db132a3c62dd0541416e5438bc76971a"||Identity.Hash(b)!="e5da8447dc2c320edc0fc52fa01885c103de8c118481f683643cacc3220dafce")throw new IOException("Upstream native core/Wintun integrity check failed");
        }
        internal void Save(){
            Store.Write(Journal,new Dictionary<string,object>{{"schema","session-v1"},{"id",Id},{"name",Name},{"core",CorePath},{"pid",Pid.ToString(CultureInfo.InvariantCulture)},{"creation",Creation.ToString(CultureInfo.InvariantCulture)}});
        }
        internal string State(){
            if(Pid==0)return Identity.OtherCore()?"uncertain":"ended";
            if(!Identity.Exists(Pid))return "ended";
            string path;long ticks;
            if(!Identity.Try(Pid,out path,out ticks))return "uncertain";
            if(Creation<=0)return "uncertain";
            if(ticks!=Creation)return "ended";
            if(!string.Equals(path,CorePath,StringComparison.OrdinalIgnoreCase))return "uncertain";
            return "owned";
        }
        internal static Session Recover(string root){
            var r=Store.Read(Path.Combine(root,"session.dat"));if(r==null)return null;
            if((string)r["schema"]!="session-v1")throw new IOException("Session schema");
            string id=(string)r["id"];if(!Regex.IsMatch(id,@"^s-[0-9a-f]{8}$"))throw new IOException("Session identity");
            int pid=int.Parse((string)r["pid"],CultureInfo.InvariantCulture);long creation=long.Parse((string)r["creation"],CultureInfo.InvariantCulture);
            var s=new Session{Root=root,Id=id,Name=(string)r["name"],CorePath=(string)r["core"],Pid=pid,Creation=creation};
            if(!Path.IsPathRooted(s.CorePath)||Directory.Exists(s.Dir)&&(File.GetAttributes(s.Dir)&FileAttributes.ReparsePoint)!=0)throw new IOException("Session path");
            if(s.State()=="ended"&&s.Clean())return null;return s;
        }
        internal static Session Start(string root,Profile profile,int syntheticSocksPort=0){
            if(Identity.OtherCore()||Process.GetProcessesByName("yamabiko_gui").Length>0)throw new IOException("Another Yamabiko core or official panel is open. Stop and close it first.");
            VerifyNative();
            var s=new Session{Root=root,Name=profile.Name,Id="s-"+Guid.NewGuid().ToString("N").Substring(0,8),CorePath=Core()};
            if(File.Exists(s.Journal))throw new IOException("Prior session must be recovered first");
            if(Encoding.UTF8.GetByteCount(s.Socket)>107)throw new IOException("Local profile path exceeds Windows Unix socket limit");
            Store.PrivateDir(s.Dir);PrivateConfig.Write(s.Config,profile.Toml(s.Token,syntheticSocksPort),false);s.Save();
            try{
                string cmd="-config "+Quote(s.Config)+" -log "+Quote(s.Log);
                var si=new ProcessStartInfo(s.CorePath,cmd){WorkingDirectory=AppDomain.CurrentDomain.BaseDirectory,WindowStyle=ProcessWindowStyle.Hidden};
                if(syntheticSocksPort==0){si.UseShellExecute=true;si.Verb="runas";}
                else{si.UseShellExecute=false;si.CreateNoWindow=true;}
                using(var p=Process.Start(si)){
                    s.Pid=p.Id;string path;long creation;
                    if(Identity.Try(s.Pid,out path,out creation)&&string.Equals(path,s.CorePath,StringComparison.OrdinalIgnoreCase))s.Creation=creation;
                    else s.Uncertain=true;
                }
                s.Save();return s;
            }catch{
                if(s.Pid==0&&!Identity.OtherCore())s.Clean();
                else{try{s.Save();}catch{}}
                throw;
            }
        }
        internal Snapshot Poll(){if(State()!="owned")throw new IOException("Core ownership not verified");return Snapshot.Parse(LocalControl.Request(Socket,false),Token);}
        // Serializes cleanup with the polling thread, never with an unrelated process.
        readonly object cleanupLock=new object();
        internal string CleanupIssue="";
        internal bool ExitConfirmed=false;
        internal bool Stop(){
            string state=State();if(state=="ended"){ExitConfirmed=true;return Clean();}if(state!="owned")return false;
            var deadline=DateTime.UtcNow.AddSeconds(9);
            while(DateTime.UtcNow<deadline){
                state=State();if(state=="ended"){ExitConfirmed=true;return Clean();}
                // Identity can briefly be unavailable while the process exits. Never send
                // a command during uncertainty, but continue bounded exit observation.
                if(state=="owned")try{string answer=LocalControl.Request(Socket,true);if(answer.Contains("stopping"))break;}catch{}
                Thread.Sleep(350);
            }
            deadline=DateTime.UtcNow.AddSeconds(12);
            while(DateTime.UtcNow<deadline){if(State()=="ended"){ExitConfirmed=true;return Clean();}Thread.Sleep(250);}
            return false;
        }
        internal static string SafeFailure(string phase,Exception e){
            return phase+" "+e.GetType().Name+" HRESULT=0x"+unchecked((uint)e.HResult).ToString("X8",CultureInfo.InvariantCulture);
        }
        static bool SharingLock(Exception e){
            return e is IOException&&(e.HResult==unchecked((int)0x80070020)||e.HResult==unchecked((int)0x80070021));
        }
        bool CleanupStep(string phase,Action operation){
            var until=DateTime.UtcNow.AddSeconds(2);
            while(true){
                try{operation();return true;}
                catch(Exception e){
                    if(SharingLock(e)&&DateTime.UtcNow<until){Thread.Sleep(125);continue;}
                    CleanupIssue=SafeFailure(phase,e);return false;
                }
            }
        }
        internal bool Clean(){
            lock(cleanupLock){
                CleanupIssue="";
                if(State()!="ended"){CleanupIssue="process-exit-not-confirmed";return false;}
                ExitConfirmed=true;
                if(Directory.Exists(Dir)){
                    if(!CleanupStep("session-directory-check",()=>{
                        if((File.GetAttributes(Dir)&FileAttributes.ReparsePoint)!=0)throw new IOException("Session dir changed");
                    }))return false;
                    foreach(string f in new[]{"yamabiko.toml","yamabiko.log","yamabiko.log.old","yamabiko.sock"}){
                        string p=Path.Combine(Dir,f);
                        // File.Delete is idempotent for missing files; do not use Exists as
                        // proof of deletion (Exists also hides access errors).
                        if(!CleanupStep("remove-"+f,()=>File.Delete(p)))return false;
                    }
                    if(!CleanupStep("remove-session-directory",()=>Directory.Delete(Dir,false)))return false;
                }
                // Retain the encrypted journal until all known runtime files are removed.
                if(!CleanupStep("remove-journal",()=>File.Delete(Journal)))return false;
                return true;
            }
        }
    }

    internal sealed class Home : Form {
        readonly string root;
        readonly ComboBox profiles=new ComboBox();readonly Button import,connect,disconnect;
        readonly Label status=new Label(),active=new Label(),metrics=new Label(),detail=new Label(),saved=new Label(),diagnostic=new Label();
        readonly DataGridView pathGrid=new DataGridView();readonly TabControl tabs=new TabControl();
        Snapshot prevSnapshot;long prevTicks;
        readonly NotifyIcon tray=new NotifyIcon();readonly ContextMenuStrip trayMenu=new ContextMenuStrip();
        readonly ToolStripMenuItem trayOpen=new ToolStripMenuItem("Open Tsubasa"),trayConnect=new ToolStripMenuItem("Connect"),trayDisconnect=new ToolStripMenuItem("Disconnect"),trayExit=new ToolStripMenuItem("Exit");
        Icon trayIdle, trayLive, trayWait, trayWarn;bool trayDisposed;
        bool trayHidden,restoringTray;FormWindowState lastWindowState=FormWindowState.Normal;
        readonly System.Windows.Forms.Timer timer=new System.Windows.Forms.Timer();
        List<Profile> items=new List<Profile>();Session session;bool busy,polling,selecting,closing,blocked;
        public Home(string initial,string testRoot=null){
            root=testRoot??Store.Root();
            Text="Tsubasa Windows Client • alpha.1";AutoScaleMode=AutoScaleMode.Font;Font=new Font("Segoe UI",10);BackColor=Color.FromArgb(240,245,247);
            StartPosition=FormStartPosition.CenterScreen;MinimumSize=new Size(420,300);ClientSize=new Size(690,432);
            // Top-docked compact dashboard with a scrollable viewport, independent of window height.
            // All content keeps its natural height; no percent-height white metrics block.
            var scroll=new Panel{Dock=DockStyle.Fill,AutoScroll=true,BackColor=BackColor};
            var layout=new TableLayoutPanel{Dock=DockStyle.Top,ColumnCount=1,RowCount=7,Padding=new Padding(10),Height=431};
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute,48));layout.RowStyles.Add(new RowStyle(SizeType.Absolute,65));layout.RowStyles.Add(new RowStyle(SizeType.Absolute,46));
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute,43));layout.RowStyles.Add(new RowStyle(SizeType.Absolute,155));layout.RowStyles.Add(new RowStyle(SizeType.Absolute,31));layout.RowStyles.Add(new RowStyle(SizeType.Absolute,23));
            layout.Controls.Add(new Label{Text="TSUBASA WINDOWS CLIENT  •  ALPHA.1",Dock=DockStyle.Fill,Font=new Font("Segoe UI",14,FontStyle.Bold),ForeColor=Color.White,BackColor=Color.FromArgb(17,44,67),Padding=new Padding(10,0,8,0),TextAlign=ContentAlignment.MiddleLeft},0,0);
            var card=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=2,BackColor=Color.White,Padding=new Padding(8,2,8,2)};
            card.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,55));card.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,45));
            card.RowStyles.Add(new RowStyle(SizeType.Absolute,29));card.RowStyles.Add(new RowStyle(SizeType.Percent,100));
            status.Text="Disconnected";status.Font=new Font("Segoe UI",14,FontStyle.Bold);status.ForeColor=Color.FromArgb(29,76,90);status.Dock=DockStyle.Fill;status.AccessibleName="Connection state";
            active.Text="Active node: —";active.Dock=DockStyle.Fill;active.AutoEllipsis=true;
            saved.Text="0 encrypted profiles";saved.Dock=DockStyle.Fill;saved.TextAlign=ContentAlignment.MiddleRight;saved.AutoEllipsis=true;
            card.Controls.Add(status,0,0);card.Controls.Add(saved,1,0);card.Controls.Add(active,0,1);card.SetColumnSpan(active,2);layout.Controls.Add(card,0,1);
            var row=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=1};row.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));row.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute,145));
            profiles.DropDownStyle=ComboBoxStyle.DropDownList;profiles.Dock=DockStyle.Fill;profiles.AccessibleName="Saved Tsubasa profiles";profiles.SelectedIndexChanged+=(s,e)=>SelectChanged();profiles.Margin=new Padding(3,10,3,2);
            import=Button("Import YAML…",false);import.Click+=(s,e)=>Pick();row.Controls.Add(profiles,0,0);row.Controls.Add(import,1,0);layout.Controls.Add(row,0,2);
            var actions=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=1};actions.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,50));actions.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,50));
            connect=Button("Connect",true);disconnect=Button("Disconnect",false);
            connect.Click+=async(s,e)=>{await Connect();};disconnect.Click+=async(s,e)=>{await Disconnect();};
            actions.Controls.Add(connect,0,0);actions.Controls.Add(disconnect,1,0);layout.Controls.Add(actions,0,3);
            tabs.Dock=DockStyle.Fill;tabs.AccessibleName="Live core information";
            TabPage overview=new TabPage("Overview"), paths=new TabPage("Paths"), diag=new TabPage("Diagnostics");
            overview.BackColor=Color.White;paths.BackColor=Color.White;diag.BackColor=Color.White;
            overview.AutoScroll=true;diag.AutoScroll=true;
            metrics.Dock=DockStyle.Top;metrics.AutoSize=true;metrics.Padding=new Padding(8);metrics.Font=new Font("Segoe UI",10);metrics.AccessibleName="Live connection measurements";
            diagnostic.Dock=DockStyle.Top;diagnostic.AutoSize=true;diagnostic.Padding=new Padding(8);diagnostic.Font=new Font("Segoe UI",9);diagnostic.AccessibleName="Core diagnostics measurements";
            // Horizontal overflow stays inside the tab rather than widening the main window.
            pathGrid.Dock=DockStyle.Fill;pathGrid.ReadOnly=true;pathGrid.AllowUserToAddRows=false;pathGrid.AllowUserToDeleteRows=false;pathGrid.AllowUserToResizeRows=false;
            pathGrid.RowHeadersVisible=false;pathGrid.BackgroundColor=Color.White;pathGrid.BorderStyle=BorderStyle.None;pathGrid.AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.None;
            pathGrid.SelectionMode=DataGridViewSelectionMode.FullRowSelect;pathGrid.MultiSelect=false;pathGrid.AccessibleName="Native path statistics";
            foreach(var col in new[]{Tuple.Create("Path",49),Tuple.Create("State",95),Tuple.Create("Min RTT",77),Tuple.Create("Lost ↑",72),Tuple.Create("Lost ↓",72),Tuple.Create("Sent",78),Tuple.Create("Recv",78)}){
                int c=pathGrid.Columns.Add(col.Item1,col.Item1);pathGrid.Columns[c].Width=col.Item2;pathGrid.Columns[c].SortMode=DataGridViewColumnSortMode.NotSortable;
            }
            overview.Controls.Add(metrics);paths.Controls.Add(pathGrid);diag.Controls.Add(diagnostic);
            tabs.TabPages.Add(overview);tabs.TabPages.Add(paths);tabs.TabPages.Add(diag);layout.Controls.Add(tabs,0,4);
            detail.Dock=DockStyle.Fill;detail.ForeColor=Color.FromArgb(62,84,100);detail.Font=new Font("Segoe UI",9);detail.AutoEllipsis=true;layout.Controls.Add(detail,0,5);
            layout.Controls.Add(new Label{Text="Global • local routes retained • IPv6 blocked • no kill switch",Dock=DockStyle.Fill,ForeColor=Color.FromArgb(66,87,101),Font=new Font("Segoe UI",8),AutoEllipsis=true},0,6);
            scroll.Controls.Add(layout);
            Controls.Add(scroll);SetupTray();ClearMetrics();detail.Text="Use your distinct PC profile. Stop other clients if the assigned inner IPv4 is the same.";
            try{
                Store.PrivateDir(root);int selected;items=Store.LoadCatalog(root,out selected);RefreshProfiles(selected);session=Session.Recover(root);
                if(session!=null)status.Text="Recovering owned core…";
            }catch{blocked=true;status.Text="Local storage/recovery blocked";detail.Text="Private catalog/session could not be verified. Existing files and processes were not changed.";}
            timer.Interval=2500;timer.Tick+=async(s,e)=>{await Poll();};timer.Start();UpdateActions();
            FormClosing+=async(s,e)=>{if(closing)return;if(busy){e.Cancel=true;return;}if(session==null)return;e.Cancel=true;
                if(MessageBox.Show(this,"Disconnect your session and close?","Close Tsubasa",MessageBoxButtons.YesNo)!=DialogResult.Yes)return;
                if(await Disconnect()){closing=true;Close();}
            };
            Shown+=async(s,e)=>{ReadWindowSize();ClampWindow();tray.Visible=true;UpdateTray();if(initial!=null&&!blocked)ImportPath(initial);await Poll();};
            FormClosed+=(s,e)=>{timer.Stop();SaveWindowSize();DisposeTray();};
        }
        [DllImport("user32.dll")] static extern bool DestroyIcon(IntPtr icon);
        static Icon MakeTrayIcon(Color color,bool live,bool alert){
            using(var bmp=new Bitmap(32,32,System.Drawing.Imaging.PixelFormat.Format32bppArgb)){
                using(var g=Graphics.FromImage(bmp)){
                    g.SmoothingMode=System.Drawing.Drawing2D.SmoothingMode.AntiAlias;g.Clear(Color.Transparent);
                    using(var fill=new SolidBrush(color))g.FillEllipse(fill,2,2,28,28);
                    using(var rim=new Pen(Color.White,1.4f))g.DrawEllipse(rim,2.5f,2.5f,27,27);
                    using(var mark=new Pen(Color.White,3.5f)){mark.StartCap=System.Drawing.Drawing2D.LineCap.Round;mark.EndCap=System.Drawing.Drawing2D.LineCap.Round;
                        if(live){g.DrawLine(mark,8,16,13,21);g.DrawLine(mark,13,21,23,11);}
                        else if(alert){g.DrawLine(mark,16,8,16,18);g.DrawLine(mark,16,23,16,24);}
                        else g.DrawLine(mark,9,16,23,16);
                    }
                }
                IntPtr h=bmp.GetHicon();
                try{using(var icon=Icon.FromHandle(h))return (Icon)icon.Clone();}finally{DestroyIcon(h);}
            }
        }
        void DisposeTray(){
            if(trayDisposed)return;trayDisposed=true;tray.Visible=false;tray.Dispose();trayMenu.Dispose();
            foreach(var icon in new[]{trayIdle,trayLive,trayWait,trayWarn})if(icon!=null)icon.Dispose();
        }
        protected override void Dispose(bool disposing){if(disposing){timer.Dispose();DisposeTray();}base.Dispose(disposing);}
        void SetupTray(){
            trayIdle=MakeTrayIcon(Color.FromArgb(95,112,122),false,false);trayLive=MakeTrayIcon(Color.FromArgb(14,138,86),true,false);
            trayWait=MakeTrayIcon(Color.FromArgb(215,148,33),false,false);trayWarn=MakeTrayIcon(Color.FromArgb(185,68,43),false,true);
            tray.Icon=trayIdle;tray.Text="Tsubasa — Disconnected";
            trayMenu.Items.Add(trayOpen);trayMenu.Items.Add(new ToolStripSeparator());trayMenu.Items.Add(trayConnect);trayMenu.Items.Add(trayDisconnect);trayMenu.Items.Add(new ToolStripSeparator());trayMenu.Items.Add(trayExit);
            tray.ContextMenuStrip=trayMenu;
            trayOpen.Click+=(s,e)=>RestoreFromTray();tray.MouseDoubleClick+=(s,e)=>{if(e.Button==MouseButtons.Left)RestoreFromTray();};
            trayConnect.Click+=async(s,e)=>{await Connect();};
            trayDisconnect.Click+=async(s,e)=>{await Disconnect();};
            trayExit.Click+=(s,e)=>{RestoreFromTray();Close();};
            // X continues to mean graceful Exit. Only the normal Minimize action hides to tray.
            Resize+=(s,e)=>{
                if(IsDisposed||Disposing||closing||trayHidden||restoringTray)return;
                if(WindowState==FormWindowState.Minimized){
                    trayHidden=true;UpdateTray();tray.Visible=true;ShowInTaskbar=false;Hide();
                }else lastWindowState=WindowState;
            };
            status.TextChanged+=(s,e)=>UpdateTray();trayMenu.Opening+=(s,e)=>UpdateTray();
        }
        static string TrayTooltip(string state,string profile){
            string text="Tsubasa — "+state+(!string.IsNullOrEmpty(profile)?" | "+profile:"");
            text=new string(text.Where(c=>!char.IsControl(c)).ToArray());
            if(text.Length>63){int n=63;if(char.IsHighSurrogate(text[n-1]))n--;text=text.Substring(0,n);}
            return text;
        }
        void UpdateTray(){
            if(trayDisposed||IsDisposed||Disposing)return;
            bool connected=session!=null&&status.Text.StartsWith("Connected",StringComparison.Ordinal);
            bool waiting=session!=null&&(status.Text.StartsWith("Connecting",StringComparison.Ordinal)||status.Text.StartsWith("Recovering",StringComparison.Ordinal)||status.Text.StartsWith("Starting",StringComparison.Ordinal));
            bool warning=blocked||status.Text.IndexOf("uncertain",StringComparison.OrdinalIgnoreCase)>=0||status.Text.IndexOf("unavailable",StringComparison.OrdinalIgnoreCase)>=0||status.Text.IndexOf("pending",StringComparison.OrdinalIgnoreCase)>=0||status.Text.IndexOf("not confirmed",StringComparison.OrdinalIgnoreCase)>=0;
            tray.Icon=connected?trayLive:warning?trayWarn:waiting||busy?trayWait:trayIdle;
            tray.Text=TrayTooltip(status.Text,connected?session.Name:null);
            trayOpen.Enabled=true;trayConnect.Enabled=!blocked&&!busy&&session==null&&profiles.SelectedIndex>=0;
            trayDisconnect.Enabled=!blocked&&!busy&&session!=null;trayExit.Enabled=!busy;
        }
        void RestoreFromTray(){
            if(IsDisposed||Disposing)return;
            if(trayHidden){restoringTray=true;try{WindowState=lastWindowState==FormWindowState.Maximized?FormWindowState.Maximized:FormWindowState.Normal;ShowInTaskbar=true;Show();trayHidden=false;}finally{restoringTray=false;}}
            else if(WindowState==FormWindowState.Minimized)WindowState=FormWindowState.Normal;
            Activate();UpdateTray();
        }
#if TSUBASA_TEST
        void MustTrayIconForTest(){if(tray.Icon==null||tray.Text.Length>63||!tray.Text.StartsWith("Tsubasa",StringComparison.Ordinal)||string.IsNullOrEmpty(TrayTooltip("Connected",new string('x',128)))||TrayTooltip("Connected",new string('x',128)).Length>63)throw new InvalidOperationException("Tray icon and bounded tooltip");}
        internal async Task VerifyTrayForTest(Session expected,Action<string> mark){
            int pid=expected.Pid;
            // The ordinary form is visible on actual Windows and attached to the same
            // genuine synthetic SOCKS-mode core. No virtual route is changed.
            if(!Visible||!ShowInTaskbar||!tray.Visible||session==null||session.Pid!=pid||expected.State()!="owned")throw new InvalidOperationException("Tray initial owned session");
            WindowState=FormWindowState.Minimized;await Task.Delay(650);
            if(Visible||ShowInTaskbar||!trayHidden||!tray.Visible||session==null||session.Pid!=pid||expected.State()!="owned")throw new InvalidOperationException("Actual minimize preserves core");
            MustTrayIconForTest();mark("P5_TRAY_MINIMIZED_HIDDEN_TASKBAR_SAME_REAL_CORE_PASS");
            trayOpen.PerformClick();await Task.Delay(500);
            if(!Visible||!ShowInTaskbar||trayHidden||WindowState==FormWindowState.Minimized||session.Pid!=pid||expected.State()!="owned")throw new InvalidOperationException("Tray Open restores same form/core");
            mark("P5_TRAY_OPEN_ACTION_RESTORES_SAME_WINDOW_CORE_PASS");
            WindowState=FormWindowState.Minimized;await Task.Delay(400);trayDisconnect.PerformClick();
            var until=DateTime.UtcNow.AddSeconds(30);
            while(session!=null&&DateTime.UtcNow<until)await Task.Delay(250);
            if(session!=null||Identity.Exists(pid)||File.Exists(expected.Config)||File.Exists(expected.Journal)||!trayConnect.Enabled||trayDisconnect.Enabled)throw new InvalidOperationException("Tray graceful stop cleanup");
            mark("P5_TRAY_DISCONNECT_ACTION_GRACEFUL_EXIT_CLEANUP_PASS");
            trayExit.PerformClick();
        }
#endif
        static Button Button(string label,bool primary){var b=new Button{Dock=DockStyle.Fill,Text=label,AccessibleName=label,UseMnemonic=false,FlatStyle=FlatStyle.Flat,BackColor=primary?Color.FromArgb(0,105,116):Color.White,ForeColor=primary?Color.White:Color.FromArgb(24,51,68),Font=new Font("Segoe UI",10,FontStyle.Bold),Margin=new Padding(3,4,3,6)};b.FlatAppearance.BorderColor=Color.FromArgb(180,201,207);return b;}
        void ClampWindow(){
            Rectangle area=Screen.FromControl(this).WorkingArea;
            Size=new Size(Math.Min(Width,area.Width),Math.Min(Height,area.Height));
            Location=new Point(Math.Max(area.Left,Math.Min(Left,area.Right-Width)),Math.Max(area.Top,Math.Min(Top,area.Bottom-Height)));
        }
        void ReadWindowSize(){
            try{var m=Store.Read(Path.Combine(root,"window.dat"));if(m==null||!Equals(m["schema"],"window-v1"))return;
                int w,h;if(int.TryParse(m["width"] as string,out w)&&int.TryParse(m["height"] as string,out h)&&w>=MinimumSize.Width&&h>=MinimumSize.Height&&w<=3000&&h<=2000)Size=new Size(w,h);
            }catch{} // preference corruption never blocks VPN or catalog
        }
        void SaveWindowSize(){
            try{Store.PrivateDir(root);Size z=WindowState==FormWindowState.Normal?Size:RestoreBounds.Size;
                if(z.Width>=MinimumSize.Width&&z.Height>=MinimumSize.Height)Store.Write(Path.Combine(root,"window.dat"),new Dictionary<string,object>{{"schema","window-v1"},{"width",z.Width.ToString(CultureInfo.InvariantCulture)},{"height",z.Height.ToString(CultureInfo.InvariantCulture)}});
            }catch{}
        }
        void ClearMetrics(){
            prevSnapshot=null;prevTicks=0;
            metrics.Text="LIVE MEASUREMENTS\nRTT: —   Min: —   Capacity: —\nRx: —   Tx: —   Total: — / —\nInbound wire loss: —   FEC repaired / delivered: —\nActive paths: —   Connections: —";
            pathGrid.Rows.Clear();diagnostic.Text="Core version: —    PQ keys: —\nLargest datagram: —    Sizes dropped: —\nWire loss is before FEC; residual loss is not exported.\nPath counts are datagrams, not application bytes.";
        }
        void RenderMetrics(Snapshot x){
            long ticks=Stopwatch.GetTimestamp();double secs=prevTicks==0?0:(ticks-prevTicks)/(double)Stopwatch.Frequency;
            string rx=Snapshot.Rate(x.BytesDown,prevSnapshot==null?null:prevSnapshot.BytesDown,secs),tx=Snapshot.Rate(x.BytesUp,prevSnapshot==null?null:prevSnapshot.BytesUp,secs);
            metrics.Text="LIVE MEASUREMENTS\nRTT: "+x.Rtt+"   Min: "+x.MinRtt+"   Capacity: "+x.Capacity+
                "\nRx: "+rx+"   Tx: "+tx+"   Total: "+Snapshot.Bytes(x.BytesDown)+" / "+Snapshot.Bytes(x.BytesUp)+
                "\nInbound wire loss: "+x.Loss+"   FEC repaired / delivered: "+x.Repair+
                "\nActive paths: "+x.Tracks+"   Connections: "+x.Connections;
            // Preserve scroll/selection during polls; update existing rows instead of replacing the table.
            while(pathGrid.Rows.Count>x.PathRows.Count)pathGrid.Rows.RemoveAt(pathGrid.Rows.Count-1);
            for(int k=0;k<x.PathRows.Count;k++){
                var p=x.PathRows[k];object[] cells={p.Id,p.State,p.Rtt,p.LossOut,p.LossIn,p.Sent,p.Received};
                if(k>=pathGrid.Rows.Count)pathGrid.Rows.Add(cells);else pathGrid.Rows[k].SetValues(cells);
            }
            diagnostic.Text="Core version: "+(string.IsNullOrEmpty(x.Version)?"—":x.Version)+"    "+x.Secured+
                "\nLargest datagram: "+x.MaxWire+"    Sizes dropped: "+x.Drops+
                "\nWire loss is an estimate before FEC; 0 may mean no sample. Residual loss is not exported."+
                "\nPath counts are datagrams. Rx / Tx are app bytes per second, derived from two core polls.";
            prevSnapshot=x;prevTicks=ticks;
        }
#if TSUBASA_TEST
        internal bool VerifySampleForTest(Snapshot x){
            RenderMetrics(x);
            bool initial=metrics.Text.Contains("Inbound wire loss: 8.25%")&&metrics.Text.Contains("Connections: 32")&&metrics.Text.Contains("Rx: —")&&pathGrid.Rows.Count==3&&Equals(pathGrid.Rows[0].Cells[3].Value,"12.50%")&&diagnostic.Text.Contains("Residual loss is not exported");
            prevSnapshot=new Snapshot{BytesUp=x.BytesUp,BytesDown=x.BytesDown};prevTicks=Stopwatch.GetTimestamp()-2*Stopwatch.Frequency;x.BytesDown+=4096;RenderMetrics(x);
            bool rate=metrics.Text.Contains("Rx: 2.0 KiB/s");
            ClearMetrics();if(!initial)throw new InvalidOperationException("P4 mock initial path/metrics render");if(!rate)throw new InvalidOperationException("P4 mock independent snapshot rate render");if(pathGrid.Rows.Count!=0||!metrics.Text.Contains("Rx: —"))throw new InvalidOperationException("P4 mock empty reset render");return true;
        }
#endif
        void RefreshProfiles(int chosen){
            selecting=true;profiles.Items.Clear();foreach(var p in items)profiles.Items.Add(p.Name);profiles.SelectedIndex=items.Count==0?-1:Math.Min(Math.Max(0,chosen),items.Count-1);selecting=false;
            saved.Text=items.Count+" encrypted saved profile(s)";UpdateActions();
        }
        void SelectChanged(){if(selecting||busy||session!=null||blocked)return;try{Store.SaveCatalog(root,items,Math.Max(0,profiles.SelectedIndex));}catch{detail.Text="Selected profile could not be remembered; catalog was not exposed.";}UpdateActions();}
        void Pick(){if(blocked||busy||session!=null)return;using(var d=new OpenFileDialog()){d.Filter="YAML configuration (*.yaml;*.yml)|*.yaml;*.yml";d.CheckFileExists=true;d.Multiselect=false;if(d.ShowDialog(this)==DialogResult.OK)ImportPath(d.FileName);}}
        void ImportPath(string path){
            try{
                int skipped;var incoming=Profile.Import(BoundedYaml.ReadFile(path),out skipped);
                if(incoming.Count==0){saved.Text="No compatible Tsubasa profile; "+skipped+" skipped.";return;}
                string note=incoming.Count+" compatible Tsubasa profile(s), "+skipped+" skipped. Store these locally using Windows DPAPI?"+
                    (items.Count>0?" This replaces the existing saved catalog; no server or source YAML is changed.":" No automatic connection.");
                if(MessageBox.Show(this,note,"Save encrypted catalog",MessageBoxButtons.YesNo,MessageBoxIcon.Information)!=DialogResult.Yes)return;
                Store.SaveCatalog(root,incoming,0);items=incoming;RefreshProfiles(0);detail.Text="Import complete. Other protocols and unrelated YAML sections were not imported.";
            }catch{detail.Text="Import rejected/unavailable. Existing catalog unchanged. Use a local owner YAML under 512 KiB.";}
        }
        void UpdateActions(){
            if(connect==null)return;
            connect.Enabled=!blocked&&!busy&&session==null&&profiles.SelectedIndex>=0;
            disconnect.Enabled=!blocked&&!busy&&session!=null;import.Enabled=!blocked&&!busy&&session==null;profiles.Enabled=!blocked&&!busy&&session==null;
            connect.Text=session!=null?"Session in progress":"Connect";connect.AccessibleName=connect.Text;connect.BackColor=connect.Enabled?Color.FromArgb(0,105,116):Color.FromArgb(224,232,235);connect.ForeColor=connect.Enabled?Color.White:Color.FromArgb(48,68,78);UpdateTray();
        }
        async Task Connect(){
            if(busy||blocked||session!=null||profiles.SelectedIndex<0)return;
            Profile p=items[profiles.SelectedIndex];busy=true;status.Text="Starting…";active.Text="Active node: —";ClearMetrics();detail.Text="Windows may request administrator rights for the virtual adapter.";UpdateActions();
            try{ session=await Task.Run(()=>Session.Start(root,p));detail.Text="Core launched. Waiting for actual service status; selected profile alone does not prove a connection."; }
            catch(System.ComponentModel.Win32Exception e){status.Text="Not connected";detail.Text=e.NativeErrorCode==1223?"Administrator approval was cancelled.":"Windows could not start the native core.";}
            catch(Exception e){status.Text="Not connected";detail.Text=e is IOException?e.Message:"Could not start the core safely.";}
            finally{busy=false;try{if(session==null&&File.Exists(Path.Combine(root,"session.dat")))session=Session.Recover(root);}catch{blocked=true;}UpdateActions();}
            await Poll();
        }
        async Task Poll(){
            if(polling||busy||blocked||session==null)return;polling=true;Session s=session;
            try{
                string own=await Task.Run(()=>s.State());
                if(busy||session!=s)return;
                if(own=="ended"){
                    bool clean=await Task.Run(()=>s.Clean());if(session!=s||busy)return;if(clean)session=null;status.Text=clean?"Disconnected":"Disconnected • cleanup pending";active.Text="Active node: —";ClearMetrics();detail.Text=clean?"Owned core exited; temporary native config removed.":"Core exited; encrypted recovery journal retained. "+s.CleanupIssue;return;
                }
                if(own!="owned"){status.Text="Core ownership uncertain";active.Text="Active node: —";ClearMetrics();detail.Text="No control command sent. Stop the previous owned session manually if needed.";return;}
                Snapshot x=await Task.Run(()=>s.Poll());if(session!=s||busy)return;
                if(x.Waiting){status.Text="Connecting / waiting";active.Text="Active node: —";ClearMetrics();detail.Text=x.WaitingDetail+" Last core reply "+DateTime.Now.ToString("HH:mm:ss");}
                else if(x.Confirmed){
                    status.Text="Connected • core reported";active.Text="Active node: "+s.Name;
                    RenderMetrics(x);
                    detail.Text="Last core reply "+DateTime.Now.ToString("HH:mm:ss")+" • Local service status, not a website reachability test.";
                }else{status.Text="Core running • session unconfirmed";active.Text="Active node: —";ClearMetrics();detail.Text="No verified active session measurement yet.";}
            }catch{if(!busy&&session==s){status.Text="Core status unavailable";active.Text="Active node: —";ClearMetrics();detail.Text="The private control socket has not replied. Disconnect if necessary; no false connected state.";}}
            finally{polling=false;UpdateActions();}
        }
        async Task<bool> Disconnect(){
            if(busy||session==null)return session==null;busy=true;status.Text="Disconnecting…";UpdateActions();Session s=session;
            bool ok=false;try{ok=await Task.Run(()=>s.Stop());}catch{}
            if(ok){session=null;status.Text="Disconnected";active.Text="Active node: —";ClearMetrics();detail.Text="Owned core exited after graceful stop; local runtime config removed.";}
            else{status.Text=s.ExitConfirmed?"Disconnected • cleanup pending":"Stop not confirmed";active.Text="Active node: —";ClearMetrics();detail.Text=s.ExitConfirmed?"Core exited; encrypted recovery journal retained. Retry Disconnect. "+s.CleanupIssue:"No force kill. The core may still be running. Retry Disconnect; no unrelated process will be stopped.";}
            busy=false;UpdateActions();return ok;
        }

    }
    internal static class Program {
#if TSUBASA_TEST
        static void Must(bool b,string name){if(!b)throw new InvalidOperationException(name);}
        const string Synthetic="proxies:\n  - {name: synthetic-pc, type: tsubasa, server: 127.0.0.1, port: 15300, password: 'synthetic-password-12345', inner: '10.249.153.2/24', dns: '10.249.153.1', udp-streams: false}\n  - {name: skipped, type: trojan, server: example.invalid}\n";
        static Profile Fixture(int port){int skip;var p=Profile.Import(Synthetic,out skip).Single();p.Port=port;return p;}
        static int Test(string evidence,string mode){
            Directory.CreateDirectory(evidence);string log=Path.Combine(evidence,"p2-contract.txt");
            Action<string> mark=x=>File.AppendAllText(log,x+"\n");string root=Path.Combine(Path.GetTempPath(),"TSW-"+Guid.NewGuid().ToString("N").Substring(0,8));Session session=null;
            try{
                Store.PrivateDir(root);int skipped;var accepted=Profile.Import(Synthetic,out skipped);Must(accepted.Count==1&&skipped==1,"Import shape");
                Store.SaveCatalog(root,accepted,0);var enc=File.ReadAllText(Path.Combine(root,"profiles.dat"));Must(!enc.Contains("synthetic-password"),"DPAPI plaintext check");
                int chosen;var back=Store.LoadCatalog(root,out chosen);Must(chosen==0&&back[0].Password==accepted[0].Password&&back[0].Inner=="10.249.153.2/24","DPAPI recover");mark("P2_DPAPI_CATALOG_ROUNDTRIP_PASS");
                var wait=Snapshot.Parse("{\"active\":\"p2-a\",\"waiting\":{\"name\":\"p2-a\",\"problem\":\"not responding\"},\"stats\":{}}","p2-a");Must(wait.Waiting&&!wait.Confirmed&&wait.Rtt=="—","Waiting not connected");
                var status=Snapshot.Parse("{\"active\":\"p2-a\",\"stats\":{\"rtt_ms\":110.5,\"min_rtt_ms\":105.3,\"btlbw_mbps\":4.0,\"loss_pct\":2.50,\"recovered\":10,\"delivered\":100,\"window_lo\":0,\"window_hi\":0},\"paths\":[{\"active\":true},{\"active\":false}]}","p2-a");Must(status.Confirmed&&status.Rtt=="110.5 ms"&&status.Loss=="2.50%"&&status.Repair=="10 / 100"&&status.Tracks=="1/2","Metric semantics");Must(!Snapshot.Parse("{\"active\":\"other\",\"stats\":{\"rtt_ms\":191}}","p2-a").Confirmed,"Wrong active rejected");mark("P2_STATUS_SCHEMA_AND_UNMEASURED_GATES_PASS");
                var native=Snapshot.Parse("{\"active\":\"p2-a\",\"version\":\"310.34\",\"stats\":{\"rtt_ms\":120.3,\"min_rtt_ms\":115.1,\"btlbw_mbps\":0.2,\"loss_pct\":8.25,\"delivered\":24,\"recovered\":4,\"bytes_up\":2048,\"bytes_down\":8192,\"secured\":true,\"max_wire\":1200,\"window_lo\":0,\"window_hi\":0},\"servers\":[{\"name\":\"other\",\"in_use\":true,\"connections\":999},{\"name\":\"p2-a\",\"in_use\":true,\"connections\":32,\"paths\":[{\"id\":0,\"active\":true,\"active_in\":true,\"dead\":false,\"rtt_ms\":189,\"loss\":0.125,\"loss_in\":0.03,\"sent\":102,\"received\":90},{\"id\":1,\"active\":false,\"active_in\":true,\"dead\":false,\"rtt_ms\":194,\"loss_in\":0,\"sent\":2,\"received\":44},{\"id\":2,\"active\":false,\"dead\":true,\"rtt_ms\":0}]}]}","p2-a");
                Must(native.Confirmed&&native.Tracks=="2/3"&&native.PathRows[0].LossOut=="12.50%"&&native.PathRows[0].LossIn=="3.00%"&&native.PathRows[1].State=="Down"&&native.PathRows[1].LossOut=="—"&&native.PathRows[2].State=="Dead"&&native.PathRows[2].Rtt=="—","Native path and direction semantics");
                Must(native.Connections=="32"&&native.BytesUp==2048&&native.BytesDown==8192&&native.MaxWire=="1200 B"&&native.Repair=="4 / 24"&&native.Loss=="8.25%","Native server/stats mapping");
                Must(Snapshot.Rate(8192,4096,2)=="2.0 KiB/s"&&Snapshot.Rate(100,200,2)=="—"&&Snapshot.Rate(200,null,2)=="—"&&Snapshot.Rate(200,100,20)=="—","Measured rate and reset semantics");
                var absent=Snapshot.Parse("{\"active\":\"p2-a\",\"stats\":{\"rtt_ms\":1,\"loss_pct\":0,\"delivered\":0}}","p2-a");
                Must(absent.Loss=="—"&&absent.Tracks=="—"&&absent.Connections=="—"&&absent.BytesDown==null,"Missing/zero sample is not invented");
                mark("P4_NATIVE_STATUS_FIELDS_PATH_DIRECTION_RATE_RESET_PASS");
                Session.VerifyNative();mark("P2_PINNED_CORE_HASH_PASS");
                if(mode=="ui"){
                    Store.PrivateDir(Store.Root());Store.SaveCatalog(Store.Root(),accepted,0);mark("P2_SYNTHETIC_ENCRYPTED_UI_FIXTURE_READY");return 0;
                }
                if(mode=="viewmodel"){
                    using(var dashboard=new Home(null)){Must(dashboard.VerifySampleForTest(native),"Native controls render measured fixture and reset");}
                    mark("P4_NATIVE_DASHBOARD_VIEW_MODEL_RENDER_PASS");return 0;
                }
                if(mode=="tray"){
                    session=Session.Start(root,Fixture(15301),18108);var readyBy=DateTime.UtcNow.AddSeconds(25);bool ready=false;
                    while(DateTime.UtcNow<readyBy&&!ready){try{ready=session.Poll().Waiting;}catch{}Thread.Sleep(300);}
                    Must(ready&&session.State()=="owned","Tray genuine waiting core");
                    Exception trayError=null;Session initialSession=session;
                    using(var form=new Home(null,root)){
                        form.Shown+=async(sender,args)=>{
                            try{await Task.Delay(650);await form.VerifyTrayForTest(initialSession,mark);}
                            catch(Exception ex){trayError=ex;try{initialSession.Stop();}catch{}Application.ExitThread();}
                        };
                        bool closed=false;form.FormClosed+=(sender,args)=>closed=true;
                        Application.Run(form);
                        if(trayError!=null)throw trayError;Must(closed,"Tray Exit closes actual application");
                    }
                    Must(!Identity.Exists(initialSession.Pid)&&!File.Exists(initialSession.Journal),"Tray exit leaves no owned core");
                    session=null;mark("P5_TRAY_EXIT_ACTION_CLOSES_APP_PASS");return 0;
                }
                session=Session.Start(root,Fixture(15301),18108);var until=DateTime.UtcNow.AddSeconds(30);bool waiting=false;
                while(DateTime.UtcNow<until&&!waiting){try{var x=session.Poll();waiting=x.Waiting&&!x.Confirmed;}catch{}Thread.Sleep(400);}
                Must(waiting,"Actual waiting status");mark("P2_REAL_LOCAL_SOCKET_WAITING_NOT_CONNECTED_PASS");
                var recovered=Session.Recover(root);Must(recovered!=null&&recovered.Pid==session.Pid&&recovered.State()=="owned","Recover exact core identity");mark("P2_REAL_SESSION_RECOVERY_PASS");
                bool clean=recovered.Stop();if(recovered.ExitConfirmed)mark("P2_REAL_CORE_EXIT_CONFIRMED");if(!clean)mark("P2_STOP_DETAIL "+(recovered.CleanupIssue==""?"process-exit-not-confirmed":recovered.CleanupIssue));Must(clean,"Actual graceful quit and cleanup");Must(!File.Exists(recovered.Config)&&!File.Exists(recovered.Journal)&&!Identity.Exists(recovered.Pid),"Stop cleanup");session=null;mark("P2_REAL_POST_QUIT_EXIT_AND_CONFIG_CLEANUP_PASS");
                // Repeated genuine transport/control stop cycles on the same binary, no TUN changes.
                for(int cycle=2;cycle<=3;cycle++){
                    session=Session.Start(root,Fixture(15301),18108);until=DateTime.UtcNow.AddSeconds(20);waiting=false;
                    while(DateTime.UtcNow<until&&!waiting){try{var x=session.Poll();waiting=x.Waiting&&!x.Confirmed;}catch{}Thread.Sleep(350);}
                    Must(waiting,"Repeated waiting");
                    // Hold a synthetic config file open without FILE_SHARE_DELETE for one
                    // cycle; release shortly after the genuine core exits to exercise bounded retry.
                    Task release=null;FileStream held=null;
                    if(cycle==2){
                        held=new FileStream(session.Config,FileMode.Open,FileAccess.Read,FileShare.ReadWrite);
                        Session target=session;FileStream lockFile=held;
                        release=Task.Run(()=>{try{var stopBy=DateTime.UtcNow.AddSeconds(25);while(target.State()!="ended"&&DateTime.UtcNow<stopBy)Thread.Sleep(50);Thread.Sleep(650);}finally{lockFile.Dispose();}});
                    }
                    try{clean=session.Stop();}finally{if(release!=null)release.Wait(30000);else if(held!=null)held.Dispose();}
                    if(session.ExitConfirmed)mark("P2_REPEAT_EXIT_CONFIRMED "+cycle);if(!clean)mark("P2_STOP_DETAIL "+session.CleanupIssue);
                    Must(clean&&!File.Exists(session.Journal)&&!Identity.Exists(session.Pid),"Repeated graceful stop");
                    session=null;mark("P2_REPEAT_CLEANUP_PASS "+cycle);if(cycle==2)mark("P2_TRANSIENT_CONFIG_SHARING_LOCK_RECOVERED_PASS");
                }
                if(mode=="live"){
                    session=Session.Start(root,Fixture(15300),18108);until=DateTime.UtcNow.AddSeconds(40);Snapshot measured=null;
                    while(DateTime.UtcNow<until){try{var x=session.Poll();if(x.Confirmed){measured=x;break;}}catch{}Thread.Sleep(400);}
                    Must(measured!=null,"Real synthetic session");mark("P2_REAL_SYNTHETIC_CORE_CONNECTED_PASS");
                    string data=LocalControl.TestProxy(18108,"http://10.249.153.1:18081/");Must(data=="tsubasa-windows-p2-fixture","Actual SOCKS data");mark("P2_REAL_SYNTHETIC_SOCKS_TCP_DATA_PASS");
                    Must(session.Stop(),"Positive graceful stop");session=null;mark("P2_REAL_POSITIVE_CORE_QUIT_PASS");
                }
                return 0;
            }catch(Exception e){mark("P2_TEST_FAILED "+e.GetType().Name+" "+(e is InvalidOperationException?e.Message:Session.SafeFailure("exception",e)));return 1;}
            finally{if(session!=null){try{session.Stop();}catch{}}try{File.Delete(Path.Combine(root,"profiles.dat"));Directory.Delete(root,false);}catch{}}
        }
#endif
        [STAThread] static int Main(string[] args){
#if TSUBASA_TEST
            if(args.Length==3&&args[0]=="--self-test"&&(args[2]=="contract"||args[2]=="ui"||args[2]=="live"||args[2]=="viewmodel"||args[2]=="tray"))return Test(args[1],args[2]);
#endif
            if(args.Length!=0&&!(args.Length==2&&args[0]=="--open-yaml"))return 2;
            bool created;using(var mutex=new Mutex(true,"Local\\TsubasaWindowsClient-"+WindowsIdentity.GetCurrent().User.Value,out created)){
                if(!created){MessageBox.Show("Tsubasa Windows Client is already open.");return 0;}
                Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);Application.Run(new Home(args.Length==2&&args[0]=="--open-yaml"?args[1]:null));return 0;
            }
        }
    }
}
