package bdengine;

import java.io.IOException;
import java.util.*;
import org.joml.Matrix4f;
import net.minecraft.client.gui.GuiGraphics;

final class MenuFilm implements AutoCloseable {
    enum Route { HOME, WORKSHOP, VAN, CONTINUE }
    private record Key(double t,double[] v){}
    final Intro clip;
    private final Map<Route,List<Key>> tracks=new EnumMap<>(Route.class);
    private final double[] pose=new double[6];
    double time;
    MenuFilm()throws IOException{
        clip=new Intro(LevelData.path().getParent().resolveSibling("intro"),true);
        for(var m:clip.road.markers)if(m.type().equals("menu_camera")){
            var p=m.pos();
            var route=Route.valueOf(m.get("route","").toUpperCase(Locale.ROOT));
            tracks.computeIfAbsent(route,r->new ArrayList<>()).add(new Key(m.number("time",0),
                new double[]{p.x,p.y,p.z,m.number("yaw",0),m.number("pitch",0),m.number("fov",55)}));
        }
        for(var route:Route.values()){
            var keys=tracks.get(route);
            if(keys==null)throw new IOException("Missing menu camera: "+route);
            if(route!=Route.HOME)keys.add(tracks.get(Route.HOME).get(0));
            keys.sort(Comparator.comparingDouble(Key::t));
            for(int i=1;i<keys.size();i++)if(keys.get(i).t<=keys.get(i-1).t)throw new IOException("Camera timing: "+route);
        }
    }
    void prepare(){
        clip.road.off.clear();
        clip.road.prepare();
    }
    double length(Route route){
        var keys=tracks.get(route);
        return keys.get(keys.size()-1).t;
    }
    static double smooth(double u){u=Math.min(1,Math.max(0,u));return u*u*(3-2*u);}
    // Hermite interpolation in track seconds, with a continuous heading across +/-180 degrees.
    private void sample(Route route,double t){
        var keys=tracks.get(route);
        if(t<=0){System.arraycopy(keys.get(0).v,0,pose,0,6);return;}
        int i=1;
        while(i<keys.size()-1 && keys.get(i).t<t)i++;
        var a=keys.get(Math.max(0,i-2));var b=keys.get(i-1);
        var c=keys.get(i);var d=keys.get(Math.min(keys.size()-1,i+1));
        double span=c.t-b.t, u=Math.min(1,(t-b.t)/span);
        for(int k=0;k<pose.length;k++){
            double m=b==a?0:(c.v[k]-a.v[k])*span/(c.t-a.t);
            double n=c==d?0:(d.v[k]-b.v[k])*span/(d.t-b.t);
            pose[k]=b.v[k]+(c.v[k]-b.v[k])*smooth(u)+u*(1-u)*((1-u)*m-u*n);
        }
    }
    void draw(GuiGraphics gui,int w,int h,Route route,double t,double dt,double gamma){
        var scene=clip.road;
        time+=dt;
        sample(route,t);
        double idle=1-smooth(t/.85);
        pose[2]+=.83*Math.sin(time*.19)*idle;
        pose[1]+=.09*Math.sin(time*.39);
        pose[3]+=.9*Math.sin(time*.23)*idle;
        double gates=route==Route.WORKSHOP?smooth((t/length(route)-.43)/.23):0;
        for(var group:scene.groups){
            if(group.id.startsWith("gate_"))group.progress=gates;
            if(group.id.equals("door_entrance"))group.progress=route==Route.CONTINUE?smooth((t-.8)/.68):0;
        }
        scene.advance(dt);
        var weather=scene.weather;
        weather.skyTime=(float)time;weather.windZ=.72f;weather.cloud=.32f;weather.snow=.87f;scene.menuTime=(float)time;
        weather.fall=(float)(time*1.14%32);weather.driftZ=(float)((time*.72+Math.sin(time*.71)*.39)%32);
        var view=new Matrix4f().rotateX((float)-Math.toRadians(pose[4])).rotateY((float)Math.toRadians(pose[3]))
            .translate((float)-pose[0],(float)-pose[1],(float)-pose[2]);
        var projection=new Matrix4f().perspective((float)Math.toRadians(pose[5]),(float)w/h,.025f,500);
        gui.flush();
        scene.draw(view,projection,gamma);
    }
    public void close(){clip.close();}
}
