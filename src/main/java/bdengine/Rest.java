package bdengine;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.*;
import org.joml.Matrix4f;
import java.time.*;

final class Rest {
    private Fixture focus;
    private static final LocalTime NIGHT=LocalTime.of(22,10);
    private double waiting;
    private boolean held;
    void waitKey(boolean pressed){
        held=pressed;
        if(!pressed)waiting=0;
    }
    private boolean canWait(Expedition game){
        return !leaving&&focus.action.equals("seat")&&game.gameTime().toLocalTime().isBefore(NIGHT);
    }
    private LocalTime next(Expedition game){
        int hour=game.gameTime().getHour();
        return hour<12?LocalTime.NOON:hour<18?LocalTime.of(18,0):NIGHT;
    }
    private void advanceTo(Expedition game,LocalDateTime target){
        double end=Duration.between(game.startDate.atTime(3,16),target).getSeconds();
        while(game.seconds<end){
            double step=Math.min(15,end-game.seconds);
            double previous=game.survival.body.temperature;
            game.seconds+=step;
            game.scene.weather.update(game.scene.field,game.seconds,step,game.day());
            game.scene.machinery.update(game.seconds,step,game.scene.weather);
            game.dispatchTick(step);
            game.survival.advance(game,step,bed());
            if(game.survival.body.temperature<35&&game.survival.body.temperature<=previous){
                if(bed())game.survival.body.wake();
                leaving=true;game.notice("Слишком холодно. Надо согреться");return;
            }
        }
        if(bed())game.survival.body.wake();
        game.scene.time(target.toLocalTime().toSecondOfDay());
        game.save();
    }
    private LocalDateTime wake;
    private double elapsed,blend,heading,tilt,turn,nod;
    private boolean leaving,slept;
    private Vec3 point;
    boolean active(){return focus!=null;}
    boolean bed(){return active()&&focus.action.equals("bed");}
    boolean desk(){return active()&&focus.action.equals("desk");}
    void begin(Expedition game,Fixture f){
        if(active()||game.flight)return;
        boolean late=game.day()>1&&game.gameTime().getHour()<7;
        if(f.action.equals("bed")&&!late&&game.gameTime().toLocalTime().isBefore(NIGHT)){
            game.notice("Спать можно с 22:10   ·   Сейчас "+game.gameTime().toLocalTime().withSecond(0).withNano(0));return;
        }
        var a=f.anchor;
        AABB box=null;
        for(var part:a.owner().parts)box=box==null?part.box():box.minmax(part.box());
        if(box==null)return;
        wake=game.gameTime().toLocalDate().plusDays(late?0:1).atTime(7,0);
        waitKey(false);focus=f;elapsed=blend=turn=nod=0;leaving=slept=false;
        var center=box.getCenter();
        var dir=LevelData.transform(a.parent(),a.number("lookX",0),0,a.number("lookZ",1)).subtract(a.pos()).normalize();
        point=new Vec3(center.x,box.minY+a.number("seatHeight",.46f)+.79,center.z);
        if(box.getXsize()>1.55 && Math.abs(dir.z)>.7)
            point=new Vec3(Math.max(box.minX+.32,Math.min(box.maxX-.32,game.x)),point.y,point.z);
        if(box.getZsize()>1.55 && Math.abs(dir.x)>.7)
            point=new Vec3(point.x,point.y,Math.max(box.minZ+.32,Math.min(box.maxZ-.32,game.z)));
        point=point.add(dir.scale(.055));
        if(a.data().has("eyeX"))point=LevelData.transform(a.parent(),a.number("eyeX",0),a.number("eyeY",1.24f),a.number("eyeZ",0));
        tilt=bed()?1.25:-.08;
        if(desk()){
            dir=new Vec3(center.x-game.x,0,center.z-game.z).normalize();
            point=new Vec3(game.x,game.heightEye,game.z).add(dir.scale(.24));
            tilt=Math.atan2(box.maxY-point.y,Math.max(.25,point.distanceTo(new Vec3(center.x,point.y,center.z))));
        }
        heading=game.yaw+Math.IEEEremainder(Math.atan2(dir.x,-dir.z)-game.yaw,2*Math.PI);
        game.board(false);game.scene.hand.inspect=game.scene.hand.placing=false;
        game.scene.resting=true;game.target=null;game.control=null;
    }
    void leave(){if(!bed()||elapsed<1.8)leaving=true;}
    void update(Expedition game,double dt,double dx,double dy){
        elapsed+=dt;
        if(held&&canWait(game)&&blend==1&&(waiting+=dt)>=1.25){
            advanceTo(game,game.gameTime().toLocalDate().atTime(next(game)));
            waitKey(false);
        }
        if(!bed()){
            turn=Math.max(-1.68,Math.min(1.68,turn+dx));
            nod=Math.max(-1.35-tilt,Math.min(1.33-tilt,nod-dy));
        }
        if(bed()&&!leaving){
            if(!slept&&elapsed>=2.55){
                advanceTo(game,wake);
                slept=!leaving;
            }
            if(elapsed>=4.2)leaving=true;
        }
        blend=Math.min(1,Math.max(0,blend+(leaving?-1:1)*dt/(bed()?1.5:.72)));
        if(leaving&&blend==0){
            if(slept)game.notice("День "+game.day()+"   ·   07:00");
            focus=null;game.scene.resting=false;game.save();
        }
    }
    void camera(Expedition game,Matrix4f view){
        if(!active())return;
        double s=MenuFilm.smooth(blend);
        var eye=new Vec3(game.x,game.heightEye,game.z).lerp(point,s);
        double arc=(bed()?.23:.12)*Math.sin(Math.PI*s);
        view.identity().rotateZ((float)(bed()?-.14*s:0))
            .rotateX((float)-(game.pitch+(tilt+nod-game.pitch)*s))
            .rotateY((float)(game.yaw+(heading+turn-game.yaw)*s))
            .translate((float)-eye.x,(float)(-eye.y-arc),(float)-eye.z);
    }
    void overlay(Expedition game,GuiGraphics g){
        if(focus.action.equals("seat")&&!leaving){
            String now=game.gameTime().toLocalTime().withSecond(0).withNano(0).toString();
            g.drawCenteredString(net.minecraft.client.Minecraft.getInstance().font,
                now+(canWait(game)?"    ·    Удерживайте T до "+next(game):""),game.width/2,game.height-38,0xffeee6d4);
            if(waiting>0)g.fill(game.width/2-50,game.height-28,game.width/2-50+(int)(80*waiting),game.height-26,Engine.GOLD);
        }
        if(bed()&&elapsed>=1.55 && (!leaving||slept)){
            double blink=MenuFilm.smooth((elapsed-1.55)/.14)-MenuFilm.smooth((elapsed-1.69)/.17)
                +MenuFilm.smooth((elapsed-1.94)/.42)-MenuFilm.smooth((elapsed-3.68)/.65);
            int h=(int)Math.ceil(blink*game.height*.51);
            g.fill(0,0,game.width,h,0xff000000);g.fill(0,game.height-h,game.width,game.height,0xff000000);
            if(slept&&elapsed<3.68)g.drawCenteredString(net.minecraft.client.Minecraft.getInstance().font,
                "День "+game.day()+"    /    07:00",game.width/2,game.height/2,0xffe6d9c1);
        }else if(!leaving)g.drawCenteredString(net.minecraft.client.Minecraft.getInstance().font,
            desk()?"Esc   /   Завершить осмотр":bed()?"Esc   /   Отмена":"E   /   Встать",game.width/2,game.height-23,Engine.GOLD);
    }
}
