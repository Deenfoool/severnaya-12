package bdengine;

import java.util.*;
import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;
import static bdengine.Scene.Part;

/** Station terrain in world metres. Display quads use the 0–2 diagonal, including for contact. */
final class SnowRelief {
    private static double smooth(double t){t=min(1,max(0,t));return t*t*(3-2*t);}
    private static double clear(double x,double z,double w,double d){
        return smooth(hypot(max(0,abs(x)-w),max(0,abs(z)-d))/5);
    }
    static double mound(double x,double z){
        // Blend to the original slopes at the perimeter of the level station apron.
        double mask=smooth(min(min(x+46,78-x),min(z+47,63-z))/8);
        if(mask==0)return 0;
        mask*=clear(x-14,z-10,15.5,11)*clear(x-20,z-40,7,7.5)
            *clear(x-21,z-27,6,7)*clear(x-55,z-10,28,5.5)*clear(x-65,z-10,11,12);
        // Preserve the zero planes of the three measuring staffs, including their moving snow plates.
        mask*=clear(x-4,z+26,2,2)*clear(x-13,z+32,2,2)*clear(x-20,z+23,2,2);
        double u=x+.19*z+2.7*sin(z*.081),v=z-.22*x+1.6*sin(.14*x);
        double swell=.5+.27*sin(.19*v+.6*cos(.11*u))+.23*cos(.13*u+.07*v);
        double ridge=.5+.5*sin(.59*v+.51*sin(.23*u)+.19*cos(.44*v));
        return mask*(.48*swell*swell+.19*ridge*ridge*(.72+.28*cos(.32*u)));
    }
    static double lift(double x,double z,double depth){
        // A shared world-space function keeps adjacent strips joined and the skirt buried.
        double space=clear(x-14,z-10,14.4,9.9)*clear(x-20,z-40,5.8,6.1);
        double gain=.36+space*(.34+.09*sin(.24*x+.15*z));
        double lane=smooth((abs(x-19.85)-.47)/.68);
        double approach=smooth((abs(z-10.23)-.58)/.6);
        if(z>24&&z<35)gain*=lane;
        if(x>30&&x<54)gain*=approach;
        return min(.64,max(0,depth)*gain);
    }
    private final BitSet ground=new BitSet(),banks=new BitSet(),ice=new BitSet();
    private final Set<Part> refined=Collections.newSetFromMap(new IdentityHashMap<>());
    boolean terrain(int skin){return skin>=0&&(ground.get(skin)||banks.get(skin)||ice.get(skin));}
    boolean frozen(int skin){return skin>=0&&ice.get(skin);}
    boolean snow(int skin){return skin>=0&&(ground.get(skin)||banks.get(skin));}
    boolean refined(Part p){return refined.contains(p);}
    // The top face may be sheared. Project onto its two local axes before interpolating.
    private record Face(Vec3 a,Vec3 b,Vec3 c,Vec3 d,double det){
        Face(Vec3 a,Vec3 b,Vec3 c,Vec3 d){
            this(a,b,c,d,(b.x-a.x)*(d.z-a.z)-(b.z-a.z)*(d.x-a.x));
        }
        double height(double x,double z){
            double u=((x-a.x)*(d.z-a.z)-(z-a.z)*(d.x-a.x))/det;
            double v=((z-a.z)*(b.x-a.x)-(x-a.x)*(b.z-a.z))/det;
            if(min(u,v)<-1e-7||max(u,v)>1.0000001)return Double.NEGATIVE_INFINITY;
            return a.y+(b.y-a.y)*u+(d.y-a.y)*v+min(u,v)*(a.y+c.y-b.y-d.y);
        }
    }
    private static final class Grid {
        private final Map<Integer,List<Face>> bins=new HashMap<>();
        static int bin(double x){return (int)floor(x/2);}
        static int key(int i,int j){return (i<<16)|(j&65535);}
        void add(Vec3 a,Vec3 b,Vec3 c,Vec3 d){
            Face f=new Face(a,b,c,d);
            if(abs(f.det)<1e-10)return;
            int x0=bin(min(min(a.x,b.x),min(c.x,d.x))),x1=bin(max(max(a.x,b.x),max(c.x,d.x)));
            int z0=bin(min(min(a.z,b.z),min(c.z,d.z))),z1=bin(max(max(a.z,b.z),max(c.z,d.z)));
            for(int i=x0;i<=x1;i++)for(int j=z0;j<=z1;j++)
                bins.computeIfAbsent(key(i,j),k->new ArrayList<>()).add(f);
        }
        double at(double x,double z){
            var faces=bins.get(key(bin(x),bin(z)));
            double top=Double.NEGATIVE_INFINITY;
            if(faces!=null)for(var f:faces)top=max(top,f.height(x,z));
            return top;
        }
    }
    private final Grid floor=new Grid();
    double height(double x,double z){return floor.at(x,z);}
    double hit(Vec3 eye,Vec3 dir,double limit){
        if(ground.isEmpty())return Double.POSITIVE_INFINITY;
        for(double d=.08;d<limit+.08;d+=.08){
            double hi=min(d,limit);
            if(eye.y+dir.y*hi>height(eye.x+dir.x*hi,eye.z+dir.z*hi))continue;
            double lo=d-.08;
            for(int i=0;i<8;i++){
                double mid=(lo+hi)*.5;
                if(eye.y+dir.y*mid>height(eye.x+dir.x*mid,eye.z+dir.z*mid))lo=mid;
                else hi=mid;
            }
            return hi;
        }
        return Double.POSITIVE_INFINITY;
    }
    private record Vertex(Vec3 pos,Vec3 normal,float u,float v){}
    private final List<Vertex> mesh=new ArrayList<>();
    interface Sink {void emit(Vec3 pos,Vec3 normal,float u,float v);}
    void emit(Sink sink){for(var v:mesh)sink.emit(v.pos,v.normal,v.u,v.v);}
    private void refine(Part p,LevelData data,double[][] relief){
        Vec3 a=p.corners()[2],c=p.corners()[7];
        int w=(int)round(c.x-a.x),l=(int)round(c.z-a.z);
        Vertex[][] grid=new Vertex[w+1][l+1];
        float[] uv=p.uv()[2];
        for(int i=0;i<=w;i++)for(int j=0;j<=l;j++){
            int x=(int)round(a.x)+i+46,z=(int)round(a.z)+j+47;
            var point=new Vec3(a.x+i,a.y+relief[x][z],a.z+j);
            var n=new Vec3(relief[max(0,x-1)][z]-relief[min(124,x+1)][z],2,
                relief[x][max(0,z-1)]-relief[x][min(110,z+1)]).normalize();
            grid[i][j]=new Vertex(point,n,data.modelU(p.skin(),uv[0]+(uv[2]-uv[0])*i/w),
                data.modelV(p.skin(),uv[1]+(uv[3]-uv[1])*j/l));
            if(i==0||j==0)continue;
            Vertex aa=grid[i-1][j-1],bb=grid[i][j-1],cc=grid[i][j],dd=grid[i-1][j];
            Collections.addAll(mesh,aa,bb,cc,dd);
            floor.add(aa.pos,bb.pos,cc.pos,dd.pos);
        }
        refined.add(p);
    }
    void build(Scene scene){
        var data=scene.paint;
        data.models.forEach((name,m)->{
            if(name.startsWith("custom:s12_42_ground"))ground.set(m.skin());
            if(name.startsWith("custom:s12_42_ice_"))ice.set(m.skin());
            if(name.startsWith("custom:s12_firn39_")||name.startsWith("custom:s12_snow40_"))banks.set(m.skin());
        });
        if(ground.isEmpty()){banks.clear();ice.clear();return;}
        double[][] relief=new double[125][111];
        for(int i=0;i<=124;i++)for(int j=0;j<=110;j++)relief[i][j]=mound(i-46,j-47);
        for(var marker:scene.markers){
            var q=marker.pos();
            for(int i=max(0,(int)q.x+42);i<=min(124,q.x+50);i++)
                for(int j=max(0,(int)q.z+43);j<=min(110,q.z+51);j++)
                    relief[i][j]*=smooth((hypot(i-46-q.x,j-47-q.z)-1.9)/2);
        }
        var original=new Grid();
        var parts=scene.building.parts;
        for(var p:parts){
            if(!terrain(p.skin())||banks.get(p.skin()))continue;
            var v=p.corners();
            original.add(v[2],v[6],v[7],v[3]);
            Vec3 a=v[2],c=v[7];
            if(ground.get(p.skin())&&a.x>=-46&&c.x<=78&&a.z>=-47&&c.z<=63&&
                c.x>a.x&&c.z>a.z&&abs(a.y-c.y)<1e-6&&abs(v[6].y-a.y)<1e-6&&
                abs(v[6].z-a.z)+abs(v[3].x-a.x)<1e-6&&
                abs(rint(a.x)-a.x)+abs(rint(a.z)-a.z)+abs(rint(c.x)-c.x)+abs(rint(c.z)-c.z)<1e-6)
                refine(p,data,relief);
            else floor.add(a,v[6],c,v[3]);
        }
        var moved=new ArrayList<Part>();
        for(int i=0;i<parts.size();i++){
            Part p=parts.get(i);
            if(p.skin()<0||!banks.get(p.skin()))continue;
            var v=p.corners().clone();
            for(int k:new int[]{2,6,7,3}){
                Vec3 q=v[k];
                double base=original.at(q.x,q.z);
                if(!Double.isFinite(base))continue;
                double rise=height(q.x,q.z)-base+lift(q.x,q.z,q.y-base);
                // Feather the inner toe of the workshop banks down to the ploughed track.
                if(q.z>24&&q.z<35&&abs(q.x-19.85)<1.15)
                    rise-=max(0,q.y-base)*(1-smooth((abs(q.x-19.85)-.47)/.68));
                v[k]=q.add(0,rise,0);v[k-2]=v[k-2].add(0,rise,0);
            }
            Part raised=new Part(Carry.bounds(v),p.texture(),p.skin(),v,p.circuit(),false,p.emitter(),p.uv());
            parts.set(i,raised);moved.add(raised);
        }
        // Never stack overlapping drifts on top of each other.
        for(var p:moved){
            var v=p.corners();floor.add(v[2],v[6],v[7],v[3]);
        }
    }
}
