package phone.bridge;

import android.content.*;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.security.*;
import java.util.*;

class Attachments {
    static JSONArray draft(SharedPreferences prefs,String thread){
        try{return new JSONArray(prefs.getString("attachments:"+thread,"[]"));}catch(JSONException e){return new JSONArray();}
    }
    static void pick(Main host,boolean photos){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(photos?"image/*":"*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        host.startActivityForResult(i,4);
    }
    static JSONObject describe(Main host,Uri uri)throws Exception{
        ContentResolver resolver=host.getContentResolver();
        resolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String name="附件";long size=-1;
        try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(c!=null && c.moveToFirst()){name=c.getString(0);if(!c.isNull(1))size=c.getLong(1);}
        }
        if(size>128L*1024*1024)throw new IOException("单个附件上限为 128 MB");
        return new JSONObject().put("uri",uri.toString()).put("name",name).put("size",size)
            .put("type",resolver.getType(uri)).put("id",UUID.randomUUID().toString());
    }
    static void show(Main host,LinearLayout tray,JSONArray list)throws JSONException{
        tray.removeAllViews();
        for(int i=0;i<list.length();i++){
            JSONObject f=list.getJSONObject(i);final int index=i;
            LinearLayout row=host.row(tray);
            if(f.optString("type").startsWith("image/")){
                ImageView image=new ImageView(host);row.addView(image,host.dp(48),host.dp(48));
                if(android.os.Build.VERSION.SDK_INT>=29){
                    Uri uri=Uri.parse(f.getString("uri"));
                    host.network.execute(()->{try{
                        android.graphics.Bitmap b=host.getContentResolver().loadThumbnail(uri,new android.util.Size(96,96),null);
                        host.runOnUiThread(()->image.setImageBitmap(b));
                    }catch(Exception ignored){}});
                }
            }
            TextView name=host.label(row,f.getString("name"),14);host.grow(name);
            host.action(row,"×","移除附件",v->{list.remove(index);host.prefs.edit().putString("attachments:"+host.tid,list.toString()).apply();host.showFiles();});
        }
    }
    static JSONArray upload(Sync service,String code,String thread,String requestId,JSONArray files)throws Exception{
        JSONArray ids=new JSONArray();
        for(int j=0;j<files.length();j++){
            JSONObject f=files.getJSONObject(j);String id=f.getString("id"),name=f.getString("name");
            long offset=0,size=f.optLong("size",-1);MessageDigest sha=MessageDigest.getInstance("SHA-256");
            try(InputStream in=service.getContentResolver().openInputStream(Uri.parse(f.getString("uri")))){
                if(in==null)throw new IOException("无法打开 "+name);
                byte[] block=new byte[384*1024];int n;
                while((n=in.read(block))!=-1){
                    if(n==0)continue;
                    if(!code.equals(service.prefs.getString("pair","")))throw new IOException("配对已变化");
                    sha.update(block,0,n);
                    JSONObject part=part(thread,requestId,id,name,offset).put("data",Base64.encodeToString(block,0,n,Base64.NO_WRAP));
                    offset+=n;Sync.request(code,part);
                    String progress=size>0?Math.min(100,100*offset/size)+"%":offset/1024+" KB";
                    service.prefs.edit().putString("status","上传 "+name+" · "+progress).apply();
                    service.sendBroadcast(new Intent(Sync.STATE).setPackage(service.getPackageName()));
                }
                StringBuilder hash=new StringBuilder();
                for(byte value:sha.digest())hash.append(String.format(Locale.ROOT,"%02x",value&255));
                Sync.request(code,part(thread,requestId,id,name,offset).put("data","").put("end",true).put("sha",hash.toString()));
            }
            ids.put(id);
        }
        return ids;
    }
    static JSONObject part(String thread,String requestId,String id,String name,long offset)throws JSONException{
        if(thread.startsWith("draft:"))
            return new JSONObject().put("op","uploadDraft").put("draft",requestId).put("file",id).put("name",name).put("offset",offset);
        return new JSONObject().put("op","upload").put("thread",thread).put("file",id).put("name",name).put("offset",offset);
    }
}
