package bdengine;

import bdengine.LevelData.Marker;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;

final class Machinery {
    final Diesel diesel=new Diesel();
    final List<Drive> drives=new ArrayList<>();
    static final class Pump extends Scene.Group {}
    static Pump pump(double[] m){
        var pump=new Pump();
        box(pump,m,"gray_concrete",-.61,1.56,-.77,.16,.17,.07);
        box(pump,m,"green_concrete",-.61,1.56,-.82,.095,.095,.048);
        return pump;
    }

    static final class Drive extends Scene.Group {
        final Matrix4f basis=new Matrix4f(),inverse,back=new Matrix4f();
        final int number;
        final boolean glass,button,indicator;
        final String name,axis;
        final float amount;
        double value;
        Drive(Marker a,int n){
            number=n;name=a.name();glass=n==-58||n==-61;
            indicator=n>=25&&n<=54&&(n-25)%12<6&&n%2==0;
            axis=a.get("axis","");amount=a.number("outputMax",0);
            button=a.get("mode","").equals("translate");
            motion=new Matrix4f();
            for(int i=0;i<4;i++)for(int j=0;j<4;j++)basis.set(j,i,(float)a.parent()[i*4+j]);
            basis.determineProperties();
            inverse=new Matrix4f(basis).invert();
        }
        boolean interactive(){
            int n=number;
            return n==13||n==14||n>=19&&n<=21||n==23||n==76||n>=31&&n<=60&&(n-25)%12>=6;
        }
        @Override Vec3 local(Vec3 p,double t){
            var v=back.transformPosition(new Vector3f((float)p.x,(float)p.y,(float)p.z));
            return new Vec3(v.x,v.y,v.z);
        }
        void move(double target,double dt){
            boolean spin=number==9||number==15||number==-56||number==-59;
            value+=dt==0||spin?target-value:(target-value)*(-Math.expm1(-dt*(button?28:7)));
            float a=(float)(amount*value);
            motion.set(basis);
            if(number==75)motion.scale(1,(float)Math.max(.001,value),1);
            else if(button)motion.translate(0,0,a);
            else switch(axis){
                case "x" -> motion.rotateX(a);
                case "y" -> motion.rotateY(a);
                case "z" -> motion.rotateZ(a);
            }
            motion.mul(inverse);
            if(interactive())motion.invert(back);
        }
    }

    Drive bind(Marker marker){
        String key=marker.get("id","");
        int n;
        if(key.startsWith("gen36_")&&key.length()==9){
            n=parse(key.substring(6));
            if(!(n>=9&&n<=60||n==75||n==76))return null;
        }else if(key.startsWith("obs_")){
            n=-parse(key.substring(4));
            if(n > -56 || n < -61)return null;
        }else return null;
        var d=new Drive(marker,n);
        drives.add(d);
        return d;
    }
    private static int parse(String key){
        try{return Integer.parseInt(key);}catch(NumberFormatException e){return 0;}
    }
    void update(double seconds,double dt,Weather w){
        diesel.tick(dt);
        for(Drive d:drives){
            double v=switch(d.number){
                case -58,-61 -> 0;
                case -56,-59 -> (seconds%86400)/86400;
                case -57 -> (w.pressure-1007)/22;
                case -60 -> (w.temperature+25)/12;
                default -> diesel.position(d.number);
            };
            d.move(v,dt);
        }
    }
    // Local dimensions in metres. Geometry follows the BDE desk or recorder in the editor.
    static void box(Scene.Group group,double[] m,String paint,double x,double y,double z,double w,double h,double depth){
        Vec3[] p=new Vec3[8];
        for(int i=0;i<8;i++)p[i]=LevelData.transform(m,x+((i&4)-2)*w/4,y+((i&2)-1)*h/2,z+((i&1)-.5)*depth);
        group.parts.add(new Scene.Part(Carry.bounds(p),"minecraft:block/"+paint,-1,p,"main",false,null,null));
    }
    static void recorders(Scene.Group group,double[] m){
        for(double x:new double[]{-.649,.649}){
            box(group,m,"iron_block",x-.221,1.29,-.396,.033,.565,.033);
            box(group,m,"gray_concrete",x+.267,1.285,-.494,.029,.438,.03);
            box(group,m,"cut_copper",x+.264,1.314,-.548,.035,.035,.125);
            box(group,m,"light_gray_concrete",x+.267,1.314,-.615,.057,.057,.014);
            box(group,m,"black_concrete",x+.267,1.314,-.625,.023,.009,.006);
            for(int j=0;j<2;j++){
                double a=x+(j==0?-.3:.3);
                box(group,m,"gray_concrete",a,1.579,-.657,.114,.028,.03);
                box(group,m,"iron_block",a,1.579,-.672,.062,.015,.011);
            }
            for(int j=0;j<13;j++)
                box(group,m,"cut_copper",x+.4,1.066+.034*j,-.531,j%3==0?.058:.028,.005,.01);
        }
    }
}
