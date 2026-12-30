package bdengine;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.*;
import net.minecraft.world.Difficulty;
import org.joml.Matrix4f;
import static java.lang.Math.*;
import static bdengine.Heating.Room;

final class Survival {
    final Condition body=new Condition();
    private double time,nextBlink,blink,blinkLength,breath,nextLine;
    private double shake;
    private boolean blackout,foodKey;
    private String line="";
    private double lineTime;

    static Room room(double x,double z,double y){
        if(y>5||x<.17||x>28.4||z<.1||z>19.32)return null;
        if(z>12.55)return x<9.5?Room.GENERATOR:x<16?Room.CANTEEN:x<22.5?Room.LOUNGE:Room.BEDROOM;
        if(z<(x<13?9.45:7.6))return x<6?Room.LAUNDRY:x<13?Room.OBSERVATION:x<19?Room.OFFICE:Room.RADIO;
        return Room.HALL;
    }
    void advance(Expedition game,double dt,boolean sleep){
        if(game.flight)return;
        var scene=game.scene;
        Room room=sleep?Room.BEDROOM:room(game.x,game.z,game.heightEye);
        boolean workshop=game.heightEye<4.7&&abs(game.x-20)<5.6&&abs(game.z-40)<6;
        boolean outside=room==null&&!workshop;
        double ambient=scene.weather.temperature;
        if(room!=null){
            ambient=scene.heating.plant.air[room.ordinal()];
            if(!sleep)for(int i=0;i<Heating.BOILER;i++){
                var w=scene.heating.wheels[i];
                if(w==null||Heating.BRANCH[i]!=room)continue;
                double near=max(0,1-hypot(game.x-w.basis.m30(),game.z-w.basis.m32())/2.1);
                ambient+=max(0,scene.heating.plant.metal[i]-ambient)*near*.55;
            }
        }else if(workshop)ambient=ambient*.55;
        int before=body.stage();
        body.advance(dt,ambient,scene.weather.speed,outside,sleep,
            game.mode==Difficulty.EASY?.70:game.mode==Difficulty.HARD?1.25:1);
        double after=game.seconds+11760;
        if(!sleep&&floor((after-25200)/86400)>floor((after-dt-25200)/86400))body.morning();
        if(body.stage()>before)game.notice(body.state());
        if(body.dead())game.capture(false);
    }
    void effects(Expedition g,double dt){
        if(g.flight||g.rest.bed()){g.scene.hand.tremor=0;return;}
        time+=dt;
        double fatigue=body.fatigue(),cold=body.cold();
        shake=cold*(.60*sin(43*time)+.4*sin(61*time));
        g.scene.hand.tremor=shake;
        if(time>=breath&&(cold>.06||fatigue>.55)){
            breath=time+4.3-1.6*cold;
            if(g.voice.current.isEmpty())Minecraft.getInstance().getSoundManager().play(
                StationAudio.object(Expedition.click("breath"),(float)(.86+.22*cold),(float)(.09+.25*cold+.12*fatigue)));
        }
        if(blink>0)blink=max(0,blink-dt);
        else if(fatigue>.08&&time>=nextBlink&&!g.scene.occupied()&&g.scene.strip==null&&(g.day()!=1||!g.shift.busy())){
            blink=blinkLength=.16+.72*fatigue;
            nextBlink=time+18-12*fatigue+2*sin(time);
            blackout=false;
        }
        if(blink>0&&!blackout&&closure()>=.99){
            blackout=true;
            if(g.day()>=3&&fatigue>.72&&!body.moved&&!g.scene.occupied())displace(g);
        }
    }
    private double closure(){
        if(blink<=0)return 0;
        return min(1,min(blink,blinkLength-blink)*3.2/blinkLength);
    }
    // Move only a visible, supported, loose table item. Never touch mission equipment.
    private void displace(Expedition g){
        var s=g.scene;
        var eye=new Vec3(g.x,g.heightEye,g.z);
        var dir=new Vec3(sin(g.yaw)*cos(g.pitch),sin(g.pitch),-cos(g.yaw)*cos(g.pitch));
        for(var model:s.library.values()){
            String id=model.item.id();
            if(g.inventory.containsKey(id)||g.placed.containsKey(id)||
               !Set.of("Эмалированная кружка","Солонка","Ложка").contains(model.item.name()))continue;
            var b=model.bounds;
            var delta=b.getCenter().subtract(eye);
            if(delta.length()>3.8||dir.dot(delta.normalize())<.87||!s.visible(eye,b.getCenter().subtract(delta.normalize().scale(model.size()))))continue;
            for(double dx:new double[]{.31,-.31}){
                AABB dest=b.move(dx,0,0);
                if(dest.inflate(.08).contains(eye))continue;
                boolean supported=false,blocked=false;
                for(var p:s.building.parts){
                    var box=p.box();
                    if(box.intersects(dest.deflate(.001))){blocked=true;break;}
                    if(abs(box.maxY-dest.minY)<.012&&box.minX<=dest.minX&&box.maxX>=dest.maxX
                            &&box.minZ<=dest.minZ&&box.maxZ>=dest.maxZ&&s.items.get(p)==null)supported=true;
                }
                if(!supported||blocked)continue;
                var c=dest.getCenter();
                var spot=new Carry.Spot(c.x,dest.minY,c.z,0,false);
                s.removeItems(Set.of(id));s.place(id,spot);g.placed.put(id,spot);
                body.moved=true;g.save();return;
            }
        }
    }
    void view(Matrix4f view){
        view.rotateZ((float)(.006*shake+.016*body.cold()*sin(time*1.6)))
            .rotateX((float)(.003*shake+.002*body.fatigue()*sin(time*2)));
    }
    void overlay(Expedition g,GuiGraphics gui){
        int w=g.width,h=g.height;
        double cold=body.cold();
        if(cold>.02){
            int tint=((int)(105*cold)<<24)|0x80b9df;
            gui.fillGradient(0,0,w,h/4,tint,0x0080b9df);
            gui.fillGradient(0,h*3/4,w,h,0x0080b9df,tint);
        }
        double dim=min(205,max(0,34-body.temperature)*22+max(0,75-body.health)*1.85);
        if(dim>0)gui.fill(0,0,w,h,((int)dim<<24)|0x02060a);
        int lid=(int)ceil(h*.5*closure());
        if(lid>0){gui.fill(0,0,w,lid,0xff040508);gui.fill(0,h-lid,w,h,0xff040508);}
    }
    String remark(){
        if(body.stage()>=2)return "GEN_SELF_A_004";
        if(body.fatigue()>.4)return "GEN_SELF_A_006";
        return body.energy<50&&body.meal<=0?"GEN_SELF_A_005":"";
    }
    void voice(Expedition g,double dt){
        if(g.shift.busy()){
            line="";lineTime=0;g.voice.play(g.shift.cue());return;
        }
        if(lineTime>0){lineTime-=dt;return;}
        line="";
        if(time>=nextLine){
            String id=remark();
            if(!id.isEmpty()&&g.voice.mark(id)){
                line=id;lineTime=max(2.4,AndreyVoice.duration(id)+.2);nextLine=time+60;
            }
        }
        g.voice.play(line);
    }
    String caption(){return line.isEmpty()?"":"Андрей  ·  "+AndreyVoice.lines.get(line).text();}
    void release(){foodKey=false;}
    String hint(Expedition g){
        if(g.scene.hand.placing||g.scene.hand.inspect||g.scene.occupied()||g.scene.strip!=null||g.flight)return "";
        return switch(source(g)){
            case "Чайник" -> "G   Выпить чай     C   Выпить кофе";
            case "Кастрюля" -> "G   Поесть горячего супа";
            case "Ломтик хлеба" -> "G   Съесть хлеб";
            default -> "";
        };
    }
    private String source(Expedition g){
        var s=g.scene;
        if(s.aimed!=null&&s.aimed.name().equals("Ломтик хлеба"))return "Ломтик хлеба";
        if(!s.cookware.isEmpty())return s.cookware;
        if(s.hand.held!=null&&s.hand.held.item.name().equals("Ломтик хлеба"))return "Ломтик хлеба";
        return "";
    }
    void consume(Expedition g,boolean coffee){
        if(foodKey||hint(g).isEmpty())return;
        foodKey=true;
        var s=g.scene;
        String source=source(g);
        if(coffee&&!source.equals("Чайник"))return;
        var food=switch(source){
            case "Кастрюля" -> Condition.Food.SOUP;
            case "Чайник" -> coffee?Condition.Food.COFFEE:Condition.Food.TEA;
            default -> Condition.Food.BREAD;
        };
        boolean bread=food==Condition.Food.BREAD;
        String reason=body.refusal(food);
        if(!reason.isEmpty()){g.notice(reason);return;}
        if(bread){
            String id=s.aimed!=null&&s.aimed.name().equals("Ломтик хлеба")?s.aimed.id():s.hand.id();
            if(id.isEmpty()||!body.eaten.add(id))return;
            if(id.equals(s.hand.id()))s.hand.equip("");
            g.inventory.remove(id);g.placed.remove(id);g.select(g.selected);
            s.removeItems(Set.of(id));s.aimed=null;
        }
        g.notice(body.consume(food));
        Minecraft.getInstance().getSoundManager().play(StationAudio.object(
            bread||food==Condition.Food.SOUP?net.minecraft.sounds.SoundEvents.GENERIC_EAT:net.minecraft.sounds.SoundEvents.GENERIC_DRINK,1f,.42f));
        g.save();
    }
}
