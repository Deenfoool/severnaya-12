package bdengine;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.*;
import static bdengine.BdeReader.*;
import static bdengine.LevelData.*;

final class Fixture {
    final String action,link,supply;
    final Matrix4f frame,inverse,pose=new Matrix4f(),back=new Matrix4f();
    final Marker anchor;
    final Vector3f axis;
    final boolean slide,stationary;
    final float amount;
    double cached=Double.NaN;
    double release;
    static Scene.Group bind(JsonObject n,JsonObject p,double[] m){
        String action=string(p,"interaction","furniture".equals(string(p,"type",""))?string(p,"action",""):"");
        if(!Set.of("seat","bed","desk","hinge","slide","flush","tap","curtain","supply").contains(action))return null;
        var group=new Scene.Group();
        group.uuid=string(n,"uuid","");
        group.id=string(p,"id",group.uuid);
        group.x=m[3];group.y=m[7];group.z=m[11];
        group.fixture=new Fixture(action,new Marker(string(n,"name",""),"furniture",
            transform(m,0,0,0),p,m,group));
        return group.fixture.inverse.isFinite()&&Float.isFinite(group.fixture.amount)?group:null;
    }
    Fixture(String kind,Marker a){
        anchor=a;action=kind;
        link=a.get("link","");supply=a.get("supply","");
        stationary=kind.equals("seat")||kind.equals("bed")||kind.equals("desk");
        slide=kind.equals("slide")||kind.equals("curtain")||a.get("mode","").equals("translate");
        axis=switch(a.get("axis",slide?"z":"y")){
            case "x"->new Vector3f(1,0,0);
            case "z"->new Vector3f(0,0,1);
            default->new Vector3f(0,1,0);
        };
        amount=a.data().has("amount")?(slide?a.number("amount",0):(float)Math.toRadians(a.number("amount",0)))
            :a.number("outputMax",slide?.35f:1.57f)-a.number("outputMin",0);
        frame=new Matrix4f();
        for(int i=0;i<4;i++)for(int j=0;j<4;j++)frame.set(j,i,(float)a.parent()[4*i+j]);
        frame.determineProperties().translate(a.number("originX",0),a.number("originY",0),a.number("originZ",0));
        inverse=new Matrix4f(frame).invert();
    }
    Matrix4f model(double t){
        if(t!=cached){
            cached=t;
            float v=amount*(float)(t*t*(3-2*t));
            if(t==0||stationary)pose.identity();
            else{
                pose.set(frame);
                if(slide)pose.translate(axis.x*v,axis.y*v,axis.z*v);
                else pose.rotate(v,axis);
                pose.mul(inverse);
            }
            back.set(pose).invert();
        }
        return pose;
    }
    Vec3 local(Vec3 p,double t){
        if(t==0||stationary)return p;
        model(t);var v=back.transformPosition(p.toVector3f());return new Vec3(v.x,v.y,v.z);
    }
    String hint(){
        boolean open=anchor.owner().open;
        return switch(action){
            case "seat"->"Сесть";
            case "bed"->"Лечь спать   ·   с 22:10";
            case "desk"->"Осмотреть стол";
            case "tap"->open?"Закрыть кран":"Открыть кран";
            case "supply"->open?"Открыть подачу воды":"Перекрыть воду";
            case "flush"->"Спустить воду";
            case "curtain"->open?"Раздвинуть шторку":"Задвинуть шторку";
            case "slide"->open?"Задвинуть":"Выдвинуть";
            default->open?"Закрыть":"Открыть";
        };
    }
    void use(Expedition game){
        if(stationary){game.rest.begin(game,this);return;}
        boolean state=!anchor.owner().open;
        var scene=game.scene;
        if(action.equals("flush")){
            if(scene.water.blocked(scene,supply.isEmpty()?link:supply)){game.notice("Вода перекрыта");return;}
            if(!scene.water.startFlush(link))return;
            state=true;
        }
        boolean together=action.equals("flush")||action.equals("curtain");
        for(var g:scene.groups){
            var other=g.fixture;
            if(other==null || (other!=this&&!(together&&!link.isEmpty()&&action.equals(other.action)&&link.equals(other.link))))continue;
            g.open=state;
            if(action.equals("flush"))other.release=.55;
        }
        if(action.equals("tap")&&state&&scene.water.blocked(scene,supply))game.notice("Подача воды перекрыта");
        var sound=switch(action){
            case "tap","supply","flush"->net.minecraft.sounds.SoundEvents.LEVER_CLICK;
            case "slide"->state?net.minecraft.sounds.SoundEvents.BARREL_OPEN:net.minecraft.sounds.SoundEvents.BARREL_CLOSE;
            default->state?net.minecraft.sounds.SoundEvents.WOODEN_TRAPDOOR_OPEN:net.minecraft.sounds.SoundEvents.WOODEN_TRAPDOOR_CLOSE;
        };
        net.minecraft.client.Minecraft.getInstance().getSoundManager().play(
            net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(sound,.86f,.45f));
        game.save();
    }
}
