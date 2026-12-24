package io.github.marcopengsys.tsubasaclient;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import java.util.*;

/** Local-only app selection; strict unique-UID safety before excluding any app. */
final class AppBypassSettings {
    static final String KEY="appBypassV4";
    static final int MAX_SELECTED=128;
    static Set<String> load(SharedPreferences prefs) {
        if(!prefs.contains(KEY)) {
            Set<String> migrated=new HashSet<>();
            if(prefs.getBoolean("wechatDirectIndependent",prefs.getBoolean("cnSplit",false)&&prefs.getBoolean("wechatDirect",false)))
                migrated.add(BuildConfig.WECHAT_PACKAGE);
            prefs.edit().putStringSet(KEY,migrated).apply();
        }
        return new HashSet<>(prefs.getStringSet(KEY,Collections.emptySet()));
    }
    static void save(SharedPreferences prefs,Set<String> selected) {
        if(selected.size()>MAX_SELECTED)throw new IllegalArgumentException("Too many bypass apps");
        prefs.edit().putStringSet(KEY,new HashSet<>(selected)).apply();
    }
    static boolean eligible(Context c,String pkg) {
        if(pkg==null||pkg.equals(c.getPackageName()))return false;
        try {
            PackageManager pm=c.getPackageManager();ApplicationInfo info=pm.getApplicationInfo(pkg,0);
            if(info.uid<10000||!info.enabled)return false;
            String[] owners=pm.getPackagesForUid(info.uid);
            return owners!=null&&owners.length==1&&pkg.equals(owners[0]);
        }catch(PackageManager.NameNotFoundException|RuntimeException e){return false;}
    }
    static final class Choice {
        final String pkg,label;
        Choice(String pkg,String label){this.pkg=pkg;this.label=label;}
    }
    static List<Choice> choices(Context c) {
        PackageManager pm=c.getPackageManager();List<Choice> result=new ArrayList<>();
        for(ApplicationInfo app:pm.getInstalledApplications(0))if(eligible(c,app.packageName)){
            String label=String.valueOf(app.loadLabel(pm));result.add(new Choice(app.packageName,label));
        }
        result.sort(Comparator.comparing((Choice x)->x.label.toLowerCase(Locale.ROOT)).thenComparing(x->x.pkg));
        return result;
    }
    static ArrayList<String> resolve(Context c,Collection<String> requested) {
        TreeSet<String> safe=new TreeSet<>();if(requested==null)return new ArrayList<>();
        if(requested.size()>MAX_SELECTED)throw new IllegalArgumentException("Too many bypass apps");
        for(String pkg:requested)if(eligible(c,pkg))safe.add(pkg);
        return new ArrayList<>(safe);
    }
}
