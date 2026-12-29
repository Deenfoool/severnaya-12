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
        boolean recorder(){return number<0;}
        boolean drum(){return number==-56||number==-59;}
        int channel(){return number<=-59?1:0;}
        boolean interactive(){
            if(recorder())return true;
            int n=number;
            return n==13||n==14||n>=19&&n<=21||n==23||n==76||n>=31&&n<=60&&(n-25)%12>=6;
        }
        @Override Vec3 local(Vec3 p,double t){
            var v=back.transformPosition(new Vector3f((float)p.x,(float)p.y,(float)p.z));
            return new Vec3(v.x,v.y,v.z);
        }
        void move(double target,double dt){
            boolean spin=number==9||number==15||recorder()&&!glass;
            value+=dt==0||spin?target-value:(target-value)*(-Math.expm1(-dt*(button?28:7)));
            float a=(float)(amount*value);
            motion.set(basis);
            if(number==-57||number==-60){
                // Local pivot is 29 mm above the chart centre. Keep the nib on the paper.
                float dy=(float)(-.029+.37*(target-.5));
                motion.translate((float)(Math.sqrt(.489*.489-dy*dy)-.489),0,0).rotateZ((float)-Math.asin(dy/.489));
            }else if(number==75)motion.scale(1,(float)Math.max(.001,value),1);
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
                case -58,-61 -> w.log.open[d.channel()]?1:0;
                case -56,-59 -> ((seconds+11760)%86400)/86400;
                case -57,-60 -> RecorderLog.scale(d.channel(),w.log.live[d.channel()]);
                default -> diesel.position(d.number);
            };
            d.move(v,dt);
            if((d.number==-57||d.number==-60)&&w.log.lifted[d.channel()]){
                d.motion.translateLocal(-.021f*d.basis.m20(),-.021f*d.basis.m21(),-.021f*d.basis.m22());
                d.motion.invert(d.back);
            }
        }
    }
    // Local dimensions in metres. Geometry follows the BDE desk or recorder in the editor.
    static void box(Scene.Group group,double[] m,String paint,double x,double y,double z,double w,double h,double depth){
        Vec3[] p=new Vec3[8];
        for(int i=0;i<8;i++)p[i]=LevelData.transform(m,x+((i&4)-2)*w/4,y+((i&2)-1)*h/2,z+((i&1)-.5)*depth);
        group.parts.add(new Scene.Part(Carry.bounds(p),"minecraft:block/"+paint,-1,p,"main",false,null,null));
    }
    static void mechanism(Drive d,double[] m){
        if(!d.drum()){
            box(d,m,"cut_copper",-.227,0,-.004,.455,.014,.013);
            box(d,m,"iron_block",-.458,0,-.004,.064,.008,.009);
            box(d,m,d.channel()==0?"red_concrete":"blue_concrete",-.487,0,.001,.012,.008,.012);
            box(d,m,"black_concrete",.041,0,-.005,.087,.021,.024);
            box(d,m,"gold_block",0,0,-.022,.03,.03,.012);
            return;
        }
        // Continuous 40-sided writing surface with retaining rings and a winding key.
        for(int i=0;i<40;i++){
            double a=2*Math.PI*i/40,s=Math.sin(a),c=Math.cos(a);
            double[] frame=m.clone();
            for(int j=0;j<12;j+=4){
                frame[j]=m[j]*c-m[j+2]*s;
                frame[j+2]=m[j]*s+m[j+2]*c;
            }
            box(d,frame,"smooth_sandstone",0,-.011,-.19,.0306,.407,.008);
            for(double y:new double[]{-.226,.204})
                box(d,frame,"gray_concrete",0,y,-.101,.0318,.026,.200);
        }
        box(d,m,"iron_block",0,.234,0,.044,.036,.044);
        box(d,m,"cut_copper",0,.259,0,.112,.018,.024);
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
