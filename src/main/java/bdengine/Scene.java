package bdengine;

import com.google.gson.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.nio.file.*;
import static bdengine.LevelData.*;
import java.io.*;
import java.util.*;
import static bdengine.BdeReader.*;

final class Scene implements AutoCloseable {
    record Part(AABB box,String texture,int skin,Vec3[] corners,String circuit,boolean solid,JsonObject emitter,float[][] uv){}
    record Item(String id,String name,int firstLight,int endLight,List<Marker> controls){}
    final Map<Part,Item> items=new IdentityHashMap<>();
    final BitSet missingLights=new BitSet();
    final Map<String,Carry.Model> library=new LinkedHashMap<>();
    final Map<Integer,Matrix4f> relocated=new HashMap<>();
    final BitSet portableOn=new BitSet();
    final Carry hand=new Carry(this);
    final Labels labels=new Labels();
    final Weather weather=new Weather();
    RecorderView strip;
    final Machinery machinery=new Machinery(this);
    final Carry leftRadio=new Carry(this);
    double radioLift;
    final Radio radio=new Radio();
    final FieldBook field=new FieldBook();
    final TabletRig tablet=new TabletRig(this);
    final Polus pc=new Polus();
    final Paper paper=new Paper(this);
    final Water water=new Water();
    boolean resting;
    String boardId="";
    boolean occupied(){return resting||pc.active()||tablet.drawing()||paper.drawing();}
    boolean opened(String key){
        for(var g:groups)if(g.id.equals(key))return g.progress>.7;
        return false;
    }
    Vec3 surface;
    double distance;
    Item aimed;
    final HeatingRig heating=new HeatingRig();
    int radiator=-1;
    String cookware="";
    private final Map<Part,String> meals=new IdentityHashMap<>();
    private SurfaceFit fit;
    final Map<Part,Vec3> inkSide=new IdentityHashMap<>();
    final Map<Part,String> papers=new IdentityHashMap<>();
    final Map<Part,String> originals=new IdentityHashMap<>();
    String reading;
    Part readingPart;
    int bindings;
    String document(Vec3 eye,Vec3 dir){
        String key=distance<=2.25?reading:null;
        double best=Double.isFinite(distance)?Math.min(2.25,distance+.055):2.25;
        for(var m:markers){
            String doc=m.get("documentId","");
            if(doc.isEmpty())continue;
            Vec3 delta=m.world().subtract(eye);
            double t=delta.dot(dir);
            if(t>0&&t<best&&delta.subtract(dir.scale(t)).lengthSqr()<.025){best=t;key=doc;}
        }
        return key;
    }
    boolean torch;
    void removeItems(Set<String> ids){
        aimed=null;
        if(ids.isEmpty())return;
        for(var g:groups){
            boolean changed=g.parts.removeIf(part->{
                Item item=items.get(part);
                if(item==null||!ids.contains(item.id))return false;
                missingLights.set(item.firstLight,item.endLight);
                markers.removeAll(item.controls);
                papers.remove(part);items.remove(part);
                if(!originals.containsKey(part))inkSide.remove(part);
                return true;
            });
            if(changed)rebuild(g);
        }
    }
    void rebuild(Group g){
        if(lighting==null)return;
        if(g.mesh!=null)g.mesh.close();
        if(g.outline!=null)g.outline.close();
        g.mesh=g.outline=null;
        bake(g);
        lighting.previous=null;
        Arrays.fill(lighting.bounce.shell,0);
        lighting.bounce.stamp(building,new Matrix4f(),lighting.bounce.shell);
    }
    void place(String id,Carry.Spot spot){
        var model=library.get(id);
        if(model==null)return;
        var item=model.item;
        var transform=spot.matrix(model);
        for(var part:model.parts){
            Part moved=Carry.transform(part,transform);
            building.parts.add(moved);
            items.put(moved,item);
            if(meals.containsKey(part))meals.put(moved,meals.get(part));
            if(originals.containsKey(part))papers.put(moved,originals.get(part));
            if(inkSide.containsKey(part)){
                var v=transform.transformDirection(inkSide.get(part).toVector3f());
                inkSide.put(moved,new Vec3(v.x,v.y,v.z));
            }
        }
        for(int i=item.firstLight();i<item.endLight();i++){
            relocated.put(i,transform);
            missingLights.clear(i);
            portableOn.set(i,spot.on());
        }
        if(lighting!=null&&item.firstLight()!=item.endLight())lighting.relocate();
        rebuild(building);
    }
    final List<Marker> markers=new ArrayList<>();
    final Set<String> off=new HashSet<>();
    Marker spawn;
    LevelData paint;
    final List<String> circuits=new ArrayList<>();
    // Map each physical fixture to its own light, even when several share one switch.
    final Map<JsonObject,Integer> lampIndices=new IdentityHashMap<>();
    int lightViews;
    boolean debug;
    static String circuit(JsonObject props,String fallback){return string(props,"group",fallback);}
    static class Group {
        String id="";
        double x,z,angle,progress;
        boolean open;
        String rocker;
        Vec3 axis;
        double y;
        Fixture fixture;
        String uuid="";
        String stateKey(){return uuid.isBlank()?id:"fixture."+uuid;}
        boolean persistent(){return !stateKey().isBlank()&&(fixture==null||!fixture.action.equals("flush"));}
        Matrix4f motion;
        Matrix4f model(){
            if(fixture!=null)return fixture.model(progress);
            if(motion!=null)return motion;
            var m=new Matrix4f().translate((float)x,(float)y,(float)z);
            if(rocker==null)m.rotateY((float)(angle*progress));
            else{
                double smooth=progress*progress*(3-2*progress);
                m.rotate((float)Math.toRadians(13-26*smooth),(float)axis.x,(float)axis.y,(float)axis.z);
            }
            return m.translate((float)-x,(float)-y,(float)-z);
        }
        List<Part> parts=new ArrayList<>();
        VertexBuffer mesh,outline;
        Vec3 local(Vec3 p,double t){
            if(fixture!=null)return fixture.local(p,t);
            return p.subtract(x,0,z).yRot((float)(-angle*t)).add(x,0,z);
        }
        boolean blocked(double px,double pz,double t,double feet,double head){
            Vec3 v=local(new Vec3(px,0,pz),t);
            for(Part part:parts){
                AABB b=part.box;
                if(!part.solid||b.maxY<=feet+.0001||b.minY>=head-.0001)continue;
                double dx=Math.max(0,Math.max(b.minX-v.x,v.x-b.maxX));
                double dz=Math.max(0,Math.max(b.minZ-v.z,v.z-b.maxZ));
                if(dx*dx+dz*dz<.22*.22)return true;
            }
            return false;
        }
    }
    final Group building=new Group();
    final SnowRelief snow=new SnowRelief();
    final List<Group> groups=new ArrayList<>();
    Lighting lighting;
    int visited,hidden,elements;
    // BDE omits visible on normal objects. A hidden parent masks its entire subtree.
    static boolean hidden(JsonObject n){return "false".equalsIgnoreCase(string(n,"visible","true"));}
    Scene()throws IOException{this(LevelData.path());}
    final Intro intro;
    float menuTime=-1;
    private record ClockHand(Matrix4f motion,Matrix4f basis,Matrix4f inverse,double phase,double period){}
    private final List<ClockHand> hands=new ArrayList<>();
    void time(double seconds){
        for(var hand:hands)hand.motion.set(hand.basis).rotateZ((float)(-hand.phase+2*Math.PI*(seconds%hand.period)/hand.period)).mul(hand.inverse);
    }
    Scene(Path path)throws IOException{this(path,null);}
    Scene(Path path,Intro intro)throws IOException{
        this.intro=intro;
        groups.add(building);
        try(var in=Files.newInputStream(path)){
            var reader=new BdeReader();
            JsonObject root=reader.read(in);
            paint=new LevelData(root,reader.assets);
            if(intro==null)fit=new SurfaceFit();
            walk(root,IDENTITY,building,null,0,"main",true,null);
        }
        if(intro==null){snow.build(this);Radio.install(this);}
        if(fit!=null){fit.apply(this);fit=null;}
        for(Group g:groups)for(Part part:g.parts){
            var item=items.get(part);
            if(item!=null)library.computeIfAbsent(item.id(),k->new Carry.Model(item)).add(part);
        }
        // Some V37 charging-rack torches are geometry only. Allocate their own
        // shadow views after authored sources so existing emitter indices stay stable.
        for(var model:library.values()){
            var old=model.item;
            if(!model.flashlight()||old.firstLight()!=old.endLight()||lightViews>=60)continue;
            var data=new JsonObject();
            data.addProperty("group","portable_"+old.id());data.addProperty("color","#FFF1CB");
            data.addProperty("intensity",9);data.addProperty("dirY",1);data.addProperty("dirZ",-.15);
            var center=model.bounds.getCenter();
            var pos=new Vec3(center.x,model.bounds.maxY+.026,center.z);
            markers.add(new Marker(old.name(),"light",pos,data,IDENTITY,building));
            missingLights.set(lightViews);
            model.item=new Item(old.id(),old.name(),lightViews,lightViews+1,old.controls());
            for(var part:model.parts)items.put(part,model.item);
            lightViews++;
        }
        if(hidden==0&&building.parts.stream().noneMatch(Part::solid))throw new IOException("Missing geometry or floor");
        System.out.println("S12 map "+path+" parts="+groups.stream().mapToInt(g->g.parts.size()).sum()+" markers="+markers.size()+" doors="+groups.stream().filter(g->!g.id.isEmpty()).count());
    }
    void walk(JsonObject n,double[] parent,Group group,JsonObject door,int depth,String circuit,boolean solid,JsonObject lamp)throws IOException{
        String doc=string(props(n),"documentId","");
        if("polus90".equals(string(props(n),"id",""))&&"screen".equals(string(props(n),"type","")))doc="desktop";
        int start=group.parts.size();
        node(n,parent,group,door,depth,circuit,solid,lamp);
        if(!doc.isEmpty()&&!hidden(n)){
            bindings++;
            for(int i=start;i<group.parts.size();i++){
                var part=group.parts.get(i);
                papers.putIfAbsent(part,doc);originals.putIfAbsent(part,doc);
            }
        }
    }
    void node(JsonObject n,double[] parent,Group group,JsonObject door,int depth,String circuit,boolean solid,JsonObject lamp)throws IOException{
        if(++visited>MAX_NODES||depth>256)throw new IOException("BDE scene limits");
        if(hidden(n)){hidden++;return;}
        double[] m=multiply(parent,readMatrix(n));
        if(intro!=null && flag(n,"isCollection")){
            String name=string(n,"name","");
            if(name.startsWith("УАЗ-452")){m=IDENTITY;group=intro.part("van",m);groups.add(group);}
            else if(group.motion!=null&&(name.endsWith(" колесо")||name.equals("Дверь салона"))){
                group=intro.part(name,m);groups.add(group);
            }
        }
        if(flag(n,"isTextDisplay")){labels.add(n,m,group);return;}
        // The pre-V37 corridor switch is behind the new wardrobe. Only migrate
        // this exact old placement. An editor move takes priority on the next F5.
        if(!paint.models.isEmpty()&&"b7f61c8d-4b16-40fd-bb4c-e1d41792bcbb".equals(string(n,"uuid",""))
                &&Math.abs(m[3]-28.315)<.0001&&Math.abs(m[7]-1.32)<.0001&&Math.abs(m[11]-11.22)<.0001&&Math.abs(m[2]+1)<.0001)
            m=new double[]{-1,0,0,27.65, 0,1,0,1.42, 0,0,-1,10.905, 0,0,0,1};
        JsonObject props=props(n);
        String type=string(props,"type","");
        String collision=string(props,"collision","true");
        solid=solid&&!"false".equalsIgnoreCase(collision)&&!"none".equals(collision);
        if(flag(n,"isMarker")){
            Vec3 pos=transform(parent,n.get("x").getAsDouble(),n.get("y").getAsDouble(),n.get("z").getAsDouble());
            JsonObject owner=n;
            if(type.equals("light_source")&&lamp!=null){
                owner=lamp;
                var source=props;
                props=props(owner).deepCopy();
                type="light";
                props.addProperty("group",circuit);
                props.addProperty("radius",string(props,"rangeM","8"));
                if(!props.has("intensity"))props.addProperty("intensity",circuit.equals("yard")?30:10);
                for(String dim:List.of("X","Y","Z"))
                    props.addProperty("dir"+dim,string(source,"d"+dim.toLowerCase(Locale.ROOT),dim.equals("Y")?"-1":"0"));
            }
            if(type.equals("interact")&&"toggle_circuit".equals(string(props,"action",""))){
                type="switch";props.addProperty("group",string(props,"target","main"));
            }
            Marker mark=new Marker(string(n,"name",type),type,pos,props,parent,group);
            if(type.equals("trigger"))mark.number("radius",1.5f);
            markers.add(mark);field.register(mark);
            if(type.equals("light"))lampIndices.put(owner,lightViews++);
            if(type.equals("window"))lightViews+=2;
            if(type.equals("spawn")){mark.number("yaw",90);spawn=mark;}
            return;
        }
        if(flag(n,"isCollection")||flag(n,"isBlockDisplay")||flag(n,"isItemDisplay")){
            var fixture=Fixture.bind(n,props,m);
            if(fixture!=null){group=fixture;groups.add(group);}
        }
        if(flag(n,"isCollection")){
            Marker pointer=null;
            String switchId=null;
            if(intro==null){
                switch(string(n,"name","")){
                    case "07 • Трубопроводы • расходный бак" -> {groups.add(machinery.pump(m));heating.install(this,m);}
                    case "04 • Самописцы • давление и температура" -> {
                        for(int i=0;i<2;i++)machinery.bodies[i]=new RecorderBody(this,m,i);
                        Machinery.box(building,m,"gray_concrete",0,2.378,-.111,2.628,.076,.058);
                        if(fit!=null)fit.rail=building.parts.get(building.parts.size()-1);
                        for(var child:array(n,"children")){
                            var q=child.getAsJsonObject();
                            String id=string(props(q),"id","");
                            if(id.equals("obs_062")||id.equals("obs_063")||id.equals("obs_064")||
                               string(q,"name","").startsWith("Диаграмма •")||flag(q,"isMarker"))
                                walk(q,m,group,door,depth+1,circuit,solid,lamp);
                        }
                        return;
                    }
                }
            }
            if(type.equals("actuator")){
                var drive=new Marker(string(n,"name",type),type,transform(m,0,0,0),props,m,group);
                pointer=drive;
                field.register(drive);
                var moving=weather.bind(drive);
                if(intro==null&&moving==null)moving=heating.valve(drive);
                if(intro==null&&moving==null)moving=machinery.bind(drive);
                double period=switch(drive.get("signal",drive.name())){
                    case "hour","Часовая стрелка","Часовая" -> 43200;
                    case "minute","Минутная стрелка","Минутная" -> 3600;
                    case "second","Секундная" -> 60;
                    default -> 0;
                };
                if(period>0&&("rotate".equals(drive.get("mode",""))||"spin".equals(drive.get("mode","")))){
                    moving=new Group();moving.motion=new Matrix4f();
                    var basis=new Matrix4f();
                    for(int i=0;i<4;i++)for(int k=0;k<4;k++)basis.set(k,i,(float)m[i*4+k]);
                    basis.determineProperties();
                    double phase=Math.toRadians(drive.number("phaseDegrees",drive.number("zeroOffsetDeg",0)));
                    if(!props.has("phaseDegrees")&&!props.has("zeroOffsetDeg")&&array(n,"children").size()>0){
                        var c=readMatrix(array(n,"children").get(0).getAsJsonObject());
                        phase=Math.atan2(-c[3],c[7]);
                    }
                    hands.add(new ClockHand(moving.motion,basis,new Matrix4f(basis).invert(),phase,drive.number("periodSeconds",(float)period)));
                }
                if(moving!=null){
                    group=moving;groups.add(group);solid=false;
                    if(moving instanceof Machinery.Drive d&&d.recorder()&&!d.glass){
                        Machinery.mechanism(d,m);
                        return;
                    }
                }
            }
            if("polus90".equals(string(props,"seatFor","")))pc.seat=transform(m,0,0,0);
            if("clipboard".equals(string(props,"tool",string(props,"documentAction",""))))boardId=string(n,"uuid","");
            boolean pick=type.equals("pickup")||collision.equals("pickup");
            String label=string(n,"name","Предмет");
            boolean kitchen=string(props,"id","").startsWith("kitchen_");
            if(kitchen&&Set.of("Ломтик хлеба","Солонка","Ложка","Эмалированная кружка").contains(label))pick=true;
            int firstLight=lightViews, firstControl=markers.size();
            if(type.equals("light")){
                lamp=n;
                circuit=circuit(props,string(props,"circuit","main"));
                if("off".equals(string(props,"initial","on")))off.add(circuit);
            }
            // V37 uses a standalone hinge actuator for the inner vestibule door.
            if("actuator".equals(type)&&"hall_001".equals(string(props,"id",""))){
                group=new Group();group.id="door_vestibule";group.x=m[3];group.z=m[11];
                group.angle=Math.toRadians(Double.parseDouble(string(props,"angleDeg","-94")));
                groups.add(group);
            }
            if("door".equals(type))door=props;
            if(door!=null&&"leaf".equals(string(props,"part",""))){
                group=new Group();group.id=string(door,"id",string(n,"uuid",""));group.x=m[3];group.z=m[11];
                group.angle=Math.toRadians(Double.parseDouble(string(door,"openAngle","90")));
                groups.add(group);
            }
            for(var e:array(n,"children")){
                var q=e.getAsJsonObject();
                if(hidden(q))continue;
                if(flag(q,"isMarker")&&"pickup".equals(string(props(q),"type",""))){
                    String id=string(props(q),"id","");
                    // The nozzle is already a detachable child of the fixed fuel meter.
                    if(!id.equals("nozzle"))pick=true;
                    label=switch(id){
                        case "torch_pickup" -> "Ручной фонарь";
                        case "bench_lamp_pickup" -> "Настольная лампа";
                        case "lantern_pickup" -> "Керосиновая лампа";
                        default -> label;
                    };
                }
                if(flag(q,"isMarker")&&"switch".equals(string(props(q),"type","")))switchId=circuit(props(q),"main");
                if(flag(q,"isMarker")&&"light".equals(string(props(q),"type",""))){lamp=q;circuit=circuit(props(q),circuit);}
            }
            int firstPart=group.parts.size();
            for(var e:array(n,"children")){
                var q=e.getAsJsonObject();
                if(hidden(q)){hidden++;continue;}
                if(switchId!=null&&flag(q,"isBlockDisplay")&&"Клавиша".equals(string(q,"objectName",""))){
                    // Local X is the hinge axis, including switches facing the opposite wall.
                    var key=new Group();
                    key.rocker=switchId;
                    key.axis=new Vec3(m[0],m[4],m[8]).normalize();
                    walk(q,m,key,door,depth+1,circuit,false,lamp);
                    var center=key.parts.get(0).box.getCenter();
                    key.x=center.x;key.y=center.y;key.z=center.z;
                    groups.add(key);
                }else walk(q,m,group,door,depth+1,circuit,solid,lamp);
            }
            if(kitchen&&(label.equals("Чайник")||label.equals("Кастрюля")))
                for(int j=firstPart;j<group.parts.size();j++)meals.put(group.parts.get(j),label);
            if(intro==null)heating.bind(string(n,"name",""),group,firstPart);
            if(fit!=null&&pointer!=null)fit.track(pointer,group.parts.subList(firstPart,group.parts.size()));
            if("screen".equals(type)&&"polus90".equals(string(props,"id",""))&&group.parts.size()>firstPart)
                pc.screen(group.parts.get(firstPart),Float.parseFloat(string(props,"interactionRange","1.45")));
            if(pick){
                String id=string(n,"uuid",string(props,"id",""));
                var controls=markers.subList(firstControl,markers.size()).stream().filter(a->a.type().equals("switch")).toList();
                var item=new Item(id,label,firstLight,lightViews,controls);
                if(!id.isEmpty())for(int i=firstPart;i<group.parts.size();i++)items.putIfAbsent(group.parts.get(i),item);
            }
            return;
        }
        boolean head=flag(n,"isItemDisplay");
        if(!head&&!flag(n,"isBlockDisplay"))return;
        String item=string(obj(n,"itemState"),"name",string(n,"name","").split("\\[",2)[0]);
        if(head&&item.startsWith("custom:")){
            var model=paint.models.get(item);
            if(model==null)throw new IOException("Missing BDE model "+item);
            boolean glow=Double.parseDouble(string(n,"emissiveIntensity","0"))>0;
            for(var cube:model.cubes()){
                if(++elements>200000)throw new IOException("Too many model parts");
                Vec3[] pts=new Vec3[8];AABB box=null;
                for(int k=0;k<8;k++){
                    var v=cube.points()[k];
                    var p=transform(m,v.x,v.y,v.z);
                    pts[k]=p;
                    box=box==null?new AABB(p,p):box.minmax(new AABB(p,p));
                }
                var part=new Part(box,"minecraft:block/stone",model.skin(),pts,circuit,solid,glow?lamp:null,cube.uv());
                group.parts.add(part);
                if(solid&&(item.startsWith("custom:s12_snow")||item.startsWith("custom:s12_firn")||item.startsWith("custom:s12_tundra")||item.startsWith("custom:s12_42_ground")))snowParts.add(part);
            }
            return;
        }
        double u=head?-.25:0,v=head?-.5:0,w=head?.25:1;
        Vec3[] corners=new Vec3[8];
        AABB box=null;
        for(int k=0;k<8;k++){
            var p=transform(m,(k&4)>0?w:u,(k&2)>0?(head?0:1):v,(k&1)>0?w:u);
            corners[k]=p;
            AABB point=new AABB(p,p);
            box=box==null?point:box.minmax(point);
        }
        String tex="minecraft:block/"+string(obj(n,"defaultBlockState"),"name","stone").replace("minecraft:","");
        int skin=head?Integer.parseInt(string(n,"paintTexture",string(obj(n,"defaultTextureValue"),"paintTexture","-1"))):-1;
        if(skin>=paint.count)throw new IOException("Missing skin "+skin);
        group.parts.add(new Part(box,tex,skin,corners,circuit,solid,
            skin>=0&&Double.parseDouble(string(n,"emissiveIntensity","0"))>0?lamp:null,null));
    }
    // Sweep the player cylinder vertically in each door’s local coordinates.
    final Set<Part> snowParts=Collections.newSetFromMap(new IdentityHashMap<>());
    record Gap(double floor,double ceiling,boolean snow){}
    Gap gap(double x,double z,double stepTop){
        Part ground=null;
        double floor=snow.height(x,z),ceiling=Double.POSITIVE_INFINITY;
        if(floor>stepTop+.0001)return new Gap(Double.NEGATIVE_INFINITY,floor,false);
        for(var g:groups){
            if(g.rocker!=null)continue;
            Vec3 v=g.local(new Vec3(x,0,z),g.progress);
            for(var p:g.parts){
                AABB b=p.box;
                if(!p.solid||v.x<b.minX-.22||v.x>b.maxX+.22||v.z<b.minZ-.22||v.z>b.maxZ+.22)continue;
                double dx=Math.max(0,Math.max(b.minX-v.x,v.x-b.maxX));
                double dz=Math.max(0,Math.max(b.minZ-v.z,v.z-b.maxZ));
                if(dx*dx+dz*dz>=.0484||snow.terrain(p.skin))continue;
                if(b.maxY<=stepTop+.0001){if(b.maxY>floor){floor=b.maxY;ground=p;}}
                else ceiling=Math.min(ceiling,b.minY);
            }
        }
        return new Gap(floor,ceiling,ground==null?Double.isFinite(floor):snowParts.contains(ground)||ground.texture.contains("snow"));
    }
    double spawnY(){return spawn==null?0:spawn.pos().y;}
    // Consider support under the whole player cylinder and reject buried surfaces.
    Gap landing(double x,double z,double expected){
        if(!Double.isFinite(expected))return null;
        var heights=new TreeSet<Double>();
        double surfaceY=snow.height(x,z);
        if(Math.abs(surfaceY-expected)<1.9)heights.add(surfaceY);
        for(var p:building.parts){
            var b=p.box;
            if(p.solid&&!snow.terrain(p.skin)&&x>=b.minX&&x<=b.maxX&&z>=b.minZ&&z<=b.maxZ&&Math.abs(b.maxY-expected)<1.9)
                heights.add(b.maxY);
        }
        Gap best=null;
        double score=Double.POSITIVE_INFINITY;
        for(double top:heights){
            var gap=gap(x,z,top+.035);
            double diff=Math.abs(gap.floor-expected);
            if(gap.ceiling-gap.floor>=1.17-.0001&&diff<score){
                best=gap;score=diff;
            }
        }
        return best;
    }
    // Retract the light before a wall or a rotating door crosses the hand.
    Vector3f safeLens(Vector3f eye,Vector3f lens){
        var a=new Vec3(eye.x,eye.y,eye.z);
        var b=new Vec3(lens.x,lens.y,lens.z);
        double length=a.distanceTo(b),nearest=Math.min(length,snow.hit(a,b.subtract(a).normalize(),length));
        for(Group g:groups){
            Vec3 from=g.local(a,g.progress),to=g.local(b,g.progress);
            var bounds=new AABB(from,to).inflate(.055);
            for(Part p:g.parts){
                if(!p.box.intersects(bounds)||snow.terrain(p.skin)||p.texture.endsWith("/glass"))continue;
                var box=p.box.inflate(.05);
                if(box.contains(from))return new Vector3f(eye);
                var hit=box.clip(from,to);
                if(hit.isPresent())nearest=Math.min(nearest,from.distanceTo(hit.get()));
            }
        }
        return new Vector3f(eye).lerp(lens,(float)(nearest/Math.max(.0001,length)));
    }
    boolean visible(Vec3 eye,Vec3 point){
        if(Double.isFinite(snow.hit(eye,point.subtract(eye).normalize(),eye.distanceTo(point))))return false;
        for(Group g:groups){
            Vec3 from=g.local(eye,g.progress),to=g.local(point,g.progress);
            var bounds=new AABB(from,to).inflate(.001);
            for(Part p:g.parts)if(p.box.intersects(bounds)&&!snow.terrain(p.skin)&&p.box.clip(from,to).isPresent())return false;
        }
        return true;
    }
    Group aim(Vec3 eye,Vec3 dir,double range){
        cookware="";radiator=-1;double reach=range;range=Math.max(2.25,range);
        readingPart=null;reading=null;aimed=null;surface=null;double best=range*range;Group hit=null;
        for(Group g:groups){
            Vec3 from=g.local(eye,g.progress),to=g.local(eye.add(dir.scale(range)),g.progress);
            var bounds=new AABB(from,to).inflate(.001);
            for(var part:g.parts){
                if(!part.box.intersects(bounds)||snow.terrain(part.skin))continue;
                var p=part.box.clip(from,to);
                if(p.isPresent()&&p.get().distanceToSqr(from)<best){
                    best=p.get().distanceToSqr(from);hit=g;cookware=meals.getOrDefault(part,"");radiator=heating.surfaces.getOrDefault(part,-1);aimed=items.get(part);reading=papers.get(part);readingPart=reading==null?null:part;
                    surface=(g==building||g.fixture!=null&&g.fixture.action.equals("desk"))&&Math.abs(p.get().y-part.box.maxY)<.0001&&dir.y<0?p.get():null;
                }
            }
        }
        // Resolve the visible snow rather than the bounding box of an entire slope.
        double snowHit=snow.hit(eye,dir,Math.sqrt(best));
        if(Double.isFinite(snowHit)){
            surface=eye.add(dir.scale(snowHit));best=snowHit*snowHit;hit=building;
            cookware="";radiator=-1;aimed=null;reading=null;readingPart=null;
        }
        distance=hit==null?Double.NaN:Math.sqrt(best);
        if(distance>reach){cookware="";radiator=-1;aimed=null;surface=null;return null;}
        if(radiator>=0)return null;
        if(hit instanceof Machinery.Drive d&&d.interactive())return d;
        if(hit instanceof Machinery.Pump)return hit;
        if(hit instanceof RecorderBody.Control)return hit;
        return hit==building||hit!=null&&(hit.rocker!=null||hit.motion!=null)?null:hit;
    }
    // Corner indices use X,Y,Z bits. Faces follow the BDE head skin regions.
    static final int[][] F={{6,7,5,4,0,8},{3,2,0,1,16,8},{2,6,7,3,8,0},
        {1,5,4,0,16,0},{7,3,1,5,24,8},{2,6,4,0,8,8}};
    static int channel(double n){return (int)Math.round(127.5+127.5*n);}
    int emitter(String id){
        if(!circuits.contains(id))circuits.add(id);
        return circuits.indexOf(id);
    }
    void bake(Group g){
        if(g.parts.stream().noneMatch(p->!p.texture.endsWith("/glass")))return;
        var sprites=Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
        BufferBuilder buf=new BufferBuilder(Math.min(3200000,Math.max(8192,g.parts.size()*128)));
        buf.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
        for(Part p:g.parts){
            if(p.texture.endsWith("/glass")||snow.refined(p))continue;
            var sprite=sprites.apply(new ResourceLocation(p.texture));
            Vec3[] points=p.corners;
            // Alpha codes 60..119 select emissive painted surfaces. 254 is ordinary paint.
            int alpha=snow.frozen(p.skin)?252:snow.snow(p.skin)?253:p.skin<=-130?-p.skin:p.emitter!=null&&lampIndices.containsKey(p.emitter)?60+lampIndices.get(p.emitter):p.skin>=0?254:p.texture.endsWith("/sea_lantern")?emitter(p.circuit):p.texture.endsWith("/iron_block")||p.texture.endsWith("/copper_block")?251:255;
            for(int f=0;f<6;f++){
                if(p.uv!=null&&p.uv[f]==null)continue;
                int[] face=F[f];
                Vec3 a=points[face[0]];
                Vec3 n=points[face[1]].subtract(a).cross(points[face[3]].subtract(a)).normalize();
                if(n.dot(a.subtract(p.box.getCenter()))<0)n=n.scale(-1);
                for(int j=0;j<4;j++){
                    var xyz=points[face[j]];
                    double y=xyz.y;
                    if(p.uv==null&&y==0&&p.box.minY==0&&p.box.maxY>.06&&g==building)y=-.045;
                    int u=j==1||j==2?1:0,v=j>=2?1:0;
                    float s,t;
                    if(p.uv!=null){
                        int bits=face[j],xx=bits>>2,yy=(bits>>1)&1,zz=bits&1;
                        int du=switch(f){case 0->1-zz;case 1->zz;case 5->1-xx;default->xx;};
                        int dv=switch(f){case 2->zz;case 3->1-zz;default->1-yy;};
                        var rect=p.uv[f];
                        s=paint.modelU(p.skin,rect[2*du]);
                        t=paint.modelV(p.skin,rect[2*dv+1]);
                    }else if(p.skin>=0){
                        s=(paint.left[p.skin]+face[4]+.5f+7*u)/paint.width;
                        t=(paint.top[p.skin]+face[5]+.5f+7*v)/paint.height;
                    }else{
                        s=sprite.getU(.01+15.98*u);t=sprite.getV(.01+15.98*v);
                    }
                    buf.vertex(xyz.x,y,xyz.z).uv(s,t).color(channel(n.x),channel(n.y),channel(n.z),alpha).endVertex();
                }
            }
        }
        if(g==building)snow.emit((point,n,u,v)->buf.vertex(point.x,point.y,point.z).uv(u,v)
            .color(channel(n.x),channel(n.y),channel(n.z),253).endVertex());
        g.mesh=new VertexBuffer(VertexBuffer.Usage.STATIC);
        g.mesh.bind();g.mesh.upload(buf.end());VertexBuffer.unbind();
        buf.begin(VertexFormat.Mode.DEBUG_LINES,DefaultVertexFormat.POSITION);
        int lines=0;
        for(Part p:g.parts){
            if(!p.solid||p.box.minY>1.82)continue;
            AABB b=p.box.inflate(.002);
            for(int k=0;k<8;k++)for(int bit=1;bit<=4;bit*=2)if((k&bit)==0){
                for(int j:new int[]{k,k|bit})
                    buf.vertex((j&4)>0?b.maxX:b.minX,(j&2)>0?b.maxY:b.minY,(j&1)>0?b.maxZ:b.minZ).endVertex();
                lines++;
            }
        }
        if(lines>0){
            g.outline=new VertexBuffer(VertexBuffer.Usage.STATIC);
            g.outline.bind();g.outline.upload(buf.end());VertexBuffer.unbind();
        }else buf.endOrDiscardIfEmpty();
    }

    final Map<String,Double> starting=new HashMap<>();
    void toggle(String id){
        if(off.remove(id))starting.put(id,0.);
        else{off.add(id);starting.remove(id);}
    }
    void advance(double dt){
        starting.replaceAll((id,t)->t+dt);
        starting.values().removeIf(t->t>=1.);
        for(Group g:groups)if(g.rocker!=null){
            double step=dt/.095;
            g.progress=off.contains(g.rocker)?Math.max(0,g.progress-step):Math.min(1,g.progress+step);
        }
    }
    void prepare(){
        for(Group g:groups){
            if(g.rocker!=null)g.progress=off.contains(g.rocker)?0:1;
            bake(g);
        }
        try{lighting=new Lighting(this);}catch(Exception e){throw new IllegalStateException(e);}
    }
    void draw(Matrix4f view,Matrix4f proj,double brightness){
        lighting.draw(groups,view,proj,brightness);
    }
    public void close(){
        if(strip!=null)strip.close();
        paper.close();water.close();hand.close();leftRadio.close();labels.close();tablet.close();pc.close();
        if(lighting!=null)lighting.close();
        for(Group g:groups){if(g.mesh!=null)g.mesh.close();if(g.outline!=null)g.outline.close();}
    }
}

