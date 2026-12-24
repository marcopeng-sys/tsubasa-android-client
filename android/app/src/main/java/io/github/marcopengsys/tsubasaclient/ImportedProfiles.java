package io.github.marcopengsys.tsubasaclient;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Separate encrypted catalog: does not modify the existing RememberedProfile slots. */
final class ImportedProfiles {
    private static final String ALIAS="tsubasa_client_vpn_imported_catalog_aes_v1";
    private static final String FILENAME="imported_catalog_v1.enc";
    private static final byte[] AAD="imported_catalog_v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MAGIC={'T','I','C',1};
    private static final int MAX_ENTRIES=250, MAX_PAYLOAD=1200*1024;
    static final class Entry {
        final String id,name,slot;final JSONObject form;
        Entry(String id,String name,String slot,JSONObject form){this.id=id;this.name=name;this.slot=slot;this.form=form;}
    }
    private static AtomicFile file(Context c){return new AtomicFile(new File(c.getFilesDir(),FILENAME));}
    private static SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException("Catalog key unavailable");
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return kg.generateKey();
    }
    static synchronized List<Entry> read(Context context)throws Exception{
        ArrayList<Entry> entries=new ArrayList<>();
        AtomicFile f=file(context);byte[] data;
        try(FileInputStream in=f.openRead()){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] chunk=new byte[8192];
            for(int n;(n=in.read(chunk))!=-1;){if(n>MAX_PAYLOAD-out.size())throw new IOException("Catalog exceeds size limit");out.write(chunk,0,n);}
            data=out.toByteArray();
        }catch(FileNotFoundException absent){
            // Treat only truly nonexistent catalog as empty. Never overwrite an unreadable file.
            if(f.getBaseFile().exists()||new File(f.getBaseFile().getPath()+".bak").exists())throw absent;
            return entries;
        }
        if(data.length<32||!Arrays.equals(MAGIC,Arrays.copyOf(data,4)))throw new IOException("Catalog format");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(data,4,16)));cipher.updateAAD(AAD);
        byte[] plain=cipher.doFinal(data,16,data.length-16);
        try{
            JSONArray arr=new JSONArray(new String(plain,StandardCharsets.UTF_8));
            if(arr.length()>MAX_ENTRIES)throw new IOException("Catalog entry limit");
            HashSet<String> ids=new HashSet<>();
            for(int i=0;i<arr.length();i++){
                JSONObject o=arr.getJSONObject(i);String id=o.getString("id"),name=o.getString("name"),slot=o.getString("slot");
                if(!id.matches("[0-9a-f-]{36}")||!ids.add(id)||name.length()>160||name.isEmpty())throw new IOException("Catalog item invalid");
                JSONObject form=o.getJSONObject("form");
                if(!Profile.TSUBASA.equals(slot))throw new IOException("Unsupported saved protocol");Profile.validateTsubasa(form);
                entries.add(new Entry(id,name,slot,form));
            }
            return entries;
        }finally{Arrays.fill(plain,(byte)0);}
    }
    static synchronized int append(Context c,List<YamlImport.Item> input)throws Exception{
        List<Entry> entries=read(c);
        int added=0;
        for(YamlImport.Item item:input){
            if(!Profile.TSUBASA.equals(item.slot))throw new IOException("Unsupported imported protocol");Profile.validateTsubasa(item.form);
            boolean duplicate=false;
            for(Entry prior:entries)if(prior.name.equals(item.name)&&prior.slot.equals(item.slot)&&prior.form.toString().equals(item.form.toString())){duplicate=true;break;}
            if(duplicate)continue;
            if(entries.size()>=MAX_ENTRIES)throw new IOException("Imported catalog full");
            entries.add(new Entry(UUID.randomUUID().toString(),item.name,item.slot,item.form));added++;
        }
        if(added>0)write(c,entries);
        return added;
    }
    static synchronized boolean remove(Context c,String id)throws Exception{
        List<Entry> entries=read(c);
        if(!entries.removeIf(e->e.id.equals(id)))return false;
        write(c,entries);return true;
    }
    private static void write(Context c,List<Entry> entries)throws Exception{
        if(entries.size()>MAX_ENTRIES)throw new IOException("Catalog full");
        JSONArray a=new JSONArray();
        for(Entry e:entries)a.put(new JSONObject().put("id",e.id).put("name",e.name).put("slot",e.slot).put("form",e.form));
        byte[] plain=a.toString().getBytes(StandardCharsets.UTF_8),encrypted;
        if(plain.length>MAX_PAYLOAD-32){Arrays.fill(plain,(byte)0);throw new IOException("Catalog too large");}
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        try{
            cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(AAD);encrypted=cipher.doFinal(plain);
        }finally{Arrays.fill(plain,(byte)0);}
        byte[] iv=cipher.getIV();if(iv.length!=12)throw new IOException("Unexpected catalog IV");
        AtomicFile file=file(c);FileOutputStream out=null;
        try{
            out=file.startWrite();out.write(MAGIC);out.write(iv);out.write(encrypted);file.finishWrite(out);out=null;
        }catch(Exception failure){if(out!=null)file.failWrite(out);throw failure;}
    }
}
