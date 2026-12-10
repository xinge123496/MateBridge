package phone.bridge;

import android.util.Base64;
import org.json.JSONObject;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import java.security.SecureRandom;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;
import java.io.*;

class Wire {
    static boolean valid(String code) {
        return code.matches("https://[a-z0-9-]+\\.trycloudflare\\.com#[A-Za-z0-9_-]{43}=");
    }
    static JSONObject request(String code,JSONObject request) throws Exception {
        if (!valid(code)) throw new IOException("配对码无效");
        String[] parts = code.split("#");
        SecretKeySpec key = new SecretKeySpec(Base64.decode(parts[1],Base64.URL_SAFE),"AES");
        byte[] nonce = new byte[12]; new SecureRandom().nextBytes(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));
        cipher.updateAAD("phone".getBytes(StandardCharsets.UTF_8));
        request.put("time",System.currentTimeMillis()/1000);
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        packet.write(nonce);
        packet.write(cipher.doFinal(request.toString().getBytes(StandardCharsets.UTF_8)));
        HttpsURLConnection conn = (HttpsURLConnection)new URL(parts[0]+"/message").openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(10000); conn.setReadTimeout("configure".equals(request.optString("op"))?65000:20000);
            conn.setRequestMethod("POST"); conn.setDoOutput(true);
            try(OutputStream out=conn.getOutputStream()) { out.write(Base64.encode(packet.toByteArray(),Base64.NO_WRAP)); }
            if (conn.getResponseCode()!=200) throw new IOException("连接失败 "+conn.getResponseCode());
            byte[] reply;
            try (InputStream in=conn.getInputStream(); ByteArrayOutputStream buffer=new ByteArrayOutputStream()) {
                byte[] block=new byte[8192]; int n;
                while ((n=in.read(block))!=-1) buffer.write(block,0,n);
                reply=Base64.decode(buffer.toByteArray(),Base64.DEFAULT);
            }
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOf(reply,12)));
            cipher.updateAAD("mac".getBytes(StandardCharsets.UTF_8)); cipher.updateAAD(nonce);
            return new JSONObject(new String(cipher.doFinal(reply,12,reply.length-12),StandardCharsets.UTF_8));
        } finally { conn.disconnect(); }
    }
}
