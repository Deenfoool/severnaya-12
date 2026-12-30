package bdengine;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import org.joml.Matrix4f;
import net.minecraft.client.gui.GuiGraphics;

final class Intro implements AutoCloseable {
    private record Part(Scene.Group group,String name,float x,float y,float z){}
    private final List<Part> parts=new ArrayList<>();
    private final float[][] track;
    private final float[] sample=new float[15];
    private final int fps,swap,release,passenger,footContact;
    private boolean stepped;
    int passengerFrame(){return passenger;}
    double exteriorMix(){
        if(frame<passenger)return 1;
        int i=Math.min(track.length-1,(int)frame);
        // Camera Z is in van-local metres. Negative Z leads through the side door.
        return MenuFilm.smooth((-track[i][10]-.75)/.8);
    }
    private final Set<Integer> cuts=new HashSet<>();
    final Matrix4f cabin=new Matrix4f();
    Scene road;
    double frame;
    long last;

    Intro(Path folder)throws IOException{this(folder,false);}
    Intro(Path folder,boolean menu)throws IOException{
        var data=JsonParser.parseString(Files.readString(folder.resolve("Intro-Track-v01.json"))).getAsJsonObject();
        fps=data.get("fps").getAsInt();
        track=new Gson().fromJson(data.get("frames"),float[][].class);
        Map<String,Integer> events=new HashMap<>();
        data.getAsJsonObject("events").entrySet().forEach(e->events.put(e.getValue().getAsString(),Integer.parseInt(e.getKey())));
        cuts.add(events.get("right_pillar"));passenger=events.get("passenger");cuts.add(passenger);
        footContact=events.get("foot_contact_look_back_along_road_begin_blink");
        swap=events.get("swap_station_during_head_turn");release=events.get("release_player");
        road=new Scene(folder.resolve(menu?"Menu.bdengine":"Severnaya-12-Intro-v04.bdengine"),this);
        if(menu)cabin.set(vehicle(track[events.get("back_out")])).invert();
    }
    Scene.Group part(String name,double[] m){
        var group=new Scene.Group();
        group.motion=new Matrix4f();
        parts.add(new Part(group,name,(float)m[3],(float)m[7],(float)m[11]));
        return group;
    }
    private Matrix4f vehicle(float[] f){
        var van=new Matrix4f().translation(f[0],f[1],f[2]).rotateY(f[3]);
        for(var part:parts){
            var model=part.group.motion.set(van).translate(part.x,part.y,part.z);
            switch(part.name){
                case "Переднее колесо","Заднее колесо" -> {
                    if(part.name.startsWith("Переднее"))model.rotateY(f[6]);
                    model.rotateZ(f[4]/.476f);
                }
                case "Дверь салона" -> model.rotateY((float)Math.toRadians(f[7]));
            }
            model.translate(-part.x,-part.y,-part.z);
        }
        return van;
    }
    boolean play(Expedition game,GuiGraphics gui){
        if(frame>=release)return false;
        if(!stepped&&frame>=footContact){game.windAudio.step(false);stepped=true;}
        if(frame>=swap){
            close();
            if(game.scene==null){gui.fill(0,0,game.width,game.height,0xff000000);last=0;return true;}
        }else if(road.lighting==null)road.prepare();
        int i=(int)frame;
        float u=cuts.contains(i+1)?0:(float)(frame-i);
        var f=sample;
        for(int k=0;k<f.length;k++)f[k]=track[i][k]+u*(track[i+1][k]-track[i][k]);
        var van=vehicle(f);
        if(road!=null){
            var storm=road.weather;
            storm.skyTime=(float)(frame/fps);
            storm.cloud=1;storm.snow=1;storm.blowing=.92f;storm.visibility=16;
            storm.windX=6.8f;storm.windZ=2.75f;
            storm.driftX=storm.skyTime*storm.windX%32;
            storm.driftZ=storm.skyTime*storm.windZ%32;
            storm.fall=storm.skyTime*1.25f%32;
        }
        var view=new Matrix4f().rotateZ((float)-Math.toRadians(f[13])).rotateX((float)-Math.toRadians(f[12]))
            .rotateY((float)Math.toRadians(f[11]+90)).translate(-f[8],-f[9],-f[10]).mul(cabin.set(van).invert());
        int w=game.width,h=game.height;
        var mc=net.minecraft.client.Minecraft.getInstance();
        float fov=(float)Math.toRadians(mc.options.fov().get());
        gui.fill(0,0,w,h,0xff000000);gui.flush();
        (road==null?game.scene:road).draw(view,new Matrix4f().perspective(fov,(float)w/h,.02f,500),mc.options.gamma().get());
        int lid=(int)Math.ceil(h*.5*f[14]);
        if(lid>0){gui.fill(0,0,w,lid,0xff000000);gui.fill(0,h-lid,w,h,0xff000000);}
        if(frame<fps*4)gui.drawCenteredString(mc.font,"Пробел   /   Пропустить",w/2,h-21,0xffaab7bf);
        game.voice.play(DayOne.introId(frame/fps));
        Subtitles.draw(gui,DayOne.intro(frame/fps),w,h-24);
        long now=System.nanoTime();
        if(last!=0 && mc.isWindowActive())frame+=Math.min(.1,(now-last)*1e-9)*fps;
        last=now;
        return true;
    }
    @Override public void close(){if(road!=null){road.close();road=null;parts.clear();}}

}
