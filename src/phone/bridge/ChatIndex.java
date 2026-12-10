package phone.bridge;

import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

final class ChatIndex {
    final Main h;
    SwipeChatRow openRow;
    final LinearLayout content;
    ChatIndex(Main h){this.h=h;
        LinearLayout heading=h.row(h.page);
        if(h.projects && !h.project.isEmpty())h.action(heading,"‹","返回项目",v->{h.project="";h.draw();});
        String name=!h.projects?"聊天":h.project.isEmpty()?"项目":h.projectName(h.project);
        TextView title=h.label(heading,name,32);h.bold(title);h.grow(title);h.single(title);
        TextView add=h.action(heading,"＋","新建聊天",v->h.newChat());
        add.setBackground(h.shape(Main.GREEN,13));add.setTextColor(-1);
        add.setLayoutParams(new LinearLayout.LayoutParams(h.dp(42),h.dp(42)));
        heading.setPadding(0,0,0,h.dp(12));
        h.scroll=new ScrollView(h);h.scroll.setVerticalScrollBarEnabled(false);h.page.addView(h.scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout body=new LinearLayout(h);body.setOrientation(1);h.scroll.addView(body);
        if(!h.projects){h.quota=new QuotaView(h,false);body.addView(h.quota);}
        content=new LinearLayout(h);content.setOrientation(1);body.addView(content);
        h.line(h.page);LinearLayout nav=h.row(h.page);navigation(nav,false);navigation(nav,true);
    }
    void navigation(LinearLayout nav,boolean project){
        boolean active=h.projects==project;LinearLayout item=new LinearLayout(h);
        item.setOrientation(1);item.setGravity(Gravity.CENTER);
        nav.addView(item,new LinearLayout.LayoutParams(0,h.dp(56),1));int color=active?Main.GREEN:Main.MUTED;
        item.addView(new Symbol(h,project?"folder":"chat",color),h.dp(25),h.dp(25));
        TextView label=h.label(item,project?"项目":"聊天",12);label.setGravity(Gravity.CENTER);label.setTextColor(color);if(active)h.bold(label);
        View marker=new View(h);marker.setBackground(h.shape(active?color:0,2));
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(h.dp(32),h.dp(2));size.topMargin=h.dp(2);item.addView(marker,size);
        item.setOnClickListener(v->{if(active && h.project.isEmpty())return;h.projects=project;h.project="";h.draw();});
    }
    void section(String name){TextView title=h.label(content,name,18);h.bold(title);title.setPadding(0,h.dp(19),0,h.dp(9));}
    void render(JSONArray all){
        openRow=null;content.removeAllViews();
        if(h.projects && h.project.isEmpty()){
            JSONArray projects=h.projectsData(); Map<String,Integer> counts=new HashMap<>();
            for(int i=0;i<all.length();i++){
                String id=all.optJSONObject(i).optString("project");counts.put(id,counts.getOrDefault(id,0)+1);
            }
            for(int i=0;i<projects.length();i++){
                JSONObject p=projects.optJSONObject(i);String id=p.optString("id"),name=p.optString("name");
                LinearLayout card=h.row(content);card.setBackground(h.surface(0xfffcfbf8,16));h.pad(card,13);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);size.bottomMargin=h.dp(9);card.setLayoutParams(size);
                int[] colors={0xffe5eddd,0xfff3ead9,0xffeee1e1,0xffe9e2ef};
                FrameLayout tile=new FrameLayout(h);tile.setBackground(h.shape(colors[i%4],12));card.addView(tile,h.dp(46),h.dp(46));
                tile.addView(new Symbol(h,"folder",Main.GREEN),new FrameLayout.LayoutParams(h.dp(26),h.dp(26),Gravity.CENTER));
                LinearLayout words=words(card);TextView title=h.label(words,name,17);h.bold(title);
                h.label(words,counts.getOrDefault(id,0)+" 个聊天",13).setTextColor(Main.MUTED);
                h.label(card,"›",24).setTextColor(Main.MUTED);
                card.setOnClickListener(v->{h.project=id;h.draw();});
            }
            if(projects.length()==0)h.label(content,"暂无项目",15);return;
        }
        ArrayList<JSONObject> rows=new ArrayList<>(),pins=new ArrayList<>();
        for(int i=0;i<all.length();i++){
            JSONObject c=all.optJSONObject(i);
            if(h.projects && !h.project.equals(c.optString("project")))continue;
            rows.add(c);if(c.optBoolean("pinned"))pins.add(c);
        }
        if(!h.projects && !pins.isEmpty()){
            section("置顶");HorizontalScrollView strip=new HorizontalScrollView(h);strip.setHorizontalScrollBarEnabled(false);
            content.addView(strip);LinearLayout cards=new LinearLayout(h);strip.addView(cards);
            for(JSONObject c:pins){
                LinearLayout tile=new LinearLayout(h);tile.setOrientation(1);tile.setBackground(h.shape(0xffe9eddf,13));h.pad(tile,10);
                LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(h.dp(153),-2);size.rightMargin=h.dp(8);cards.addView(tile,size);
                LinearLayout icons=h.row(tile);icons.addView(new Topic(h,c.optString("title")),h.dp(25),h.dp(25));
                View gap=new View(h);icons.addView(gap,new LinearLayout.LayoutParams(0,1,1));
                TextView more=h.label(icons,"⋯",19);more.setGravity(Gravity.CENTER);
                more.setContentDescription("聊天操作："+c.optString("title"));more.setOnClickListener(v->menu(c));
                more.setLayoutParams(new LinearLayout.LayoutParams(h.dp(40),h.dp(32)));
                TextView title=h.label(tile,c.optString("title"),15);h.single(title);h.bold(title);title.setPadding(0,h.dp(4),0,0);
                tile.setOnClickListener(v->open(c));tile.setOnLongClickListener(v->{menu(c);return true;});
            }
        }
        section("全部聊天 · 最近回复");
        Collections.sort(rows,(x,y)->{
            int cmp=Long.compare(y.optLong("replied"),x.optLong("replied"));
            return cmp!=0?cmp:Long.compare(y.optLong("updated"),x.optLong("updated"));
        });
        for(JSONObject c:rows){
            SwipeChatRow swipe=new SwipeChatRow(this,c);content.addView(swipe,-1,-2);
            LinearLayout item=swipe.front;item.setPadding(0,h.dp(12),0,h.dp(12));String name=c.optString("title");
            item.addView(new Topic(h,name),h.dp(42),h.dp(42));LinearLayout words=words(item);
            LinearLayout first=h.row(words);TextView title=h.label(first,name,16);h.grow(title);h.bold(title);h.single(title);
            long when=c.optLong("replied");
            if(when>0){
                String fmt=android.text.format.DateUtils.isToday(when)?"HH:mm":"M月d日";
                TextView date=h.label(first,"  "+android.text.format.DateFormat.format(fmt,when),12);date.setTextColor(Main.MUTED);
            }
            TextView preview=h.label(words,c.optString("preview").isEmpty()?"等待首条回复":c.optString("preview").replace('\n',' '),14);
            h.single(preview);preview.setTextColor(Main.MUTED);preview.setPadding(0,h.dp(3),0,0);
            h.line(content);
        }
        if(rows.isEmpty())h.label(content,"暂无聊天，点右上角 ＋ 开始",15).setTextColor(Main.MUTED);
    }
    LinearLayout words(LinearLayout parent){
        LinearLayout col=new LinearLayout(h);col.setOrientation(1);parent.addView(col);h.grow(col);col.setPadding(h.dp(12),0,0,0);return col;
    }
    void touchRow(SwipeChatRow row){if(openRow!=null && openRow!=row)openRow.settle(false);}
    void menu(JSONObject c){
        touchRow(null);
        new android.app.AlertDialog.Builder(h).setTitle(c.optString("title"))
            .setItems(new String[]{c.optBoolean("pinned")?"取消置顶":"置顶","永久删除"},(d,n)->{
                if(n==0)h.pinChat(c);else h.confirmDelete(c);
            }).show();
    }
    void open(JSONObject c){h.tid=c.optString("id");h.draw();}
}
