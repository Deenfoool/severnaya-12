package bdengine;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import static org.lwjgl.glfw.GLFW.*;
import static java.lang.Math.*;

/** Paper inspection. The cursor follows the pen until the player steps back. */
final class RecorderView {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM   HH:mm");
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm");
    private static final int[] SPANS={60,360,1440};
    private final int channel;
    private final RecorderLog log;
    private final Vec3 position;
    private final LocalDateTime origin;
    private int fixed=-1,zoom=1;
    private String message="";
    private long until;

    RecorderView(Expedition game,Machinery.Drive d){
        channel=d.channel();log=game.scene.weather.log;
        origin=game.startDate.atTime(3,16);
        position=new Vec3(d.basis.m30(),d.basis.m31(),d.basis.m32());
    }
    private int cursor(){return fixed<0?log.last:max(log.first,fixed);}
    void step(int minutes){
        fixed=max(log.first,cursor()+minutes);
        if(fixed>=log.last)fixed=-1;
    }
    void zoom(int by){zoom=max(0,min(2,zoom-by));}
    void key(Expedition game,int key){
        switch(key){
            case GLFW_KEY_ESCAPE,GLFW_KEY_E -> game.recorder=null;
            case GLFW_KEY_LEFT -> step(-1);
            case GLFW_KEY_RIGHT -> step(1);
            case GLFW_KEY_UP -> zoom(1);
            case GLFW_KEY_DOWN -> zoom(-1);
            case GLFW_KEY_PAGE_UP -> step(-SPANS[zoom]);
            case GLFW_KEY_PAGE_DOWN -> step(SPANS[zoom]);
            case GLFW_KEY_HOME -> fixed=log.first;
            case GLFW_KEY_END -> fixed=-1;
            case GLFW_KEY_B -> {
                if(game.bHeld)return;
                game.bHeld=true;
                message=write(game);until=System.nanoTime()+2_000_000_000L;
            }
        }
    }
    private String write(Expedition game){
        if(!game.inventory.containsKey(game.scene.boardId))return "Нужен полевой планшет";
        int t=cursor();
        double v=log.get(channel,t);
        if(!Double.isFinite(v))return "На ленте нет записи";
        String id=channel==0?"obs_039":"obs_079";
        var reading=new FieldBook.Reading(id,id,RecorderLog.TITLE[channel],RecorderLog.UNIT[channel],1,v,position);
        if(!game.scene.field.record(reading,origin.plusMinutes(t)))return "Этот замер уже записан";
        game.save();
        return "Замер внесён в планшет";
    }
    void draw(Expedition game,GuiGraphics g){
        var font=Minecraft.getInstance().font;
        int w=game.width,h=game.height,margin=max(7,(w-520)/2),top=max(6,(h-290)/2);
        int l=margin+37,r=w-margin-16,a=top+36,b=h-top-52;
        int ink=channel==0?0xff852e23:0xff1d4663,text=0xff392f24;
        int t=cursor(),span=SPANS[zoom],end=min(log.last,t+span/2),start=end-span;
        double v=log.get(channel,t);
        String value=Double.isFinite(v)?String.format(Locale.ROOT,"%.1f %s",v,RecorderLog.UNIT[channel]).replace('.',','):"Нет записи";
        g.fill(0,0,w,h,0xa0081017);
        g.fill(margin,top,w-margin,h-top,0xffe6d9bb);
        g.drawString(font,RecorderLog.TITLE[channel].toUpperCase(Locale.ROOT),margin+10,top+9,ink,false);
        String head=DATE.format(origin.plusMinutes(t))+"   "+value;
        g.drawString(font,head,r-font.width(head),top+9,text,false);
        String status=System.nanoTime()<until?message:log.lifted[channel]?"Перо поднято":fixed<0?"Идёт запись":"Архив";
        g.drawString(font,status,margin+10,top+21,ink,false);
        int lo=RecorderLog.LOW[channel],hi=RecorderLog.HIGH[channel];
        for(int i=lo;i<=hi;i++){
            int y=b-(b-a)*(i-lo)/(hi-lo);
            g.fill(l,y,r+1,y+1,i%5==0?0xffb8997f:0xffd9c6a9);
            if(i%5==0&&((b-a)*5/(hi-lo)>=10||i==lo||i==hi))
                g.drawString(font,""+i,margin+6,y-4,text,false);
        }
        for(int i=0;i<=24;i++){
            int x=l+(r-l)*i/24;
            g.fill(x,a,x+1,b+1,i%6==0?0xffb8997f:0xffd9c6a9);
            if(i%6==0)g.drawString(font,TIME.format(origin.plusMinutes(start+span*i/24)),x-14,b+5,text,false);
        }
        int prevX=-1,prevY=0;
        for(int j=max(start,log.first);j<=end;j++){
            double q=log.get(channel,j);
            if(!Double.isFinite(q)){prevX=-1;continue;}
            int x=l+(r-l)*(j-start)/span,y=b-(int)round((b-a)*RecorderLog.scale(channel,q));
            if(prevX<0){prevX=x;prevY=y;}
            g.fill(prevX,prevY,x+1,prevY+1,ink);
            if(prevY!=y)g.fill(x,min(y,prevY),x+1,max(y,prevY)+1,ink);
            prevX=x;prevY=y;
        }
        int x=l+(r-l)*(t-start)/span;
        g.fill(x,a,x+1,b+1,0x90412b1c);
        if(Double.isFinite(v)){
            int y=b-(int)round((b-a)*RecorderLog.scale(channel,v));
            g.fill(x-2,y-2,x+3,y+3,ink);
        }
        g.drawString(font,"← →  Минута    PgUp / PgDn  Лист    End  Сейчас",margin+9,b+19,text,false);
        g.drawString(font,"Колесо  Масштаб    B  Записать    Esc  Закрыть",margin+9,b+32,text,false);
    }
}
