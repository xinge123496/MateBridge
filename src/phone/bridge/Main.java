package phone.bridge;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

public class Main extends Activity {
    SharedPreferences prefs;
    LinearLayout page;
    ChatIndex index;
    boolean wasListed;
    QuotaView quota;
    TextView projectChip;
    TextView status;
    LinearLayout history;
    Documents documents;
    Pictures pictures;
    static final int PAPER=0xfffaf9f6, INK=0xff202925, GREEN=0xff20734a, MUTED=0xff69736d;
    android.graphics.drawable.GradientDrawable shape(int color,int radius){
        android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    void bold(TextView v){v.setTypeface(android.graphics.Typeface.DEFAULT,1);}
    void grow(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));}
    void line(LinearLayout parent){View v=new View(this);v.setBackgroundColor(0xffdedfd9);parent.addView(v,-1,dp(1));}
    TextView action(LinearLayout parent,String glyph,String description,View.OnClickListener click){
        TextView v=label(parent,glyph,23);v.setGravity(17);v.setContentDescription(description);v.setOnClickListener(click);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(46),dp(46)));return v;
    }
    LinearLayout row(LinearLayout parent){
        LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);parent.addView(r);return r;
    }
    android.graphics.drawable.GradientDrawable surface(int color,int radius){
        android.graphics.drawable.GradientDrawable d=shape(color,radius);d.setStroke(dp(1),0xffe2e1d9);return d;
    }
    void single(TextView v){v.setSingleLine();v.setEllipsize(android.text.TextUtils.TruncateAt.END);}
    boolean drafting(){return tid.startsWith("draft:");}
    JSONArray projectsData(){
        try{return new JSONArray(prefs.getString("projects","[]"));}catch(JSONException e){return new JSONArray();}
    }
    String projectName(String id){
        if(id.isEmpty())return "不归入项目";
        JSONArray data=projectsData();
        for(int i=0;i<data.length();i++){JSONObject row=data.optJSONObject(i);if(id.equals(row.optString("id")))return row.optString("name");}
        return "项目已移除";
    }
    String selectedProject(){return prefs.getString("projectFor:"+tid,tid.startsWith("draft:")?tid.substring(6):"");}
    void showSelectedProject(){if(projectChip!=null)projectChip.setText("项目  ·  "+projectName(selectedProject())+"   ▾");}
    void newChat(){
        if(prefs.contains("pending")){toast("请等待上一条消息发送完成");return;}
        String origin=projects?project:"";
        tid="draft:"+origin;
        prefs.edit().remove("created:"+tid).apply();
        draw();new ProjectSheet(this);
    }
    ScrollView scroll;
    EditText input;
    Button older;
    String tid="", cursor="", rendered="";
    boolean projects, loading, visible;
    String project="",activity="",pickerThread="",lastFiles="";
    LinearLayout tray;
    int generation;
    final ExecutorService network=Executors.newSingleThreadExecutor();
    final LinkedHashMap<String,JSONObject> messages=new LinkedHashMap<>();
    final BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){refresh();}};
    int dp(int x){return Math.round(getResources().getDisplayMetrics().density*x);}
    void pad(View v,int x){v.setPadding(dp(x),dp(x),dp(x),dp(x));}
    TextView label(LinearLayout parent,String text,int size){
        TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(INK);parent.addView(t);return t;
    }
    Button button(LinearLayout parent,String text,View.OnClickListener action){
        Button b=new Button(this);b.setText(text);b.setOnClickListener(action);parent.addView(b);return b;
    }
    void jump(Intent i){
        if(i.getData()!=null && "chat".equals(i.getData().getScheme())){
            String id=i.getData().getSchemeSpecificPart();
            try{tid=UUID.fromString(id).toString();}catch(Exception ignored){}
        }
    }
    public void onCreate(Bundle b){
        super.onCreate(b);documents=new Documents(this);pictures=new Pictures(this);getWindow().setStatusBarColor(PAPER);getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);prefs=getSharedPreferences("bridge",0);if(b!=null){tid=b.getString("thread","");projects=b.getBoolean("projects");project=b.getString("project","");}
        else jump(getIntent());draw();
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);
    }
    public void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("thread",tid);b.putBoolean("projects",projects);b.putString("project",project);
    }
    public void onNewIntent(Intent i){super.onNewIntent(i);saveDraft();jump(i);draw();}
    public void onStart(){
        super.onStart();visible=true;
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,new IntentFilter(Sync.STATE),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,new IntentFilter(Sync.STATE));
        refresh();
    }
    void saveDraft(){if(input!=null)prefs.edit().putString("draft:"+tid,input.getText().toString()).apply();}
    public void onStop(){visible=false;saveDraft();unregisterReceiver(receiver);super.onStop();}
    public void onDestroy(){documents.worker.shutdownNow();pictures.close();network.shutdownNow();super.onDestroy();}
    void scan(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA},1);
        else startActivityForResult(new Intent(this,Scan.class),3);
    }
    public void onRequestPermissionsResult(int r,String[] p,int[] results){
        super.onRequestPermissionsResult(r,p,results);
        if(r==1 && results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED)scan();
    }
    public void onActivityResult(int r,int result,Intent data){
        super.onActivityResult(r,result,data);
        if(r==5){documents.saved(result==RESULT_OK && data!=null?data.getData():null);return;}
        if(r==4 && result==RESULT_OK && data!=null && !tid.isEmpty() && tid.equals(prefs.getString("pickerThread",""))){
            JSONArray files=Attachments.draft(prefs,tid);
            try{
                if(data.getClipData()!=null){ClipData clips=data.getClipData();for(int i=0;i<clips.getItemCount();i++)files.put(Attachments.describe(this,clips.getItemAt(i).getUri()));}
                else if(data.getData()!=null)files.put(Attachments.describe(this,data.getData()));
                prefs.edit().putString("attachments:"+tid,files.toString()).apply();showFiles();
            }catch(Exception e){toast("无法选择附件："+e.getLocalizedMessage());}
        }
        if(r==3 && result==RESULT_OK && data!=null)pair(data.getStringExtra("code"));
    }
    void pairingMenu(){
        new AlertDialog.Builder(this).setItems(new String[]{"扫码连接","粘贴配对码"},(dialog,index)->{
            if(index==0){scan();return;}
            EditText field=new EditText(this);
            new AlertDialog.Builder(this).setTitle("粘贴 Mac 配对码").setView(field).setNegativeButton("取消",null)
                .setPositiveButton("连接",(d,w)->pair(field.getText().toString())).show();
        }).show();
    }
    void pair(String code){
        code=code==null?"":code.trim();
        if(!Wire.valid(code)){toast("配对码无效");return;}
        String old=prefs.getString("pair","");
        SharedPreferences.Editor edit=prefs.edit();
        if(!old.endsWith(code.substring(code.indexOf('#'))))edit.clear();
        edit.putString("pair",code).putBoolean("v2",true).commit();tid="";draw();kick();
    }
    void kick(){startForegroundService(new Intent(this,Sync.class).setAction("refresh"));}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void draw(){
        generation++;wasListed=false;index=null;quota=null;projectChip=null;activity="";lastFiles="";tray=null;loading=false;cursor="";messages.clear();history=null;input=null;rendered="";
        page=new LinearLayout(this);page.setOrientation(1);page.setPadding(dp(16),dp(8),dp(16),dp(8));page.setBackgroundColor(PAPER);setContentView(page);
        if(!prefs.getBoolean("v2",false)){
            label(page,"连接你的 Mac",26);label(page,"在 Mac 配对页面打开二维码，连接置顶和全部聊天。",16);
            button(page,"扫码连接",v->scan());button(page,"其他连接方式",v->pairingMenu());status=null;return;
        }
        LinearLayout bar=row(page);
        if(tid.isEmpty()){
            status=label(bar,"",14);grow(status);status.setTextColor(GREEN);
            action(bar,"⚙","连接设置",v->pairingMenu());
            index=new ChatIndex(this);
        }else{
            action(bar,"‹","返回",v->home());
            TextView title=label(bar,drafting()?"新建聊天":find(tid).optString("title","聊天"),19);
            grow(title);bold(title);title.setGravity(17);single(title);
            if(drafting()){
                status=label(page,"",13);status.setTextColor(MUTED);
                projectChip=label(page,"",16);projectChip.setBackground(surface(0xffeaf0e3,14));pad(projectChip,12);showSelectedProject();
                projectChip.setOnClickListener(v->new ProjectSheet(this));
            }else{
                Symbol bell=new Symbol(this,"bell",GREEN);bar.addView(bell,dp(44),dp(44));pad(bell,9);
                bell.setContentDescription("新回复通知");bell.setAlpha(prefs.getBoolean("watch:"+tid,false)?1f:0.45f);
                bell.setOnClickListener(v->{
                    boolean enabled=!prefs.getBoolean("watch:"+tid,false);
                    prefs.edit().putBoolean("watch:"+tid,enabled).putString("last:"+tid,find(tid).optString("last")).apply();
                    v.setAlpha(enabled?1f:0.45f);toast(enabled?"新回复通知已开启":"新回复通知已关闭");
                });
                status=label(page,"",13);status.setGravity(17);status.setPadding(0,0,0,dp(9));status.setTextColor(MUTED);
                status.setOnClickListener(v->settings());status.setContentDescription("聊天状态与模型设置");
                quota=new QuotaView(this,true);page.addView(quota);
            }
            older=button(page,"加载更早消息",v->load(true));older.setBackgroundColor(PAPER);older.setTextColor(GREEN);older.setVisibility(View.GONE);
            scroll=new ScrollView(this);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            history=new LinearLayout(this);history.setOrientation(1);scroll.addView(history);
            scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{if(y==0 && oy>0 && !cursor.isEmpty())load(true);});
            tray=new LinearLayout(this);tray.setOrientation(1);page.addView(tray);showFiles();
            LinearLayout compose=row(page);compose.setPadding(0,dp(6),0,0);
            action(compose,"＋","添加图片或文件",v->new AlertDialog.Builder(this).setItems(new String[]{"选择图片","选择文件"},(d,n)->{
                prefs.edit().putString("pickerThread",tid).apply();Attachments.pick(this,n==0);
            }).show());
            input=new EditText(this);input.setHint(drafting()?"输入第一条消息…":"回复消息…");input.setTextSize(16);input.setMaxLines(4);input.setBackground(shape(0xffedeeea,20));
            input.setPadding(dp(16),dp(9),dp(12),dp(9));input.setText(prefs.getString("draft:"+tid,""));compose.addView(input);grow(input);
            TextView send=action(compose,"↑","发送消息",v->send());send.setTextColor(-1);send.setBackground(shape(GREEN,24));
            LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(44),dp(44));sp.leftMargin=dp(8);send.setLayoutParams(sp);
            if(!drafting())try{applyPage(new JSONObject(prefs.getString("cache:"+tid,"{}")),false);}catch(Exception ignored){}
        }
        startForegroundService(new Intent(this,Sync.class));refresh();
    }
    JSONObject find(String id){
        try{
            JSONArray a=new JSONArray(prefs.getString("chats","[]"));
            for(int i=0;i<a.length();i++)if(id.equals(a.getJSONObject(i).getString("id")))return a.getJSONObject(i);
        }catch(JSONException ignored){}
        return new JSONObject();
    }
    void home(){saveDraft();tid="";draw();}
    public void onBackPressed(){if(!tid.isEmpty())home();else if(projects && !project.isEmpty()){project="";draw();}else super.onBackPressed();}
    void refresh(){
        if(status==null)return;
        if(quota!=null)quota.update();
        String state=prefs.getString("status","连接中…");
        String feedback=prefs.getString("chatActionFeedback","");
        if(!feedback.isEmpty()){prefs.edit().remove("chatActionFeedback").apply();toast(feedback);}
        String error=prefs.getString("sendError","");
        if(!error.isEmpty()){prefs.edit().remove("sendError").apply();toast(error);}
        if(tid.isEmpty()){
            boolean online=state.equals("已连接")&&System.currentTimeMillis()-prefs.getLong("onlineAt",0)<90000;
            status.setText(online?"●  Mac 已连接":state.equals("已连接")?"正在重新连接 Mac…":state);
            status.setTextColor(online?GREEN:MUTED);
            String raw=prefs.getString("chats","[]"),version=raw+prefs.getString("projects","[]");
            if(version.equals(rendered))return;
            try{index.render(new JSONArray(raw));rendered=version;}catch(JSONException e){toast("列表读取失败");}
            return;
        }
        if(drafting()){
            String created=prefs.getString("created:"+tid,"");
            if(!created.isEmpty()){
                prefs.edit().remove("created:"+tid).remove("projectFor:"+tid).remove("draft:"+tid).apply();
                tid=created;draw();return;
            }
            boolean waiting=prefs.contains("pending");
            projectChip.setEnabled(!waiting);
            input.setEnabled(!waiting);
            status.setText(waiting?"正在发送首条消息…":state.equals("已连接")?"":state);
            status.setVisibility(status.length()==0?View.GONE:View.VISIBLE);
        }else{
            JSONObject entry=find(tid);
            if(entry.has("id"))wasListed=true;
            else if(wasListed){tid="";draw();toast("聊天已从 Mac 列表移除");return;}
            String model=entry.optString("model"),effort=entry.optString("effort");
            status.setText((model.isEmpty()?"模型设置":model)+(effort.isEmpty()?"":" · "+effort)+"  ▾   "+(state.equals("已连接")?activity:state));
        }
        showFiles();
        if(input.getText().length()==0 && prefs.contains("draft:"+tid))input.setText(prefs.getString("draft:"+tid,""));
        if(!drafting() && visible && !state.startsWith("上传 "))load(false);
    }
    void load(boolean previous){
        if(loading || (previous && cursor.isEmpty()))return;
        final int scope=generation;final String thread=tid, token=cursor, code=prefs.getString("pair","");
        loading=true;
        network.execute(()->{
            try{
                JSONObject req=new JSONObject().put("op","history").put("thread",thread);
                if(previous)req.put("cursor",token);
                else req.put("version",new JSONObject(prefs.getString("cache:"+thread,"{}")).optString("version"));
                JSONObject data=Sync.request(code,req);
                runOnUiThread(()->{
                    if(scope!=generation || isDestroyed())return;
                    loading=false;
                    if(wasListed && !find(thread).has("id")){tid="";draw();return;}
                    try{
                        if(data.optBoolean("unchanged"))return;
                        if(!previous)prefs.edit().putString("cache:"+thread,data.toString()).apply();
                        applyPage(data,previous);
                    }catch(Exception e){status.setText("读取消息失败");}
                });
            }catch(Exception e){runOnUiThread(()->{if(scope==generation){loading=false;status.setText("读取提示 · "+e.getLocalizedMessage());}});}
        });
    }
    void applyPage(JSONObject data,boolean previous)throws JSONException{
        if(!previous){activity=data.optString("activity");
            String connection=prefs.getString("status","连接中…");
            if(status!=null && !tid.isEmpty())status.setText(data.optString("model")+" · "+data.optString("effort")+"  ▾   "+(connection.equals("已连接")?activity:connection));
        }
        JSONArray a=data.optJSONArray("messages");if(a==null)return;
        LinkedHashMap<String,JSONObject> pageMessages=new LinkedHashMap<>();
        for(int i=0;i<a.length();i++){
            JSONObject m=a.getJSONObject(i);
            pageMessages.put(m.getString("id"),m);
        }
        boolean wasEmpty=messages.isEmpty(), gap=!wasEmpty && !pageMessages.isEmpty() && Collections.disjoint(pageMessages.keySet(),messages.keySet());
        if(previous){pageMessages.putAll(messages);messages.clear();messages.putAll(pageMessages);}
        else{if(gap)messages.clear();messages.putAll(pageMessages);}
        if(previous || wasEmpty || gap)cursor=data.isNull("cursor")?"":data.getString("cursor");
        older.setVisibility(cursor.isEmpty()?View.GONE:View.VISIBLE);
        String text=messages.values().toString();
        if(text.equals(rendered))return;
        int height=history.getHeight(),y=scroll.getScrollY();boolean nearBottom=!scroll.canScrollVertically(1);
        rendered=text;history.removeAllViews();
        for(JSONObject m:messages.values()){
            boolean mine="你".equals(m.optString("role"));
            LinearLayout wrap=new LinearLayout(this);wrap.setOrientation(1);wrap.setGravity(mine?Gravity.RIGHT:Gravity.LEFT);
            wrap.setPadding(mine?dp(36):0,dp(12),mine?0:dp(18),dp(6));history.addView(wrap);
            if(!mine){TextView who=label(wrap,"Codex",13);bold(who);who.setTextColor(GREEN);}
            String body=m.optString("text").trim();
            if(!body.isEmpty()){TextView bubble=label(wrap,body,16);bubble.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
                bubble.setBackground(shape(mine?0xffd9ece4:0xffeeefec,14));pad(bubble,11);bubble.setLineSpacing(dp(2),1);bubble.setTextIsSelectable(true);}
            JSONArray docs=m.optJSONArray("files");
            if(docs!=null)for(int j=0;j<docs.length();j++){
                String name=docs.getString(j),thread=tid,item=m.getString("id");final int index=j;
                LinearLayout file=row(wrap);file.setBackground(surface(0xfff4f3ed,13));pad(file,10);
                String ext=name.contains(".")?name.substring(name.lastIndexOf('.')+1).toUpperCase(Locale.ROOT):"文件";
                TextView icon=label(file,ext.length()>5?"文件":ext,11);icon.setBackground(shape(0xffdcebdc,7));icon.setTextColor(GREEN);pad(icon,6);
                TextView filename=label(file,name,15);filename.setPadding(dp(8),0,dp(5),0);grow(filename);single(filename);
                TextView open=label(file,"打开",13);open.setTextColor(GREEN);bold(open);
                file.setOnClickListener(v->documents.open(thread,item,index,name,m.isNull("filePage")?null:m.optString("filePage")));
            }
            JSONArray images=m.optJSONArray("images");
            if(images!=null)for(int j=0;j<images.length();j++)pictures.add(wrap,tid,m.getString("id"),j,images.getString(j));
        }
        int scope=generation;
        scroll.post(()->{if(scope!=generation)return;if(previous)scroll.scrollTo(0,y+history.getHeight()-height);else if(wasEmpty||nearBottom)scroll.fullScroll(View.FOCUS_DOWN);});
    }
    void showFiles(){
        if(tray==null)return;
        JSONArray files=Attachments.draft(prefs,tid);if(files.toString().equals(lastFiles))return;
        lastFiles=files.toString();
        try{Attachments.show(this,tray,files);}catch(Exception e){toast("无法显示附件");}
    }
    void pinChat(JSONObject c){
        String id=c.optString("id");
        if(!find(id).has("id")){toast("聊天已从列表移除");return;}
        startForegroundService(new Intent(this,Sync.class).setAction("setPinned")
            .putExtra("thread",id).putExtra("pinned",!c.optBoolean("pinned")));
    }
    void confirmDelete(JSONObject c){
        String id=c.optString("id"),title=c.optString("title"),pair=prefs.getString("pair","");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("永久删除聊天？")
            .setMessage("将从 Mac 和手机永久删除「"+title+"」的聊天记录。删除后无法恢复。")
            .setNegativeButton("取消",null).setPositiveButton("永久删除",(d,n)->{
                if(!pair.equals(prefs.getString("pair","")) || !title.equals(find(id).optString("title"))){
                    toast("聊天信息已改变，请重新选择");return;
                }
                startForegroundService(new Intent(this,Sync.class).setAction("deleteChat")
                    .putExtra("thread",id).putExtra("confirmed",true).putExtra("expectedTitle",title));
            }).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xffa63535);
    }
    void settings(){
        final String thread=tid,code=prefs.getString("pair","");int scope=generation;
        network.execute(()->{try{
            JSONArray models=Sync.request(code,new JSONObject().put("op","models").put("thread",thread)).getJSONArray("models");
            String[] names=new String[models.length()];for(int i=0;i<names.length;i++)names[i]=models.getJSONObject(i).getString("name");
            runOnUiThread(()->{if(scope==generation)new AlertDialog.Builder(this).setTitle("选择模型").setItems(names,(d,n)->{
                try{chooseEffort(thread,models.getJSONObject(n));}catch(Exception e){toast("读取模型选项失败");}
            }).show();});
        }catch(Exception e){runOnUiThread(()->toast(e.getLocalizedMessage()));}});
    }
    void chooseEffort(String thread,JSONObject model)throws JSONException{
        JSONArray choices=model.getJSONArray("efforts");ArrayList<String> supported=new ArrayList<>();
        for(int i=0;i<choices.length();i++)supported.add(choices.getString(i));
        ArrayList<String> options=new ArrayList<>();
        for(String level:new String[]{"low","medium",supported.contains("xhigh")?"xhigh":"high"})if(supported.contains(level))options.add(level);
        if(options.isEmpty())options.addAll(supported);
        String[] efforts=options.toArray(new String[0]);String[] labels=new String[efforts.length];
        for(int i=0;i<labels.length;i++)labels[i]=efforts[i].equals("low")?"轻度":efforts[i].equals("medium")?"标准":efforts[i].equals("xhigh")?"极高":efforts[i];
        new AlertDialog.Builder(this).setTitle("思考强度").setItems(labels,(d,n)->{
            JSONArray choicesTier=model.optJSONArray("tiers");String[] tiers=new String[choicesTier.length()];
            for(int i=0;i<tiers.length;i++)tiers[i]=choicesTier.optString(i).equals("default")?"标准":choicesTier.optString(i).equals("priority")?"快速":choicesTier.optString(i);
            new AlertDialog.Builder(this).setTitle("选择速率").setItems(tiers,(dialog,t)->applySettings(thread,model.optString("id"),efforts[n],choicesTier.optString(t))).show();
        }).show();
    }
    void applySettings(String thread,String model,String effort,String tier){
        final String code=prefs.getString("pair","");status.setText("正在等待 Mac 确认…");
        network.execute(()->{try{
            JSONObject answer=Sync.request(code,new JSONObject().put("op","configure").put("thread",thread).put("model",model).put("effort",effort).put("tier",tier));
            runOnUiThread(()->{toast("Mac 已确认："+answer.optString("model")+" · "+effort+" · "+(tier.equals("priority")?"快速":"标准"));kick();});
        }catch(Exception e){runOnUiThread(()->toast(e.getLocalizedMessage()));}});
    }
    void send(){
        JSONArray files=Attachments.draft(prefs,tid);String text=input.getText().toString().trim();if(text.isEmpty() && files.length()==0)return;
        if(text.length()>8000||prefs.contains("pending")){toast("请检查消息长度，或等待上一条发送完成");return;}
        try{
            JSONObject req=new JSONObject().put("op",drafting()?"create":"send").put("thread",tid).put("text",text).put("id",UUID.randomUUID().toString());
            if(drafting())req.put("project",selectedProject());
            if(files.length()>0)req.put("localFiles",files);
            prefs.edit().putString("pending",req.toString()).remove("draft:"+tid).remove("attachments:"+tid).commit();showFiles();input.setText("");status.setText("正在发送…");if(drafting()){input.setEnabled(false);projectChip.setEnabled(false);}kick();
        }catch(JSONException e){toast("发送失败");}
    }
}
