package io.github.marcopengsys.tsubasaclient;

import android.app.Activity;
import android.content.Intent;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.*;
import org.json.JSONObject;
import java.util.LinkedHashMap;
import java.util.Map;
import android.view.View;
import android.view.WindowInsets;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;

public final class MainActivity extends Activity {
    private EditText endpoint, password, inner, dns;
    private TextView status, stateBadge, health, diagnosticText, profileSource;
    private Button forgetButton, manualButton;
    private ImportedProfiles.Entry activeImported;
    private boolean importing;
    private static final int IMPORT_FILE=101;
    private static final String[] PROFILE_LABELS={"Tsubasa","Hysteria2","Hysteria2 (bandwidth)","VLESS REALITY","VLESS WebSocket TLS","Trojan TLS","VLESS TCP TLS Vision"};
    private Button connectButton, disconnectButton;
    private ScrollView scroll;
    private String displayedState="";
    private static final int BG=0xffF1F5F9, SURFACE=0xffFFFFFF, INK=0xff172B3E,
            MUTED=0xff475B70, BORDER=0xffD5DFE8, TEAL=0xff08736A,
            DARK=0xff142C42, LIGHT_TEXT=0xffE0EDF3, GREEN_LIGHT=0xffADEAD8,
            AMBER_LIGHT=0xffFFE2A8, ERROR=0xff8B2837;
    private LinearLayout focusSink;
    private String pending, pendingEngine, pendingSlot;
    private JSONObject pendingForm;
    private boolean pendingRemember;
    private LinearLayout profileFields;
    private Spinner protocol,encoding;
    private CheckBox remember,udp,insecure,udpStreams;
    private final Map<String,EditText> fields=new LinkedHashMap<>();
    private String activeSlot;
    private boolean settingRemember;
    private boolean pendingSplit;
    private RadioButton globalMode,splitMode;
    private CheckBox wechatDirect;
    private TextView wechatNote;
    private boolean pendingWechat,syncingWechat,pendingUdp;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() {
            String raw=TunnelService.status;
            boolean degraded=TunnelService.pathDegraded&&raw.startsWith("Connected");
            String head=degraded?raw.replace("Connected • IPv4 VPN","VPN active • Path degraded"):raw;
            updateText(status,head);
            updateText(health,TunnelService.healthDetail);
            updateText(diagnosticText,TunnelService.diagnostics+
                    (getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()?"":"\nNotifications off; use in-app Disconnect."));
            boolean active=TunnelService.busy()||raw.startsWith("Connected")||raw.startsWith("Connecting")||raw.startsWith("Preparing")||raw.startsWith("Disconnecting");
            String state=degraded?"Path degraded":raw.startsWith("Connected")?"VPN active":raw.startsWith("Connection failed")?"Connection failed":
                    raw.startsWith("Disconnecting")?"Disconnecting":active?"Connecting":raw.startsWith("VPN permission")?"Permission required":"Offline";
            if(!state.equals(displayedState)){
                displayedState=state;
                stateBadge.setText(state);
                int badgeText=degraded||raw.startsWith("Connection failed")?AMBER_LIGHT:active?GREEN_LIGHT:LIGHT_TEXT;
                stateBadge.setTextColor(badgeText);
                styleButton(connectButton,!active,false);
                styleButton(disconnectButton,active,true);
            }
            handler.postDelayed(this,1000);
        }
    };
    private static void updateText(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private RippleDrawable clickable(int color,int stroke,int radius){
        return new RippleDrawable(ColorStateList.valueOf(0x24244759),rounded(color,stroke,radius),rounded(Color.WHITE,0,radius));
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(TypedValue.COMPLEX_UNIT_SP,size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setLineSpacing(dp(2),1.0f);return t;
    }
    private void add(LinearLayout parent,View child,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin=dp(gap);parent.addView(child,p);
    }
    private LinearLayout column(){
        LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;
    }
    private LinearLayout card(LinearLayout parent,int color,int stroke){
        LinearLayout v=column();v.setPadding(dp(16),dp(14),dp(16),dp(14));
        v.setBackground(rounded(color,stroke,18));add(parent,v,12);return v;
    }
    private void section(LinearLayout parent,String title,String description){
        add(parent,text(title,17,INK,true),0);
        if(!description.isEmpty())add(parent,text(description,13,MUTED,false),4);
    }
    private void styleButton(Button b,boolean primary,boolean stop){
        int fill=primary?(stop?ERROR:TEAL):SURFACE;
        b.setBackgroundTintList(null);b.setBackground(clickable(fill,primary?0:BORDER,12));
        b.setTextColor(primary?Color.WHITE:INK);b.setStateListAnimator(null);
    }
    private Button action(String label,boolean primary,boolean stop){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));b.setPadding(dp(12),dp(10),dp(12),dp(10));
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));styleButton(b,primary,stop);return b;
    }
    private void styleCheck(CompoundButton b){
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{MUTED,INK}));
        b.setButtonTintList(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xff8497A8,TEAL,MUTED}));
        b.setMinHeight(dp(48));b.setTextSize(14);b.setPadding(dp(5),dp(4),dp(8),dp(4));
    }
    private void styleSpinner(Spinner spinner){
        spinner.setMinimumHeight(dp(48));spinner.setPadding(dp(12),dp(6),dp(12),dp(6));
        spinner.setBackgroundTintList(ColorStateList.valueOf(MUTED));
    }
    private void styleInput(EditText e){
        e.setTextColor(INK);e.setHintTextColor(MUTED);e.setTextSize(15);
        e.setBackgroundTintList(null);e.setBackground(rounded(BG,BORDER,10));
        e.setPadding(dp(12),dp(11),dp(12),dp(11));e.setMinHeight(dp(48));
        e.setOnFocusChangeListener((v,hasFocus)->{e.setBackground(rounded(BG,hasFocus?TEAL:BORDER,10));e.setPadding(dp(12),dp(11),dp(12),dp(11));});
    }
    private void fieldLabel(String label,EditText field){
        // The actual input preserves its original hint and content-description
        // for TalkBack and existing UI tests, even after the value is populated.
        TextView t=text(label,13,MUTED,true);t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(profileFields,t,10);add(profileFields,field,4);
    }
    private String fieldLabel(String key,String hint){
        switch(key){
            case "endpoint":return "Server address";
            case "inner":return "Assigned address";
            case "dns":return "Tunnel DNS";
            case "password":return "Authentication";
            case "obfsPassword":return "Obfuscation (optional)";
            case "sni":return "TLS identity";
            case "uuid":return "Client identity";
            case "up":return "Upload limit";
            case "down":return "Download limit";
            case "publicKey":return "Server public key";
            case "shortId":return "Short ID";
            case "wsPath":return "WebSocket path";
            case "wsHost":return "WebSocket HTTP host";
            default:return hint;
        }
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        // Handle Android 15 edge-to-edge and gesture/IME insets explicitly.
        if(android.os.Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout root=column();root.setBackgroundColor(BG);focusSink=root;root.setFocusableInTouchMode(true);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30){
                android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
            }else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout box=column();box.setPadding(dp(16),dp(12),dp(16),dp(16));
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(true);scroll.addView(box);
        root.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1));
        setContentView(root);
        if(android.os.Build.VERSION.SDK_INT>=30)root.post(()->{
            android.view.WindowInsetsController ic=root.getWindowInsetsController();
            if(ic!=null)ic.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        });
        root.requestApplyInsets();

        add(box,text("TSUBASA / CLIENT",12,TEAL,true),0);
        add(box,text("Your VPN",28,INK,true),2);
        add(box,text("Private connection • "+BuildConfig.VERSION_NAME,13,MUTED,false),3);

        LinearLayout connection=card(box,DARK,0);
        stateBadge=text("Offline",12,LIGHT_TEXT,true);stateBadge.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(connection,stateBadge,0);
        status=text("Disconnected",17,Color.WHITE,true);add(connection,status,6);
        health=text("Path health: not running",13,LIGHT_TEXT,false);add(connection,health,8);
        add(connection,text("VPN status is not a guarantee of reachability. No kill switch.",12,LIGHT_TEXT,false),8);

        LinearLayout profiles=card(box,SURFACE,BORDER);
        section(profiles,"Profile","Select a manual profile or an imported backup node.");
        protocol=new Spinner(this);protocol.setContentDescription("Protocol");
        ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,PROFILE_LABELS);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);protocol.setAdapter(choices);styleSpinner(protocol);add(profiles,protocol,6);
        profileSource=text("Manual profile",13,MUTED,false);add(profiles,profileSource,4);
        Button imported=action("Imported profiles",false,false);add(profiles,imported,8);imported.setOnClickListener(v->chooseImported());
        LinearLayout importActions=new LinearLayout(this);importActions.setOrientation(LinearLayout.HORIZONTAL);
        Button fileImport=action("Import YAML file",false,false),urlImport=action("Import HTTPS URL",false,false);
        LinearLayout.LayoutParams importLeft=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1);importLeft.rightMargin=dp(8);
        importActions.addView(fileImport,importLeft);importActions.addView(urlImport,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));add(profiles,importActions,8);
        fileImport.setOnClickListener(v->pickYaml());urlImport.setOnClickListener(v->promptSubscription());
        manualButton=action("Use manual profile",false,false);add(profiles,manualButton,8);manualButton.setVisibility(View.GONE);manualButton.setOnClickListener(v->manualProfile());

        LinearLayout routing=card(box,SURFACE,BORDER);section(routing,"Routing","Changes take effect on the next connection.");
        RadioGroup modes=new RadioGroup(this);modes.setOrientation(RadioGroup.VERTICAL);
        globalMode=new RadioButton(this);globalMode.setId(View.generateViewId());globalMode.setText("Global");styleCheck(globalMode);modes.addView(globalMode);
        splitMode=new RadioButton(this);splitMode.setId(View.generateViewId());splitMode.setText("CN/LAN direct (experimental)");styleCheck(splitMode);modes.addView(splitMode);
        boolean supported=android.os.Build.VERSION.SDK_INT>=RoutePlan.MIN_SPLIT_API;
        splitMode.setEnabled(supported);
        modes.check(supported&&getPreferences(MODE_PRIVATE).getBoolean("cnSplit",false)?splitMode.getId():globalMode.getId());
        add(routing,modes,4);
        wechatDirect=new CheckBox(this);wechatDirect.setText("WeChat always direct");styleCheck(wechatDirect);add(routing,wechatDirect,0);
        wechatNote=text("",12,MUTED,false);add(routing,wechatNote,0);
        wechatDirect.setOnCheckedChangeListener((v,checked)->{if(!syncingWechat)getPreferences(MODE_PRIVATE).edit().putBoolean("wechatDirectIndependent",checked).apply();});
        modes.setOnCheckedChangeListener((g,id)->{getPreferences(MODE_PRIVATE).edit().putBoolean("cnSplit",id==splitMode.getId()).apply();updateWechat();});updateWechat();
        add(routing,text(supported?"Global recommended. Experimental CN/LAN routes by IP allocation, not domain; some app features may fail. DNS tunneled.":"Global recommended. CN/LAN split requires Android 13+.",12,MUTED,false),8);

        LinearLayout settings=card(box,SURFACE,BORDER);
        section(settings,"Connection details","Only fields for the selected profile are shown.");
        profileFields=column();add(settings,profileFields,0);
        remember=new CheckBox(this);remember.setText("Remember this profile (encrypted)");styleCheck(remember);add(settings,remember,8);
        add(settings,text("Credentials are saved only if you choose Remember and connect.",12,MUTED,false),0);
        remember.setOnCheckedChangeListener((v,checked)->{
            if(settingRemember||checked||activeSlot==null)return;
            if(!RememberedProfile.forget(this,activeSlot))Toast.makeText(this,"Could not forget saved profile",Toast.LENGTH_LONG).show();
        });
        forgetButton=action("Forget saved profile",false,false);add(settings,forgetButton,8);
        forgetButton.setOnClickListener(v->{if(activeImported!=null){removeImported();return;}if(activeSlot==null)return;if(!RememberedProfile.forget(this,activeSlot)){Toast.makeText(this,"Could not forget saved profile",Toast.LENGTH_LONG).show();return;}showProfile(activeSlot,false);Toast.makeText(this,"Saved profile removed",Toast.LENGTH_SHORT).show();});
        String prior=getPreferences(MODE_PRIVATE).getString("lastProtocol",Profile.TSUBASA);
        int initial=java.util.Arrays.asList(Profile.SLOTS).indexOf(prior);if(initial<0||!RememberedProfile.exists(this,prior))initial=0;
        protocol.setSelection(initial);showProfile(Profile.SLOTS[initial],true);
        protocol.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(AdapterView<?> parent,View view,int position,long id){String slot=Profile.SLOTS[position];if(!slot.equals(activeSlot))showProfile(slot,true);}
            @Override public void onNothingSelected(AdapterView<?> parent){}
        });

        LinearLayout diagnostics=card(box,SURFACE,BORDER);
        section(diagnostics,"Diagnostics","Sanitized technical details for troubleshooting.");
        diagnosticText=text("",12,MUTED,false);diagnosticText.setTypeface(Typeface.MONOSPACE);add(diagnostics,diagnosticText,8);
        Button copy=action("Copy diagnostics",false,false);add(diagnostics,copy,10);
        copy.setOnClickListener(v->{ClipboardManager cm=getSystemService(ClipboardManager.class);cm.setPrimaryClip(ClipData.newPlainText("Tsubasa diagnostics",TunnelService.diagnostics+"\n"+TunnelService.healthDetail));Toast.makeText(this,"Sanitized diagnostics copied",Toast.LENGTH_SHORT).show();});
        add(box,text("IPv4 tunnel only. No real profile is bundled.",12,MUTED,false),12);

        LinearLayout footer=new LinearLayout(this);footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(dp(16),dp(10),dp(16),dp(10));footer.setBackgroundColor(SURFACE);footer.setElevation(dp(4));
        connectButton=action("Connect",true,false);
        disconnectButton=action("Disconnect",false,true);
        LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1);left.rightMargin=dp(10);
        footer.addView(connectButton,left);footer.addView(disconnectButton,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        root.addView(footer,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        connectButton.setOnClickListener(v->{dismissInput();connect();});
        disconnectButton.setOnClickListener(v -> { android.util.Log.i("TsubasaDiag","UI_STOP_CLICK"); dismissInput(); if(scroll!=null)scroll.smoothScrollTo(0,0); try { startService(new Intent(this,TunnelService.class).setAction("disconnect")); } catch(RuntimeException e) { TunnelService.diagnostics=Diagnostics.report("stop-dispatch",Diagnostics.category(e),0,"none"); android.util.Log.i("TsubasaDiag","UI_STOP_DISPATCH_FAILED"); } });
        root.requestFocus();refresh.run();
    }
    private EditText entry(String key,String hint,boolean secret,String initial){
        EditText e=new EditText(this);e.setHint(hint);e.setContentDescription(hint);e.setSingleLine();e.setSaveEnabled(false);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        else e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        styleInput(e);e.setText(initial);fields.put(key,e);fieldLabel(fieldLabel(key,hint),e);return e;
    }
    private CheckBox toggle(String label,boolean checked){
        CheckBox c=new CheckBox(this);c.setText(label);c.setChecked(checked);c.setSaveEnabled(false);styleCheck(c);add(profileFields,c,6);return c;
    }
    private void showProfile(String slot,boolean restore){
        activeSlot=slot;profileFields.removeAllViews();fields.clear();udp=null;insecure=null;encoding=null;udpStreams=null;
        endpoint=entry("endpoint","VPS hostname:port",false,"");
        if(Profile.TSUBASA.equals(slot)){
            inner=entry("inner","Assigned inner IPv4/CIDR",false,"");
            dns=entry("dns","Tunnel DNS IPv4",false,"");
            password=entry("password","Server pre-shared password",true,"");
            udpStreams=toggle("UDP streams (experimental)",getPreferences(MODE_PRIVATE).getBoolean("udpStreams",false));
            udpStreams.setOnCheckedChangeListener((v,checked)->{if(activeImported==null)getPreferences(MODE_PRIVATE).edit().putBoolean("udpStreams",checked).apply();});
        }else{
            entry("sni","TLS server name",false,"");
            if(Profile.HY2.equals(Profile.engine(slot))){
                entry("password","HY2 password",true,"");entry("obfsPassword","Salamander password (optional)",true,"");
                if(Profile.HY2_BW.equals(slot)){entry("up","Upload Mbps",false,"");entry("down","Download Mbps",false,"");}
                insecure=toggle("Allow unverified TLS (unsafe)",false);
            }else if(Profile.TROJAN.equals(slot)){
                entry("password","Trojan password",true,"");insecure=toggle("Allow unverified TLS (unsafe)",false);
            }else if(Profile.VLESS_TCP_VISION.equals(slot)){
                entry("uuid","VLESS UUID",true,"");insecure=toggle("Allow unverified TLS (unsafe)",false);
            }else{
                entry("uuid","VLESS UUID",true,"");
                if(Profile.REALITY.equals(slot)){entry("publicKey","REALITY public key",false,"");entry("shortId","REALITY short ID (hex)",false,"");}
                else{
                    entry("wsPath","WebSocket path",false,"");entry("wsHost","WebSocket Host",false,"");
                    TextView name=text("Packet encoding",13,MUTED,true);add(profileFields,name,10);
                    encoding=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"xudp","packetaddr","none"});
                    a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);encoding.setAdapter(a);encoding.setSaveEnabled(false);styleSpinner(encoding);add(profileFields,encoding,4);
                }
            }
            udp=toggle("UDP enabled",true);
            if(BuildConfig.MULTICORE_TEST){
                entry("testCa","Synthetic CA PEM base64 (CI only)",false,"");
                EditText importBox=new EditText(this);importBox.setHint("Synthetic form JSON base64 (CI only)");importBox.setContentDescription("Synthetic form JSON base64 (CI only)");importBox.setSaveEnabled(false);importBox.setSingleLine();importBox.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);styleInput(importBox);add(profileFields,importBox,8);
                Button applyFixture=action("Populate synthetic form (CI only)",false,false);add(profileFields,applyFixture,8);
                applyFixture.setOnClickListener(v->{try{
                    String raw=importBox.getText().toString().trim();if(raw.length()>30000)throw new IllegalArgumentException();
                    applyForm(new JSONObject(new String(android.util.Base64.decode(raw,android.util.Base64.DEFAULT),java.nio.charset.StandardCharsets.UTF_8)));
                    importBox.setText("");android.util.Log.i("TsubasaDiag","PROFILE_FIXTURE_POPULATED");
                }catch(Exception bad){Toast.makeText(this,"Invalid synthetic fixture",Toast.LENGTH_SHORT).show();}});
            }
        }
        settingRemember=true;remember.setChecked(false);
        if(restore&&RememberedProfile.exists(this,slot))try{
            JSONObject form=RememberedProfile.read(this,slot);if(form!=null){applyForm(form);remember.setChecked(true);}
        }catch(Exception lost){Toast.makeText(this,"Saved profile unavailable; enter values again",Toast.LENGTH_LONG).show();}
        settingRemember=false;
    }
    private void applyForm(JSONObject form) throws Exception{
        for(Map.Entry<String,EditText> f:fields.entrySet())if(form.has(f.getKey())){
            String value=form.getString(f.getKey());if(value.length()>18000)throw new IllegalArgumentException();f.getValue().setText(value);
        }
        if(udpStreams!=null&&form.has("udpStreams"))udpStreams.setChecked(form.optBoolean("udpStreams",false));
        if(udp!=null)udp.setChecked(form.optBoolean("udp",true));
        if(insecure!=null)insecure.setChecked(form.optBoolean("insecure",false));
        if(encoding!=null){String v=form.optString("packetEncoding","xudp");encoding.setSelection("packetaddr".equals(v)?1:"".equals(v)?2:0);}
    }
    private JSONObject gatherForm() throws Exception{
        JSONObject j=new JSONObject();
        for(Map.Entry<String,EditText> f:fields.entrySet()){
            String value=f.getValue().getText().toString();int max=f.getKey().equals("testCa")?16384:2048;
            if(value.length()>max)throw new IllegalArgumentException("Profile field too long");
            j.put(f.getKey(),value);
        }
        if(udpStreams!=null)j.put("udpStreams",udpStreams.isChecked());
        if(udp!=null)j.put("udp",udp.isChecked());
        if(insecure!=null)j.put("insecure",insecure.isChecked());
        if(encoding!=null)j.put("packetEncoding",encoding.getSelectedItemPosition()==0?"xudp":encoding.getSelectedItemPosition()==1?"packetaddr":"");
        return j;
    }
    private void connect(){
        if(pending!=null)return;
        if(TunnelService.busy()||TunnelService.status.startsWith("Connecting")){Toast.makeText(this,"Disconnect the current session before changing profiles.",Toast.LENGTH_LONG).show();return;}
        final String slot=activeSlot;final JSONObject form;
        try{form=gatherForm();}catch(Exception e){reject("Profile field too long");return;}
        if(!Profile.TSUBASA.equals(slot)&&!form.optBoolean("udp",true)){reject("UDP required for DNS in this preview");return;}
        // Imported or saved insecure settings always require fresh per-connection approval.
        if(form.optBoolean("insecure",false)){
            try{Profile.make(slot,form,true);}catch(Exception e){reject(safeError(e));return;}
            new android.app.AlertDialog.Builder(this).setTitle("Unverified TLS").setMessage("Certificate verification is disabled. An intermediary may impersonate your VPN server. Continue for this connection only?")
                .setNegativeButton("Cancel",null).setPositiveButton("Connect anyway",(d,w)->prepareConnection(slot,form,true)).show();
        }else prepareConnection(slot,form,false);
    }
    private String safeError(Exception e){return e instanceof IllegalArgumentException&&e.getMessage()!=null&&e.getMessage().startsWith("Invalid ")?e.getMessage():"Invalid profile fields";}
    private void reject(String message){android.util.Log.i("TsubasaDiag","PROFILE_VALIDATION_REJECTED");Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private void prepareConnection(String slot,JSONObject form,boolean unsafeConfirmed){
        pendingUdp=Profile.TSUBASA.equals(slot)&&udpStreams!=null&&udpStreams.isChecked();
        try{
            if(Profile.TSUBASA.equals(slot)){
                String[] validated=Profile.validateTsubasa(form);
                String[] ep={validated[0],validated[1]};String pw=validated[2],tun=validated[3],resolver=validated[4];
                pending = "password = "+Toml.quote(pw)+"\nexits = ["+Toml.quote("main="+ep[0]+":"+ep[1])+"]\nactive = \"main\"\ntun-addr = "+Toml.quote(tun)+"\ntransport = \"udp\"\npaths = 4\ndns = ["+Toml.quote(resolver)+"]\n[fec]\nenabled = true\n[obfs]\nenabled = true\n[route]\ndomestic = \"none\"\nsplit = \"client\"\nipv6 = \"block\"\n[streams]\ntcp = true\nudp = "+(pendingUdp?"true":"false")+"\n";
            }else pending=Profile.make(slot,form,unsafeConfirmed).toString();
        }catch(Exception e){pending=null;reject(safeError(e));return;}
        pendingSplit=splitMode.isChecked();pendingWechat=wechatDirect.isChecked();
        if(pendingWechat&&!wechatInstalled()){pending=null;updateWechat();reject("WeChat not installed; reconnect without this switch.");return;}
        if(pendingSplit&&android.os.Build.VERSION.SDK_INT<RoutePlan.MIN_SPLIT_API){pending=null;reject("CN/LAN direct requires Android 13+");return;}
        pendingEngine=Profile.engine(slot);pendingSlot=slot;pendingForm=form;pendingRemember=activeImported==null&&slot.equals(activeSlot)&&remember.isChecked();
        dismissInput();
        if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).getBoolean("notificationAsked",false)){
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},100);return;
        }
        beginVpnConsent();
    }
    private void beginVpnConsent(){if(pending==null)return;Intent consent=VpnService.prepare(this);if(consent==null)startTunnel();else startActivityForResult(consent,99);}
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] results){super.onRequestPermissionsResult(request,perms,results);if(request==100){
        if(results.length==0||results[0]!=android.content.pm.PackageManager.PERMISSION_GRANTED)Toast.makeText(this,"Notification permission denied; disconnect remains available in app.",Toast.LENGTH_LONG).show();
        beginVpnConsent();
    }}
    private boolean wechatInstalled(){try{getPackageManager().getApplicationInfo(BuildConfig.WECHAT_PACKAGE,0);return true;}catch(android.content.pm.PackageManager.NameNotFoundException e){return false;}}
    private void updateWechat(){if(wechatDirect==null||wechatNote==null)return;boolean enabled=wechatInstalled();
        android.content.SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        // Preserve effective dev11 setting: Global previously disabled the bypass.
        if(!prefs.contains("wechatDirectIndependent"))prefs.edit().putBoolean("wechatDirectIndependent",prefs.getBoolean("cnSplit",false)&&prefs.getBoolean("wechatDirect",false)).apply();
        syncingWechat=true;wechatDirect.setEnabled(enabled);wechatDirect.setChecked(enabled&&prefs.getBoolean("wechatDirectIndependent",false));syncingWechat=false;
        wechatNote.setText(!enabled?"WeChat not installed.":"Optional: the whole WeChat app bypasses VPN (including DNS/IPv6). Android Block connections without VPN may prevent access. Applies on Connect.");
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==IMPORT_FILE){if(result==RESULT_OK&&data!=null&&data.getData()!=null){android.net.Uri uri=data.getData();if(!"content".equals(uri.getScheme())){importNotice("Unsupported file source");return;}beginImport(()->{try(java.io.InputStream in=getContentResolver().openInputStream(uri)){return YamlImport.read(in);}});}return;}if(request==99){if(result==RESULT_OK)startTunnel(); else {pending=null;pendingForm=null;TunnelService.status="VPN permission not granted";TunnelService.diagnostics=Diagnostics.report("consent","DENIED",0,"none");}}}
    private void startTunnel(){
        if(pending==null)return;Intent i=new Intent(this,TunnelService.class).putExtra("config",pending).putExtra("cnSplit",pendingSplit).putExtra("wechatDirect",pendingWechat).putExtra("udpStreams",pendingUdp);
        if(!Profile.TSUBASA.equals(pendingEngine))i.putExtra("engine",pendingEngine);
        final String slot=pendingSlot;
        if(pendingRemember && pendingForm!=null)try{
            // Synthetic CA is an isolated CI-only field, never persist it.
            pendingForm.remove("testCa");RememberedProfile.save(this,slot,pendingForm);
            getPreferences(MODE_PRIVATE).edit().putString("lastProtocol",slot).apply();
            android.util.Log.i("TsubasaDiag","PROFILE_ENCRYPTED_SAVE_OK");
        }catch(Exception e){Toast.makeText(this,"Could not save profile; connection will continue",Toast.LENGTH_LONG).show();}
        pending=null;pendingForm=null;
        if(!pendingRemember&&activeImported==null&&slot.equals(activeSlot))for(String key:new String[]{"password","obfsPassword","uuid"})if(fields.containsKey(key))fields.get(key).setText("");
        dismissInput();if(scroll!=null)scroll.smoothScrollTo(0,0);TunnelService.status="Connecting: "+pendingEngine;try{startForegroundService(i);}catch(Exception e){TunnelService.status="Connection failed: service startup";TunnelService.diagnostics=Diagnostics.report("service-start",Diagnostics.category(e),0,"none");}
    }
        private void importNotice(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private String profileLabel(String slot){
        int index=java.util.Arrays.asList(Profile.SLOTS).indexOf(slot);return index>=0?PROFILE_LABELS[index]:"Unknown profile";
    }
    private void pickYaml(){
        if(importing)return;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try{startActivityForResult(picker,IMPORT_FILE);}catch(RuntimeException unavailable){importNotice("File picker unavailable");}
    }
    private void promptSubscription(){
        if(importing)return;
        LinearLayout form=column();form.setPadding(dp(20),dp(8),dp(20),dp(4));
        add(form,text("Fetch once over verified HTTPS. URL/token is never saved. Redirects, rules and remote providers are not followed.",14,MUTED,false),0);
        EditText url=new EditText(this);url.setHint("HTTPS subscription URL");url.setContentDescription("HTTPS subscription URL");url.setSingleLine();
        url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        url.setSaveEnabled(false);url.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);styleInput(url);add(form,url,10);
        new android.app.AlertDialog.Builder(this).setTitle("Import HTTPS URL").setView(form).setNegativeButton("Cancel",null)
            .setPositiveButton("Fetch",(d,w)->{String value=url.getText().toString();url.setText("");beginImport(()->SubscriptionInput.fetch(value));}).show();
    }
    private interface ImportJob{YamlImport.Result run()throws Exception;}
    private void beginImport(ImportJob job){
        if(importing){importNotice("An import is already running");return;}
        importing=true;dismissInput();importNotice("Reading subscription…");
        new Thread(()->{
            try{YamlImport.Result result=job.run();runOnUiThread(()->{importing=false;if(!isDestroyed()&&!isFinishing())reviewImport(result);});}
            catch(Exception failed){String safe=failed instanceof YamlImport.Rejected?failed.getMessage():"Could not read subscription (file access, network or verified TLS failure)";
                runOnUiThread(()->{importing=false;if(!isDestroyed()&&!isFinishing())new android.app.AlertDialog.Builder(this).setTitle("Import not completed").setMessage(safe).setPositiveButton("OK",null).show();});}
        },"subscription-import").start();
    }
    private void reviewImport(YamlImport.Result result){
        StringBuilder message=new StringBuilder();
        message.append(result.accepted.size()).append(" compatible • ").append(result.skipped.size()).append(" skipped\n");
        if(result.otherSectionsIgnored)message.append("Only inline proxy nodes are imported; all other configuration (including rules/providers) is ignored.\n");
        if(!result.accepted.isEmpty()){
            message.append("\nReady to save locally:\n");
            for(YamlImport.Item item:result.accepted)message.append("• ").append(item.name).append(" — ").append(profileLabel(item.slot)).append(item.insecure()?" ⚠ Unverified TLS; confirmation required":"").append("\n");
        }
        if(!result.skipped.isEmpty()){
            message.append("\nNot imported:\n");
            for(String reason:result.skipped)message.append("• ").append(reason).append("\n");
        }
        message.append("\nNothing connects automatically. Existing manual profiles stay unchanged.");
        android.app.AlertDialog.Builder review=new android.app.AlertDialog.Builder(this).setTitle("Review subscription").setMessage(message.toString()).setNegativeButton("Cancel",null);
        if(!result.accepted.isEmpty())review.setPositiveButton("Save imported profiles",(dialog,button)->saveImported(result.accepted));
        else review.setPositiveButton("OK",null);
        review.show();
    }
    private void saveImported(java.util.List<YamlImport.Item> items){
        if(importing)return;importing=true;
        new Thread(()->{
            try{int n=ImportedProfiles.append(getApplicationContext(),items);runOnUiThread(()->{importing=false;if(!isDestroyed()&&!isFinishing())importNotice(n+" imported; existing identical profiles kept");});}
            catch(Exception failed){runOnUiThread(()->{importing=false;if(!isDestroyed()&&!isFinishing())importNotice("Could not save imported profiles (catalog full or unavailable)");});}
        },"subscription-save").start();
    }
    private void chooseImported(){
        if(importing){importNotice("Import in progress");return;}
        try{
            java.util.List<ImportedProfiles.Entry> entries=ImportedProfiles.read(this);
            if(entries.isEmpty()){importNotice("No saved imports. Import a YAML file or HTTPS URL first.");return;}
            String[] labels=new String[entries.size()];
            for(int i=0;i<labels.length;i++){
                ImportedProfiles.Entry e=entries.get(i);
                labels[i]=(i+1)+". "+e.name+" — "+profileLabel(e.slot)+(e.insecure()?" • TLS warning":"");
            }
            new android.app.AlertDialog.Builder(this).setTitle("Choose imported profile").setItems(labels,(d,which)->selectImported(entries.get(which))).setNegativeButton("Cancel",null).show();
        }catch(Exception failed){importNotice("Encrypted imported catalog unavailable; nothing changed");}
    }
    private void selectImported(ImportedProfiles.Entry e){
        try{
            int index=java.util.Arrays.asList(Profile.SLOTS).indexOf(e.slot);if(index<0)throw new IllegalArgumentException();
            activeImported=null;protocol.setSelection(index);showProfile(e.slot,false);activeImported=e;applyForm(e.form);
            protocol.setEnabled(false);remember.setEnabled(false);manualButton.setVisibility(View.VISIBLE);
            profileSource.setText("Imported: "+e.name+"\n"+profileLabel(e.slot)+(e.insecure()?" • Unverified TLS warning":"")+"\nEdits apply to this connection only.");
            forgetButton.setText("Remove imported profile");
        }catch(Exception impossible){manualProfile();importNotice("Imported profile unavailable");}
    }
    private void manualProfile(){
        activeImported=null;protocol.setEnabled(true);remember.setEnabled(true);manualButton.setVisibility(View.GONE);
        profileSource.setText("Manual profile");forgetButton.setText("Forget saved profile");
        int index=protocol.getSelectedItemPosition();if(index<0||index>=Profile.SLOTS.length)index=0;
        showProfile(Profile.SLOTS[index],true);
    }
    private void removeImported(){
        ImportedProfiles.Entry current=activeImported;if(current==null)return;
        new android.app.AlertDialog.Builder(this).setTitle("Remove imported profile").setMessage("Remove this saved imported profile? Manual profiles and the original subscription are unchanged.")
            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                try{if(ImportedProfiles.remove(this,current.id)){manualProfile();importNotice("Imported profile removed");}else importNotice("Imported profile was already absent");}
                catch(Exception failed){importNotice("Could not remove imported profile");}
            }).show();
    }
    private void dismissInput(){
        android.view.View v=getCurrentFocus();
        if(v!=null){android.view.inputmethod.InputMethodManager im=getSystemService(android.view.inputmethod.InputMethodManager.class); if(im!=null)im.hideSoftInputFromWindow(v.getWindowToken(),0);}
        if(focusSink!=null)focusSink.requestFocus();
    }
    @Override protected void onResume(){super.onResume();dismissInput();updateWechat();}
    @Override protected void onDestroy(){handler.removeCallbacks(refresh);pending=null;pendingForm=null;super.onDestroy();}
}
