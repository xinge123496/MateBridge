package phone.bridge;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;

final class ProjectSheet {
    final Main host;
    final Dialog dialog;
    final LinearLayout panel, choices;
    final JSONArray projects;
    String selected;
    ProjectSheet(Main host){
        this.host=host;selected=host.selectedProject();projects=host.projectsData();
        dialog=new Dialog(host);panel=new LinearLayout(host);panel.setOrientation(1);host.pad(panel,18);
        panel.setBackground(host.shape(Main.PAPER,22));
        View handle=new View(host);handle.setBackground(host.shape(0xffcecec7,3));
        LinearLayout.LayoutParams handleSize=new LinearLayout.LayoutParams(host.dp(38),host.dp(4));handleSize.gravity=Gravity.CENTER;
        panel.addView(handle,handleSize);
        LinearLayout heading=host.row(panel);TextView title=host.label(heading,"选择项目",23);host.bold(title);host.grow(title);
        host.action(heading,"×","关闭",v->dialog.dismiss());
        ScrollView scroll=new ScrollView(host);choices=new LinearLayout(host);choices.setOrientation(1);scroll.addView(choices);
        int cap=(int)(host.getResources().getDisplayMetrics().heightPixels*.48);
        panel.addView(scroll,-1,Math.min(cap,host.dp(55)*(projects.length()+1)));
        TextView ok=host.label(panel,"确定",16);ok.setTextColor(Color.WHITE);host.bold(ok);ok.setGravity(17);
        ok.setBackground(host.shape(Main.GREEN,14));LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,host.dp(46));
        size.topMargin=host.dp(14);ok.setLayoutParams(size);ok.setOnClickListener(v->{
            host.prefs.edit().putString("projectFor:"+host.tid,selected).apply();
            host.showSelectedProject();dialog.dismiss();
        });
        dialog.setContentView(panel);Window win=dialog.getWindow();win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        win.setGravity(Gravity.BOTTOM);win.setLayout(-1,-2);
        rows();dialog.show();
    }
    void rows(){
        choices.removeAllViews(); choice("","不归入项目");
        for(int i=0;i<projects.length();i++){
            JSONObject p=projects.optJSONObject(i);choice(p.optString("id"),p.optString("name"));
        }
    }
    void choice(String id,String name){
        boolean checked=selected.equals(id); LinearLayout r=host.row(choices);
        r.setLayoutParams(new LinearLayout.LayoutParams(-1,host.dp(55)));r.setPadding(host.dp(12),0,host.dp(12),0);
        if(checked)r.setBackground(host.shape(0xffe7efdf,12));
        r.addView(new Symbol(host,id.isEmpty()?"chat":"folder",Main.GREEN),host.dp(24),host.dp(24));
        TextView text=host.label(r,name,16);text.setPadding(host.dp(12),0,0,0);host.grow(text);
        TextView mark=host.label(r,checked?"●":"○",19);mark.setTextColor(checked?Main.GREEN:Main.MUTED);
        r.setOnClickListener(v->{selected=id;rows();});
    }
}
