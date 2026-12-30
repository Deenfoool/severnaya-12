package bdengine;

import bdengine.LevelData.Marker;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.List;

final class Machinery {
    final RecorderBody[] bodies=new RecorderBody[2];
    final Diesel diesel=new Diesel();
    final List<Drive> drives=new ArrayList<>();
    private final Scene scene;
    Machinery(Scene scene){this.scene=scene;}
    private Pump transferSwitch;
    static final class Pump extends Scene.Group {
        final Vector3f travel;
        double depth;
        Pump(double[] m){
            motion=new Matrix4f();
            travel=new Vector3f((float)m[2],(float)m[6],(float)m[10]).mul(.021f);
        }
        void update(double dt,boolean on){
            depth+=((on?1:0)-depth)*(dt==0?1:-Math.expm1(-dt*26));
            motion.translation(new Vector3f(travel).mul((float)depth));
        }
        @Override Vec3 local(Vec3 p,double t){
            return p.subtract(travel.x*depth,travel.y*depth,travel.z*depth);
        }
    }
    Pump pump(double[] m){
        var pump=transferSwitch=new Pump(m);
        box(scene.building,m,"gray_concrete",-.61,1.56,-.77,.16,.17,.07);
        box(pump,m,"green_concrete",-.61,1.56,-.82,.095,.095,.048);
        return pump;
    }

    static final class Drive extends Scene.Group {
        final Matrix4f basis=new Matrix4f(),inverse,back=new Matrix4f();
        final int number;
        final boolean glass,button,indicator;
        final String name,axis,channel;
        final float amount;
        double value;
        Drive(Marker a,int n){
            channel=a.get("channel","");number=n;name=a.name();glass=n==-58||n==-61;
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
            if(recorder()||number>=100)return true;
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
                float dy=(float)(.348*(target-.5));
                motion.translate((float)(.36-Math.sqrt(.36*.36-dy*dy)),0,0).rotateZ((float)Math.asin(dy/.36));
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
    void update(double seconds,double dt,Weather w){update(seconds,dt,w,1);}
    void update(double seconds,double dt,Weather w,double speed){
        int lamps=0;
        if(scene.lighting!=null){
            var lights=scene.lighting.lights;
            for(int i=0;i<lights.size();i++){
                var l=lights.get(i);
                if(l.kind()==0&&!scene.missingLights.get(i)&&!scene.relocated.containsKey(i)&&!scene.off.contains(l.group()))lamps++;
            }
        }
        double boiler=scene.heating.wheels[Heating.BOILER]==null?0:scene.heating.plant.requested();
        diesel.demand(lamps,scene.pc.active(),boiler);
        diesel.tick(dt,speed);
        scene.heating.update(scene,diesel,w,dt*speed,dt);
        if(transferSwitch!=null)transferSwitch.update(dt,diesel.transfer);
        for(Drive d:drives){
            double v=switch(d.number){
                case -58,-61 -> w.log.open[d.channel()]?1:0;
                case -56,-59 -> w.log.phase(d.channel());
                case -57,-60 -> w.log.range[d.channel()]<0?.5:w.log.scale(d.channel(),w.log.live[d.channel()]);
                default -> diesel.position(d.number);
            };
            if(!d.recorder()){
                double reading=diesel.reading(d.number);
                if(Double.isFinite(reading))scene.field.value(d.channel,reading);
            }
            d.move(v,dt);
            if((d.number==-57||d.number==-60)&&(w.log.taken[d.channel()]||!w.log.running(d.channel()))){
                d.motion.translateLocal(-.021f*d.basis.m20(),-.021f*d.basis.m21(),-.021f*d.basis.m22());
                d.motion.invert(d.back);
            }
        }
        for(var body:bodies)if(body!=null)body.update(dt);
    }
    // Local dimensions in metres. Geometry follows the BDE desk or recorder in the editor.
    static void box(Scene.Group group,double[] m,String paint,double x,double y,double z,double w,double h,double depth){
        Vec3[] p=new Vec3[8];
        for(int i=0;i<8;i++)p[i]=LevelData.transform(m,x+((i&4)-2)*w/4,y+((i&2)-1)*h/2,z+((i&1)-.5)*depth);
        group.parts.add(new Scene.Part(Carry.bounds(p),"minecraft:block/"+paint,-1,p,"main",false,null,null));
    }
    static void mechanism(Drive d,double[] m){
        if(!d.drum()){
            box(d,m,"cut_copper",.153,0,-.006,.309,.017,.014);
            box(d,m,"iron_block",.33,0,-.006,.06,.009,.009);
            box(d,m,d.channel()==0?"red_concrete":"blue_concrete",.36,0,-.001,.012,.012,.015);
            box(d,m,"gray_terracotta",-.019,0,-.004,.074,.028,.024);
            box(d,m,"iron_block",0,0,-.022,.025,.025,.012);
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
            box(d,frame,"smooth_sandstone",0,-.011,-.176,.0285,.36,.008);
            for(double y:new double[]{-.202,.18})
                box(d,frame,"gray_concrete",0,y,-.094,.0298,.022,.187);
        }
        box(d,m,"iron_block",0,.207,0,.044,.036,.044);
        box(d,m,"cut_copper",0,.228,0,.112,.018,.024);
    }
}
