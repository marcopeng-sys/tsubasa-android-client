package io.github.marcopengsys.tsubasaclient;
import org.json.JSONObject;
final class HealthSnapshotTest{
 static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  JSONObject payload=new JSONObject("""
   {"paths":[
    {"id":0,"active":true,"dead":false,"rtt_ms":210,"sent":1000,"received":300,"loss":0.125,"loss_in":0.071},
    {"id":1,"active":true,"rtt_ms":190,"sent":8,"received":90,"loss":0,"loss_in":1},
    {"id":2,"active":false,"dead":true,"rtt_ms":0,"sent":10,"received":20,"loss":1.3,"loss_in":-1},
    {"id":3,"active":false,"loss":"0.2","loss_in":null}],
    "stats":{"recovered":123,"delivered":456,"loss_pct":99.99,"bytes_up":10000,"bytes_down":11000}}
   """);
  HealthSnapshot h=HealthSnapshot.read(payload,true);
  check(h.total==4&&h.active==2&&h.dead==1&&h.minRtt==190,"path summary");
  check(h.sent==1018&&h.received==410,"path datagrams");
  check(h.detail.contains("↑ 12.5%   ↓ 7.1%"),"direction-specific measured nonzero");
  check(h.detail.contains("↑ 0.0%   ↓ 100.0%"),"valid zero and upper bound");
  check(h.detail.contains("Path 3: ↑ —   ↓ —")&&h.detail.contains("Path 4: ↑ —   ↓ —"),"invalid and missing");
  check(h.detail.contains("123 recovered / 456 delivered")&&!h.detail.contains("99.99"),"native counts only; do not misrepresent aggregate");
  HealthSnapshot fresh=HealthSnapshot.read(payload,false);
  check(fresh.minRtt==-1&&fresh.detail.contains("FEC (session): —")&&!fresh.detail.contains("12.5%"),"reset estimated observations");
  HealthSnapshot absent=HealthSnapshot.read(new JSONObject("{}"),true);
  check(absent.total==0&&absent.minRtt==-1&&absent.detail.contains("No per-path sample")&&absent.detail.contains("— recovered / — delivered"),"absent stats");
  check(HealthSnapshot.counter(new JSONObject("{\"x\":0}"),"x").equals("0"),"actual zero counter");
  check(HealthSnapshot.counter(new JSONObject("{\"x\":-1}"),"x").equals("—"),"negative counter invalid");
  check(HealthSnapshot.unavailable().contains("Path loss: —"),"stopped/unavailable");
  System.out.println("ALPHA5_HEALTH_NONZERO_BOUNDS_DIRECTION_MISSING_RESET_PASS");
 }
}
