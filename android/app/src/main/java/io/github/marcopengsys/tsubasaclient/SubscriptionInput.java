package io.github.marcopengsys.tsubasaclient;

import java.net.URI;
import java.io.InputStream;
import javax.net.ssl.HttpsURLConnection;

/** Explicit foreground subscription download only; never persists URL, redirects or tokens. */
final class SubscriptionInput {
    static URI validated(String input)throws YamlImport.Rejected{
        try{
            if(input==null||input.length()>4096)throw new IllegalArgumentException();
            URI uri=new URI(input.trim());
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null||
                    uri.getPort()==0||uri.getPort()>65535||uri.isOpaque())throw new IllegalArgumentException();
            return uri;
        }catch(Exception invalid){throw new YamlImport.Rejected("Enter a valid HTTPS subscription URL without embedded user-info or fragment");}
    }
    static YamlImport.Result fetch(String input)throws Exception{
        URI uri=validated(input);
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
        // Platform TLS trust and hostname checks are untouched.
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setUseCaches(false);
        c.setRequestMethod("GET");c.setRequestProperty("Accept","application/yaml, text/yaml, text/plain, */*");
        c.setRequestProperty("Cache-Control","no-store");
        try{
            int code=c.getResponseCode();
            if(code>=300&&code<400)throw new YamlImport.Rejected("Subscription redirects are not accepted");
            if(code!=200)throw new YamlImport.Rejected("Subscription server returned an unsuccessful HTTP status");
            long size=c.getContentLengthLong();
            if(size>YamlImport.MAX_BYTES)throw new YamlImport.Rejected("Subscription exceeds 512 KiB");
            try(InputStream in=c.getInputStream()){return YamlImport.read(in);}
        }finally{c.disconnect();}
    }
}
