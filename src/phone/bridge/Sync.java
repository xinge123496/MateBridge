package phone.bridge;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import org.json.*;
import java.util.concurrent.*;

public class Sync extends Service {
    final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    SharedPreferences prefs;
    NotificationManager notices;
    ScheduledFuture<?> poll;
    static final String STATE="phone.bridge.STATE";
    static JSONObject request(String code,JSONObject req) throws Exception {
        JSONObject result=Wire.request(code,req);
        if(result.optBoolean("retryable"))throw new java.io.IOException(result.getString("error"));
        if(result.has("error")) throw new IllegalStateException(result.getString("error"));
        return result;
    }
    public void onCreate(){
        super.onCreate();prefs=getSharedPreferences("bridge",0);notices=getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel("service","连接状态",NotificationManager.IMPORTANCE_LOW));
        notices.createNotificationChannel(new NotificationChannel("replies","Codex 新回复",NotificationManager.IMPORTANCE_HIGH));
    }
    Notification notice(String tid,String title,String body){
        Intent intent=new Intent(this,Main.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if(tid!=null)intent.setData(Uri.fromParts("chat",tid,null));
        PendingIntent open=PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,tid==null?"service":"replies").setContentTitle(title).setContentText(body)
            .setSmallIcon(android.R.drawable.stat_notify_chat).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(tid!=null).build();
    }
    public int onStartCommand(Intent i,int flags,int id){
        startForeground(1,notice(null,"Mac 对话","正在检查已订阅聊天的新回复"));
        if(poll==null)poll=worker.scheduleWithFixedDelay(this::sync,0,8,TimeUnit.SECONDS);
        else if(i!=null && "refresh".equals(i.getAction()))worker.execute(this::sync);
        return START_STICKY;
    }
    long nextQuota;
    void sync(){
        String code=prefs.getString("pair","");
        if(code.isEmpty() || !prefs.getBoolean("v2",false))return;
        try{
            String pending=prefs.getString("pending","");
            if(!pending.isEmpty()){
                JSONObject req=new JSONObject(pending);
                try{
                    JSONArray selected=req.optJSONArray("localFiles");
                    if(selected!=null){req.put("files",Attachments.upload(this,code,req.getString("thread"),req.getString("id"),selected));req.remove("localFiles");}
                    JSONObject sent=request(code,req);
                    if(!code.equals(prefs.getString("pair","")))return;
                    SharedPreferences.Editor done=prefs.edit().remove("pending").remove("sendError");
                    if("create".equals(req.optString("op"))){
                        String created=sent.getString("thread");
                        done.putString("created:"+req.getString("thread"),created);
                        done.putBoolean("watch:"+created,true).putString("last:"+created,"");
                    }
                    done.commit();
                }catch(IllegalStateException e){
                    if(!code.equals(prefs.getString("pair","")))return;
                    JSONObject original=new JSONObject(pending);
                    SharedPreferences.Editor keep=prefs.edit().putString("draft:"+req.getString("thread"),req.getString("text")).remove("pending");
                    if(original.has("localFiles"))keep.putString("attachments:"+req.getString("thread"),original.getJSONArray("localFiles").toString());
                    keep.putString("sendError",e.getMessage()).apply();
                    throw e;
                }
            }
            JSONObject snapshot=request(code,new JSONObject().put("op","sync").put("version",prefs.getString("version","")));
            JSONArray chats=snapshot.optJSONArray("chats");
            if(!code.equals(prefs.getString("pair","")))return;
            SharedPreferences.Editor edit=prefs.edit();
            for(int j=0;chats!=null && j<chats.length();j++){
                JSONObject c=chats.getJSONObject(j);String tid=c.getString("id"),last=c.getString("last");
                if(!prefs.getBoolean("watch:"+tid,false)||last.isEmpty())continue;
                String before=prefs.getString("last:"+tid,null);
                if(before!=null && !last.equals(before))
                    notices.notify(tid,2,notice(tid,c.getString("title"),c.getString("preview")));
                edit.putString("last:"+tid,last);
            }
            if(chats!=null)edit.putString("projects",snapshot.optJSONArray("projects")==null?"[]":snapshot.getJSONArray("projects").toString()).putString("chats",chats.toString()).putString("version",snapshot.getString("version"));
            edit.putString("status","已连接").putLong("onlineAt",System.currentTimeMillis()).apply();
            if(android.os.SystemClock.elapsedRealtime()>=nextQuota){
                nextQuota=android.os.SystemClock.elapsedRealtime()+60000;
                try{
                    JSONObject quota=request(code,new JSONObject().put("op","quota"));
                    if(code.equals(prefs.getString("pair","")))prefs.edit().putString("quota",quota.toString()).putBoolean("quotaError",false).apply();
                }catch(Exception error){
                    if(code.equals(prefs.getString("pair","")))prefs.edit().putBoolean("quotaError",true).apply();
                }
            }
        }catch(Exception e){
            if(code.equals(prefs.getString("pair","")))prefs.edit().putString("status","连接提示 · "+e.getLocalizedMessage()).apply();
        }
        sendBroadcast(new Intent(STATE).setPackage(getPackageName()));
    }
    public IBinder onBind(Intent i){return null;}
    public void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
