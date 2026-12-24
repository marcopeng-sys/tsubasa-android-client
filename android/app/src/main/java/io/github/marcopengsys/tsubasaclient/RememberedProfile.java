package io.github.marcopengsys.tsubasaclient;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Private encrypted storage; one slot, one fresh IV. Android Keystore key never leaves device. */
final class RememberedProfile {
    private static final String ALIAS="tsubasa_client_vpn_profile_aes_v1";
    private static final String STORE="remembered_profile_encrypted_v1";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(STORE,Context.MODE_PRIVATE);}
    private static SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException("key missing");
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return kg.generateKey();
    }
    private static byte[] aad(String slot){return (STORE+":"+slot).getBytes(StandardCharsets.UTF_8);}
    static boolean exists(Context c,String slot){return prefs(c).contains(slot);}
    static synchronized void save(Context c,String slot,JSONObject form)throws Exception{
        byte[] plain=form.toString().getBytes(StandardCharsets.UTF_8);
        if(plain.length>4096)throw new IllegalArgumentException("saved profile too large");
        byte[] encrypted;
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        try {
            cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(aad(slot));encrypted=cipher.doFinal(plain);
        } finally {java.util.Arrays.fill(plain,(byte)0);}
        byte[] iv=cipher.getIV();
        if(iv.length!=12)throw new IllegalStateException("unexpected GCM IV");
        String payload=Base64.encodeToString(iv,Base64.NO_WRAP)+"."+Base64.encodeToString(encrypted,Base64.NO_WRAP);
        if(!prefs(c).edit().putString(slot,payload).commit())throw new IllegalStateException("save failed");
    }
    static synchronized JSONObject read(Context c,String slot)throws Exception{
        String payload=prefs(c).getString(slot,null);if(payload==null)return null;
        if(payload.length()>8192)throw new IllegalStateException("payload size");
        String[] parts=payload.split("\\.",-1);if(parts.length!=2)throw new IllegalStateException("payload format");
        byte[] iv=Base64.decode(parts[0],Base64.NO_WRAP),data=Base64.decode(parts[1],Base64.NO_WRAP);
        if(iv.length!=12||data.length<16)throw new IllegalStateException("GCM format");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,iv));cipher.updateAAD(aad(slot));
        byte[] plain=cipher.doFinal(data);
        try {return new JSONObject(new String(plain,StandardCharsets.UTF_8));} finally {java.util.Arrays.fill(plain,(byte)0);}
    }
    static synchronized boolean forget(Context c,String slot){return prefs(c).edit().remove(slot).commit();}
}
