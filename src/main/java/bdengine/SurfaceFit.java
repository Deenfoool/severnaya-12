package bdengine;

import java.util.*;
import net.minecraft.world.phys.Vec3;
import bdengine.Scene.Part;
import static java.lang.Math.*;

/** Seat parts in rest space, before meshes, pickup models and collision are built. */
final class SurfaceFit {
    static final double PAPER=.1/16;
    Part rail;
    private static final Set<String> BOUND=Set.of("desktop","board","mag1","mag2","mag3","climate",
        "log","radio","archive","directory","survey","engine","chief","dossier","service","handover","diary");
    private record Pointer(String id,Vec3 center,Vec3 axis,int layer,List<Part> parts){}
    private final List<Pointer> pointers=new ArrayList<>();
    private final Set<Part> moving=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Part,Part> fitted=new IdentityHashMap<>();
    private final List<Part> supports=new ArrayList<>();

    void track(LevelData.Marker a,List<Part> parts){
        if(parts.isEmpty()||!"z".equals(a.get("axis","")))return;
        String id=a.get("id",""),signal=a.get("signal",a.name());
        int layer=switch(signal){
            case "hour","Часовая стрелка","Часовая" -> 0;
            case "minute","Минутная стрелка","Минутная" -> 1;
            case "second","Секундная" -> 2;
            default -> -1;
        };
        if(layer<0&&!a.name().startsWith("Стрелка")&&!id.endsWith("_needle")&&
            !Set.of("obs_025","obs_032","obs_039","obs_046","obs_079").contains(id))return;
        double[] m=a.parent();
        Vec3 axis=new Vec3(m[2],m[6],m[10]).normalize();
        pointers.add(new Pointer(id,a.pos(),axis,layer,List.copyOf(parts)));
        moving.addAll(parts);
    }

    // Test the actual parallelogram, not its world-aligned bounding box.
    static boolean contains(Vec3 a,Vec3 b,Vec3 q){
        double ab=a.dot(b),aa=a.lengthSqr(),bb=b.lengthSqr(),det=aa*bb-ab*ab;
        if(det<1e-14)return false;
        double u=(q.dot(a)*bb-q.dot(b)*ab)/det,v=(q.dot(b)*aa-q.dot(a)*ab)/det;
        return u>=-.001&&u<=1.001&&v>=-.001&&v<=1.001;
    }
    private double support(Vec3 origin,Vec3 axis,double limit,double minWidth,boolean down){
        double best=Double.NaN;
        for(var part:supports){
            var box=part.box();
            if(box.maxX<origin.x-limit||box.minX>origin.x+limit||box.maxY<origin.y-limit||
                box.minY>origin.y+limit||box.maxZ<origin.z-limit||box.minZ>origin.z+limit)continue;
            var pts=part.corners();
            for(var face:Scene.F){
                Vec3 p=pts[face[0]],a=pts[face[1]].subtract(p),b=pts[face[3]].subtract(p);
                if(min(a.lengthSqr(),b.lengthSqr())<minWidth*minWidth)continue;
                if(abs(a.dot(axis))>.0001||abs(b.dot(axis))>.0001)continue;
                double z=p.subtract(origin).dot(axis);
                if(abs(z)>=limit||down&&z>=0||abs(z)<.00001)continue;
                // Reject the far side of the supporting solid.
                if(box.getCenter().subtract(p).dot(axis)*z<=0)continue;
                if(!contains(a,b,origin.subtract(p)))continue;
                best=z;limit=abs(z);
            }
        }
        return best;
    }
    private static double depth(Part p,Vec3 axis){
        double d=0;
        var center=p.box().getCenter();
        for(Vec3 v:p.corners())d=max(d,abs(v.subtract(center).dot(axis)));
        return d*2;
    }
    private void seat(Part p,Vec3 axis,double shift,double ratio){
        var pts=p.corners().clone();
        var center=p.box().getCenter();
        for(int i=0;i<8;i++){
            double local=pts[i].subtract(center).dot(axis);
            pts[i]=pts[i].add(axis.scale(shift+local*(ratio-1)));
        }
        fitted.put(p,new Part(Carry.bounds(pts),p.texture(),p.skin(),pts,p.circuit(),p.solid(),p.emitter(),p.uv()));
    }
    private void sheet(Scene scene,Part p,String doc){
        if(BOUND.contains(doc))return;
        Vec3[] v=p.corners();
        Vec3 axis=null;
        double thick=.031;
        for(int k:new int[]{1,2,4}){
            Vec3 edge=v[k].subtract(v[0]);
            if(edge.length()<=thick){axis=edge.normalize();thick=edge.length();}
        }
        if(axis==null||thick<.0001)return;
        int broad=0;
        for(int k:new int[]{1,2,4})if(v[k].distanceTo(v[0])>=.10)broad++;
        if(broad!=2)return;
        var center=p.box().getCenter();
        boolean flat=abs(axis.y)>.7;
        if(flat&&axis.y<0)axis=axis.scale(-1);
        // The teletype feeds paper through the roller near its lower edge.
        if(doc.equals("teletype")){
            Vec3 out=axis.scale(-1);
            Vec3 probe=center.add(out.scale(.025)).add(new Vec3(0,-.148,0));
            double d=support(probe,out,.065,.035,true);
            if(Double.isFinite(d)){
                seat(p,out,.025+d+PAPER/2,PAPER/thick);
                scene.inkSide.put(fitted.get(p),out);
                return;
            }
        }
        double z=support(center,axis,flat?.085:.26,.065,flat);
        if(!Double.isFinite(z))return;
        var normal=axis.scale(-signum(z));
        double back=-abs(z);
        seat(p,normal,back+PAPER/2, PAPER/thick);
        scene.inkSide.put(fitted.get(p),normal);
        if(rail!=null&&doc.equals("thermograph")){
            double offset=rail.box().getCenter().subtract(center).dot(normal);
            seat(rail,normal,back+depth(rail,normal)*.5-offset,1);
        }
        // Keep pins on top of the new paper layer. Several rooms reuse document IDs.
        for(var entry:scene.papers.entrySet()){
            Part pin=entry.getKey();
            if(pin==p||!doc.equals(entry.getValue())||pin.box().getSize()>.065)continue;
            var delta=pin.box().getCenter().subtract(center);
            if(abs(delta.dot(normal))>.05||!p.box().inflate(.045).contains(pin.box().getCenter()))continue;
            seat(pin,normal,back+PAPER+depth(pin,normal)*.5-delta.dot(normal),1);
        }
    }
    private void pointer(Pointer hand){
        Vec3 c=hand.center,n=hand.axis;
        double z=support(c,n,.105,.05,false);
        if(!Double.isFinite(z))return;
        Vec3 out=n.scale(-signum(z));
        double front=-abs(z);
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        for(var p:hand.parts)for(var v:p.corners()){
            double d=v.subtract(c).dot(out);min=Math.min(d,min);max=Math.max(d,max);
        }
        double size=max-min;
        if(size<1e-6)return;
        double ratio=Math.min(1,(hand.layer<0?.005:.0025)/size);
        double base=front+.00065+Math.max(0,hand.layer)*.00315;
        for(var p:hand.parts){
            double d=p.box().getCenter().subtract(c).dot(out);
            seat(p,out,base+(d-min)*ratio-d,ratio);
        }
        // Separate trim discs in the observation panel and hall are baked into the housing.
        if(hand.layer>0||!(hand.id.startsWith("obs_")||hand.id.equals("hall_056")))return;
        double top=front+(hand.layer<0?.005:.009);
        for(Part p:supports){
            var box=p.box();
            if(box.getSize()>.053)continue;
            Vec3 d=box.getCenter().subtract(c);
            double axial=d.dot(out);
            if(axial<.013||axial>.035||d.subtract(out.scale(axial)).lengthSqr()>.034*.034)continue;
            double thickness=depth(p,out);
            if(thickness<.01)continue;
            seat(p,out,top-axial,.008/thickness);
        }
    }
    private static <T> void replace(Map<Part,T> map,Part old,Part moved){
        T value=map.remove(old);
        if(value!=null)map.put(moved,value);
    }
    void apply(Scene scene){
        for(var g:scene.groups)for(Part p:g.parts){
            if(moving.contains(p)||p.texture().endsWith("/glass"))continue;
            var doc=scene.papers.get(p);
            if(doc==null||BOUND.contains(doc))supports.add(p);
        }
        for(var entry:scene.papers.entrySet())sheet(scene,entry.getKey(),entry.getValue());
        for(var hand:pointers)pointer(hand);
        for(var g:scene.groups)g.parts.replaceAll(p->fitted.getOrDefault(p,p));
        fitted.forEach((p,q)->{
            replace(scene.items,p,q);replace(scene.papers,p,q);replace(scene.originals,p,q);
        });
    }
}
