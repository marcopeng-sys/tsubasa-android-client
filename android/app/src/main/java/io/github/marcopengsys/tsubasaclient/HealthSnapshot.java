package io.github.marcopengsys.tsubasaclient;

import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Native session estimates, never an application-level packet-loss test. */
final class HealthSnapshot {
    final int total, active, dead;
    final long sent, received, minRtt;
    final String detail;

    private HealthSnapshot(int total,int active,int dead,long sent,long received,long minRtt,String detail) {
        this.total=total;this.active=active;this.dead=dead;this.sent=sent;this.received=received;
        this.minRtt=minRtt;this.detail=detail;
    }

    private static final String UNKNOWN="—";
    // The native per-path loss fields are fractions in [0,1] and are absent
    // until known. Do not coerce null, malformed, negative or oversized samples to zero.
    static String percent(JSONObject obj,String key) {
        Object raw=obj.opt(key);
        if(!(raw instanceof Number))return UNKNOWN;
        double value=((Number)raw).doubleValue();
        return Double.isFinite(value)&&value>=0&&value<=1
                ?String.format(Locale.ROOT,"%.1f%%",100*value):UNKNOWN;
    }
    static String counter(JSONObject obj,String key) {
        if(obj==null)return UNKNOWN;
        Object raw=obj.opt(key);
        if(!(raw instanceof Number))return UNKNOWN;
        String value=raw.toString();
        if(!value.matches("[0-9]+"))return UNKNOWN;
        // Status includes Go uint64; preserve exact nonnegative decimal representation.
        return value;
    }

    static HealthSnapshot read(JSONObject body, boolean estimatesFresh) throws JSONException {
        JSONArray paths=body.optJSONArray("paths");JSONObject stats=body.optJSONObject("stats");
        int total=paths==null?0:paths.length(),active=0,dead=0;
        long sent=0,received=0,minRtt=-1;
        StringBuilder rows=new StringBuilder();
        for(int i=0;i<total;i++) {
            JSONObject p=paths.getJSONObject(i);
            if(p.optBoolean("dead"))dead++;
            if(p.optBoolean("active"))active++;
            sent+=Math.max(0,p.optLong("sent",0));received+=Math.max(0,p.optLong("received",0));
            long r=p.optLong("rtt_ms",0);
            if(r>0&&(minRtt<0||r<minRtt))minRtt=r;
            rows.append("\nPath ").append(i+1).append(": ↑ ")
                .append(estimatesFresh?percent(p,"loss"):UNKNOWN).append("   ↓ ")
                .append(estimatesFresh?percent(p,"loss_in"):UNKNOWN);
            if(p.optBoolean("dead"))rows.append(" · inactive");
        }
        if(total==0)rows.append("\nNo per-path sample");
        String counters=estimatesFresh?counter(stats,"recovered")+" recovered / "+counter(stats,"delivered")+" delivered":UNKNOWN;
        String text="Path loss (raw, rolling session; ↑ up / ↓ down)"+rows
                +"\nFEC (session): "+counters;
        return new HealthSnapshot(total,active,dead,sent,received,estimatesFresh?minRtt:-1,text);
    }

    static String unavailable() {
        return "Path loss: — (no current sample)\nFEC (session): —";
    }
}
