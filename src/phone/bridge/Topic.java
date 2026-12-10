package phone.bridge;

import android.view.View;
import android.graphics.*;

final class Topic extends View {
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final int kind;
    Topic(Main host,String title){
        super(host);
        if(title.matches(".*(裤|牛仔).*"))kind=1;
        else if(title.matches(".*(衣|打样|服装|选品).*"))kind=2;
        else if(title.matches(".*(游戏|关卡|手游).*"))kind=3;
        else if(title.matches(".*(库存|货件|补货|发货).*"))kind=4;
        else kind=0;
        int[] backgrounds={0xffe8ede9,0xffe4eff5,0xffe4f1eb,0xfff1e9f2,0xfff6ecdd};
        int[] inks={0xff618478,0xff5284a0,0xff4c9b81,0xff9875aa,0xffb08749};
        setBackground(host.shape(backgrounds[kind],10));pen.setColor(inks[kind]);pen.setStrokeWidth(1.5f);
        pen.setStyle(Paint.Style.STROKE);pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
    }
    void path(Canvas c,float... p){
        Path line=new Path();line.moveTo(p[0],p[1]);for(int i=2;i<p.length;i+=2)line.lineTo(p[i],p[i+1]);c.drawPath(line,pen);
    }
    protected void onDraw(Canvas c){
        c.save();c.scale(getWidth()/36f,getHeight()/36f);
        switch(kind){
        case 1:path(c,10,7,26,7,29,29,21,29,18,16,16,29,7,29,10,7);path(c,10,10,26,10);path(c,19,11,19,14);break;
        case 2:c.drawArc(15,7,21,13,180,250,false,pen);path(c,19,13,18,15,5,24,5,26,31,26,31,24,18,15);break;
        case 3:path(c,14,6,22,6);path(c,15,6,15,14,8,27,9,29,27,29,28,27,21,14,21,6);path(c,13,21,23,21);break;
        case 4:path(c,6,12,18,6,30,12,30,25,18,31,6,25,6,12,18,18,30,12);path(c,18,18,18,31);break;
        default:c.drawRoundRect(6,8,30,25,4,4,pen);path(c,11,25,11,29,17,25);path(c,12,14,24,14);path(c,12,19,20,19);
        }
        c.restore();
    }
}
