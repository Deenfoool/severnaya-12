package bdengine;

import com.google.gson.JsonObject;
import java.util.*;
import static bdengine.Machinery.box;
import static bdengine.Heating.BOILER;

/** The map owns the valve pivots. The boiler is mounted on the generator room rear wall. */
final class HeatingRig {
    final Heating plant=new Heating();
    final Machinery.Drive[] wheels=new Machinery.Drive[BOILER+1];
    final Map<Scene.Part,Integer> surfaces=new IdentityHashMap<>();
    private final Map<String,Integer> doors=new HashMap<>();
    private final Lamp lamp=new Lamp();
    static final class Lamp extends Scene.Group {boolean lit;}
    HeatingRig(){
        for(var room:Heating.ROOMS)doors.put("door_"+room.name().toLowerCase(Locale.ROOT),room.ordinal());
    }
    Machinery.Drive valve(LevelData.Marker marker){
        int i=Heating.IDS.indexOf(marker.get("id",""));
        if(i<0)return null;
        var d=wheels[i]=new Machinery.Drive(marker,100+i);
        // Add an asymmetric index mark so even a round handwheel shows its travel.
        if(d.axis.equals("y"))box(d,marker.parent(),"smooth_sandstone",.031,i==7?.056:.027,0,.041,.008,.011);
        else box(d,marker.parent(),"smooth_sandstone",.043,0,-.031,.04,.011,.008);
        return d;
    }
    void bind(String name,Scene.Group group,int first){
        int index=-1;
        if(group instanceof Machinery.Drive d&&d.number>=100)index=d.number-100;
        else if(name.equals("Чугунная батарея")&&first<group.parts.size()){
            var center=group.parts.get(first).box().getCenter();
            double nearest=Double.MAX_VALUE;
            for(int i=0;i<BOILER;i++)if(wheels[i]!=null){
                var b=wheels[i].basis;
                double dist=center.distanceToSqr(b.m30(),b.m31(),b.m32());
                if(dist<nearest){index=i;nearest=dist;}
            }
        }
        // These two radiators share a baked mesh with furniture. Select only the fins
        // and pipes in the strip below the pivot, never the desktop or bench.
        if(name.equals("09 • Батарея и лавка")||name.equals("04 • Письменный стол под форточкой")){
            boolean kitchen=name.startsWith("09");
            int id=kitchen?6:7;
            if(wheels[id]==null)return;
            var pivot=wheels[id].basis;
            for(int j=first;j<group.parts.size();j++){
                var part=group.parts.get(j);
                var c=part.box().getCenter();
                double dx=c.x-pivot.m30(),dz=c.z-pivot.m32();
                double along=kitchen?dz:dx;
                if(Math.abs(kitchen?dx:dz)<.105&&along>-.09&&along<(kitchen?2.16:1.26)
                        &&c.y<pivot.m31()&&c.y>pivot.m31()-1)
                    surfaces.put(part,id);
            }
        }
        if(index>=0)for(int j=first;j<group.parts.size();j++)surfaces.put(group.parts.get(j),index);
    }
    void install(Scene scene,double[] wall){
        double[] m=wall.clone();
        for(int i=0;i<12;i+=4)m[i+3]+=wall[i]*-5.3+wall[i+1]*1.51-wall[i+2]*.34;
        var panel=scene.building;
        int first=panel.parts.size();
        box(panel,m,"gray_concrete",0,0,.17,.89,1.04,.33);
        box(panel,m,"light_gray_concrete",0,0,0,.84,.99,.04);
        box(panel,m,"black_concrete",0,.04,-.026,.68,.34,.023);
        for(double x:new double[]{-.36,.36})for(double y:new double[]{-.44,.44})
            box(panel,m,"iron_block",x,y,-.027,.026,.026,.017);
        for(int i=0;i<5;i++){
            double a=Math.toRadians(135-i*67.5);
            box(panel,m,i==4?"red_concrete":"smooth_sandstone",.11+.125*Math.sin(a),.04+.125*Math.cos(a),-.043,.021,.022,.012);
            box(panel,m,"gray_concrete",0,-.415+i*.046,-.024,.52,.014,.01);
        }
        for(double x:new double[]{-.28,.28}){
            box(panel,m,"cut_copper",x,.87,.17,.062,.71,.062);
            box(panel,m,x<0?"blue_concrete":"red_concrete",x,.66,.17,.075,.09,.075);
            box(panel,m,"iron_block",x,1.22,.17,.09,.08,.09);
            box(panel,m,"cut_copper",x,1.22,.25,.062,.062,.19);
        }
        box(panel,m,"gray_concrete",-.17,.04,-.052,.124,.124,.033);
        box(lamp,m,"lime_concrete",-.17,.04,-.075,.082,.082,.022);
        scene.groups.add(lamp);
        var props=new JsonObject();props.addProperty("axis","z");props.addProperty("outputMax",Math.PI*1.5);
        for(int i=0;i<12;i+=4)m[i+3]+=.11*m[i]+.04*m[i+1]-.08*m[i+2];
        var dial=wheels[BOILER]=new Machinery.Drive(new LevelData.Marker("Котёл","actuator",
            LevelData.transform(m,0,0,0),props,m,panel),100+BOILER);
        box(dial,m,"gray_concrete",0,0,0,.135,.135,.08);
        box(dial,m,"iron_block",0,0,-.043,.108,.108,.02);
        box(dial,m,"black_concrete",.028,-.028,-.057,.022,.022,.01);
        scene.groups.add(dial);
        for(int j=first;j<panel.parts.size();j++)surfaces.put(panel.parts.get(j),BOILER);
        for(var p:lamp.parts)surfaces.put(p,BOILER);
        for(var p:dial.parts)surfaces.put(p,BOILER);
    }
    void update(Scene scene,Diesel diesel,Weather weather,double seconds,double dt){
        if(wheels[BOILER]==null)return;
        for(var g:scene.groups){
            if(g.id.isEmpty())continue;
            if(g.id.equals("door_entrance"))plant.entrance=g.progress;
            else if(g.id.equals("door_vestibule"))plant.vestibule=g.progress;
            else{
                Integer room=doors.get(g.id);
                if(room!=null)plant.door[room]=g.progress;
            }
        }
        plant.tick(seconds,weather.temperature,weather.speed,diesel.power(),
            (diesel.reading(11)>500?1:0)+(diesel.reading(17)>500?1:0));
        lamp.lit=plant.pump;
        for(int i=0;i<wheels.length;i++)if(wheels[i]!=null)wheels[i].move(plant.position(i),dt);
    }
}
