package phone.bridge;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import org.json.*;

final class QuotaView extends LinearLayout {
    final Main host;
    final boolean compact;
    String last="";
    final Runnable tick=new Runnable(){
        public void run(){
            if(!isAttachedToWindow() || getWindowVisibility()!=View.VISIBLE)return;
            update();postDelayed(this,10000);
        }
    };
    protected void onAttachedToWindow(){super.onAttachedToWindow();removeCallbacks(tick);post(tick);}
    protected void onDetachedFromWindow(){removeCallbacks(tick);super.onDetachedFromWindow();}
    protected void onWindowVisibilityChanged(int visibility){
        super.onWindowVisibilityChanged(visibility);
        if(tick!=null){removeCallbacks(tick);if(visibility==View.VISIBLE && isAttachedToWindow())post(tick);}
    }
    QuotaView(Main host, boolean compact) {
        super(host); this.host=host; this.compact=compact;
        setOrientation(VERTICAL); setBackground(host.surface(0xfffcfbf8,16));
        setPadding(host.dp(14),host.dp(compact?7:12),host.dp(14),host.dp(compact?7:12));
        setOnClickListener(v->details()); update();
    }
    static String period(JSONObject w) {
        int m=w.optInt("minutes",0);
        String p=m==10080?"每周额度":m>0&&m%1440==0?m/1440+" 天额度":m>0&&m%60==0?m/60+" 小时额度":m>0?m+" 分钟额度":"账号额度";
        return w.optString("bucket").isEmpty()?p:w.optString("bucket")+" · "+p;
    }
    static String remainder(JSONObject w) {
        return w.isNull("remaining")?"余量未知":"余 "+w.optInt("remaining")+"%";
    }
    static String countdown(JSONObject w,long now) {
        if(w.isNull("reset"))return "重置时间未知";
        long secs=w.optLong("reset")-now;
        if(secs<=0)return "已到重置时间，待同步";
        long m=(secs+59)/60, h=m/60;
        String time=m>=1440?(m/1440)+"天"+(h%24>0?h%24+"小时":""):
                h>0?h+"小时"+(m%60>0?m%60+"分":""):m+"分钟";
        return time+"后重置";
    }
    JSONObject snapshot(){
        try{return new JSONObject(host.prefs.getString("quota","{}"));}catch(JSONException e){return new JSONObject();}
    }
    String syncTime(JSONObject data){
        long at=data.optLong("asOf");
        return at<=0?"尚未同步额度":"上次同步 "+android.text.format.DateFormat.format("M月d日 HH:mm",at*1000L);
    }
    void update(){
        JSONObject data=snapshot(); long now=System.currentTimeMillis()/1000L;
        boolean stale=host.prefs.getBoolean("quotaError",false)||!host.prefs.getString("status","").equals("已连接")||now-data.optLong("asOf")>180;
        JSONArray ws=data.optJSONArray("windows");
        StringBuilder visible=new StringBuilder(data.toString()).append(stale);
        for(int i=0;ws!=null && i<ws.length();i++)visible.append(countdown(ws.optJSONObject(i),now));
        String key=visible.toString();
        if(key.equals(last))return;
        last=key; removeAllViews();
        if(!compact){TextView h=host.label(this,"账号额度",17);host.bold(h);}
        if(ws==null||ws.length()==0){
            muted(this,ws==null?"额度尚未同步":"账号暂未提供额度周期");
        }else if(compact){
            JSONObject w=ws.optJSONObject(0);
            TextView v=host.label(this,period(w)+"  ·  "+remainder(w)+"  ·  "+countdown(w,now)+"   ›",13);
            v.setTextColor(Main.GREEN);host.bold(v);
        }else{
            for(int i=0;i<ws.length();i++){
                JSONObject w=ws.optJSONObject(i);LinearLayout r=host.row(this);
                r.setPadding(0,host.dp(8),0,host.dp(3));TextView name=host.label(r,period(w),14);host.grow(name);
                TextView amount=host.label(r,remainder(w),14);host.bold(amount);amount.setTextColor(Main.GREEN);
                if(!w.isNull("remaining")){
                    android.widget.ProgressBar bar=new android.widget.ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(100);bar.setProgress(w.optInt("remaining"));
                    bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff38815a));
                    bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffdae3d4));
                    addView(bar,-1,host.dp(7));
                }
                muted(this,countdown(w,now));
            }
        }
        if(stale && data.has("asOf"))muted(this,syncTime(data)+" · 缓存");
    }
    void muted(LinearLayout p,String text){TextView t=host.label(p,text,12);t.setTextColor(Main.MUTED);}
    void details(){
        JSONObject data=snapshot();JSONArray ws=data.optJSONArray("windows");StringBuilder body=new StringBuilder();
        long now=System.currentTimeMillis()/1000;
        if(ws!=null)for(int i=0;i<ws.length();i++){
            JSONObject w=ws.optJSONObject(i);body.append(period(w)).append("　").append(remainder(w)).append("\n").append(countdown(w,now));
            if(!w.isNull("reset"))body.append("　").append(android.text.format.DateFormat.format("M月d日 HH:mm",w.optLong("reset")*1000L));
            body.append("\n\n");
        }
        if(body.length()==0)body.append("暂无可显示的额度周期。\n\n");
        new AlertDialog.Builder(host).setTitle("账号额度").setMessage(body.append(syncTime(data)).toString()).setPositiveButton("关闭",null).show();
    }
}
