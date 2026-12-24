package yamabiko
import (
 "bufio"
 "context"
 "encoding/json"
 "fmt"
 "net"
 "net/http"
 "testing"
 "time"
)
// Standalone harness only: mirrors the two new Tunnel fields.
type Tunnel struct {
 probeCtx context.Context
 probeOpen func(string)(net.Conn,error)
}
func TestSelectedPath(t *testing.T){
 for _,tt:=range []struct{name,body string;good bool}{{"good","tsubasa-emulator-tcp",true},{"bad-origin","other",false}} {
  t.Run(tt.name,func(t *testing.T){
   caller,server:=net.Pipe()
   defer server.Close()
   tun:=&Tunnel{probeCtx:context.Background(),probeOpen:func(addr string)(net.Conn,error){
    if addr!="198.18.0.1:18080"{t.Fatal(addr)}
    go func(){
     defer server.Close()
     req,err:=http.ReadRequest(bufio.NewReader(server))
     if err!=nil||req.URL.Path!="/path-probe"{t.Errorf("request mismatch");return}
     fmt.Fprintf(server,"HTTP/1.0 200 OK\r\nContent-Length: %d\r\n\r\n%s",len(tt.body),tt.body)
    }()
    return caller,nil
   }}
   raw,err:=tun.ProbePath(true)
   if (err==nil)!=tt.good{t.Fatalf("wanted %t got %v",tt.good,err)}
   if tt.good{
    var result map[string]int64
    if err=json.Unmarshal([]byte(raw),&result);err!=nil||result["http_status"]!=200||result["elapsed_ms"]<0{t.Fatal("result")}
   }
  })
 }
}
func TestCancelledProbe(t *testing.T){
 ctx,cancel:=context.WithCancel(context.Background())
 c,s:=net.Pipe();defer s.Close()
 tun:=&Tunnel{probeCtx:ctx,probeOpen:func(string)(net.Conn,error){return c,nil}}
 time.AfterFunc(40*time.Millisecond,cancel)
 start:=time.Now();_,err:=tun.ProbePath(true)
 if err==nil||time.Since(start)>time.Second{t.Fatalf("cancel not bounded: %v",err)}
}

