package io.github.marcopengsys.tsubasaclient;
import java.util.*;
final class RegionalPresetTest{
 static void check(boolean p){if(!p)throw new AssertionError("region policy");}
 public static void main(String[] a){
  List<String> dns=Arrays.asList("10.9.0.1");List<String> cn=Arrays.asList("1.0.1.0/24");
  RoutePlan global=RoutePlan.createPreset(RoutePlan.GLOBAL,35,null,"10.9.0.2",24,dns);
  RoutePlan lan=RoutePlan.createPreset(RoutePlan.LAN_ONLY,35,null,"10.9.0.2",24,dns);
  RoutePlan region=RoutePlan.createPreset(RoutePlan.CN_LAN,35,cn,"10.9.0.2",24,dns);
  check(global.excluded.isEmpty());check(RoutePlan.contains(lan.excluded,"192.168.1.20"));check(!RoutePlan.contains(lan.excluded,"1.0.1.1"));check(RoutePlan.contains(region.excluded,"1.0.1.1"));check(RoutePlan.contains(region.excluded,"192.168.1.20"));
  check(!RoutePlan.contains(lan.excluded,"10.9.0.1")&&!RoutePlan.contains(region.excluded,"10.9.0.1"));
  check(!RoutePlan.contains(lan.excluded,"8.8.8.8")&&!RoutePlan.contains(region.excluded,"8.8.8.8"));
  try{RoutePlan.createPreset("random",35,cn,"10.9.0.2",24,dns);throw new AssertionError();}catch(IllegalArgumentException expected){}
  try{RoutePlan.createPreset(RoutePlan.LAN_ONLY,32,null,"10.9.0.2",24,dns);throw new AssertionError();}catch(IllegalArgumentException expected){}
  System.out.println("REGIONAL_PRESET_CONTRACT_PASS");
 }
}
