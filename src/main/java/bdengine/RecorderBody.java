package bdengine;

import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import static bdengine.Machinery.box;
import static java.lang.Math.*;

/** Local +X is the viewer's left. The glass pivots about the left jamb. */
final class RecorderBody {
    enum Type { FRAME, DIAL, LEFT, RIGHT }
    final class Control extends Scene.Group {
        final Type type;
        final Matrix4f basis=new Matrix4f(),inverse,back=new Matrix4f();
        double setting;
        Control(Type type,double[] m){
            this.type=type;
            for(int i=0;i<4;i++)for(int j=0;j<4;j++)basis.set(j,i,(float)m[i*4+j]);
            basis.determineProperties();inverse=new Matrix4f(basis).invert();
            motion=new Matrix4f();scene.groups.add(this);
        }
        int index(){return ch;}
        @Override Vec3 local(Vec3 p,double t){
            var v=back.transformPosition(p.toVector3f());return new Vec3(v.x,v.y,v.z);
        }
        void update(double dt){
            var log=scene.weather.log;
            double target=switch(type){
                case DIAL -> log.dial[ch]<0?-.5:log.dial[ch]-1;
                case LEFT -> log.range[ch]==0?1:0;
                default -> log.range[ch]==1?1:0;
            };
            setting+=(target-setting)*(dt==0?1:-expm1(-dt*17));
            if(type==Type.FRAME)motion.set(door.motion);
            else{
                motion.set(basis);
                if(type==Type.DIAL)motion.rotateZ((float)(setting*PI/2));
                else motion.translate(0,0,(float)(setting*.012));
                motion.mul(inverse);
            }
            motion.invert(back);
        }
    }
    final Scene scene;
    final int ch;
    final Machinery.Drive drum,door,pen;
    final Control frame,dial,left,right;
    final double[] base;
    static double[] at(double[] m,double x,double y,double z){
        var p=LevelData.transform(m,x,y,z);
        var a=m.clone();a[3]=p.x;a[7]=p.y;a[11]=p.z;return a;
    }
    Machinery.Drive drive(int index,double x,double y,double z){
        var m=at(base,x,y,z);
        var data=new JsonObject();data.addProperty("id","obs_0"+(56+3*ch+index));
        data.addProperty("axis","y");data.addProperty("outputMax",index==2?-1.72:2*PI);
        var marker=new LevelData.Marker(RecorderLog.TITLE[ch],"actuator",LevelData.transform(m,0,0,0),data,m,scene.building);
        var drive=scene.machinery.bind(marker);scene.groups.add(drive);
        if(index==2)box(drive,m,"light_blue_concrete",-.347,0,0,.678,.424,.004);
        else Machinery.mechanism(drive,m);
        return drive;
    }
    void label(String s,double x,double y,double z,double size){
        var options=new JsonObject();options.addProperty("color","#ead1a2");
        var m=at(base,x,y,z);
        var a=new Matrix4f();
        for(int i=0;i<4;i++)for(int j=0;j<4;j++)a.set(j,i,(float)m[i*4+j]);
        a.determineProperties();
        scene.labels.plate(s,a.scale((float)-size,(float)-size,(float)size),options,scene.building);
    }
    RecorderBody(Scene scene,double[] root,int channel){
        this.scene=scene;ch=channel;
        base=at(root,ch==0?-.649:.649,0,0);
        var g=scene.building;
        String metal="gray_terracotta",edge="polished_andesite",dark="black_concrete";
        box(g,base,metal,0,1.255,-.17,1.076,.69,.083);
        box(g,base,dark,.128,1.235,-.221,.736,.5,.022);
        for(double s:new double[]{-1,1}){
            box(g,base,metal,0,s<0?.952:1.55,-.399,1.08,s<0?.094:.134,.54);
            box(g,base,edge,0,s<0?.912:1.613,-.399,1.083,.019,.545);
            box(g,base,metal,s*.507,1.244,-.399,.066,.519,.539);
            box(g,base,edge,s*.354,1.64,-.39,.083,.05,.223);
            for(double z:new double[]{-.19,-.59})
                box(g,base,metal,s*.434,.886,z,.093,.047,.093);
            for(int j=0;j<6;j++)box(g,base,dark,s*.541,1.51-j*.052,-.393,.005,.023,.31);
            for(double y:new double[]{.937,1.586})
                box(g,base,edge,s*.509,y,-.675,.023,.023,.018);
        }
        box(g,base,metal,-.355,1.24,-.407,.289,.515,.526);
        box(g,base,edge,.10,1.557,-.676,.607,.082,.014);
        box(g,base,dark,.10,1.557,-.685,.591,.069,.009);
        label(ch==0?"★  БАРОГРАФ  БМ-2":"★  ТЕРМОГРАФ  ТМ-2",.1,1.535,-.692,.0048);
        for(double y:new double[]{1.372,1.114}){
            box(g,base,edge,-.362,y,-.676,.254,.235,.014);
            box(g,base,dark,-.362,y,-.686,.24,.221,.01);
            for(double s:new double[]{-1,1})for(double t:new double[]{-1,1})
                box(g,base,edge,-.362+s*.111,y+t*.102,-.694,.009,.009,.006);
        }
        label("ПЕРИОД ЗАПИСИ",-.362,1.443,-.694,.00245);
        label("24 ч",-.362,1.408,-.694,.0025);
        label("12 ч",-.281,1.349,-.694,.0023);
        label("48 ч",-.445,1.349,-.694,.0023);
        label("7 сут",-.362,1.276,-.694,.0024);
        label(ch==0?"ДИАПАЗОН, гПа":"ДИАПАЗОН, °C",-.362,1.172,-.694,.00245);
        for(int i=0;i<2;i++)label(RecorderLog.MIN[ch][i]+"…"+RecorderLog.MAX[ch][i],-.306-.112*i,1.126,-.694,ch==0?.00194:.00235);
        var pivot=at(base,-.362,1.36,-.712);
        dial=new Control(Type.DIAL,pivot);
        for(int j=0;j<4;j++){
            var rot=pivot.clone();double a=j*PI/4;
            for(int k=0;k<12;k+=4){
                rot[k]=pivot[k]*cos(a)+pivot[k+1]*sin(a);
                rot[k+1]=pivot[k+1]*cos(a)-pivot[k]*sin(a);
            }
            box(dial,rot,edge,0,0,0,.094,.038,.045);
        }
        box(dial,pivot,metal,0,0,-.035,.023,.099,.026);
        box(dial,pivot,"smooth_sandstone",0,.037,-.05,.014,.019,.005);
        left=new Control(Type.LEFT,base);right=new Control(Type.RIGHT,base);
        for(Control key:new Control[]{left,right}){
            double x=key==left?-.306:-.418;
            box(key,base,edge,x,1.068,-.709,.089,.059,.039);
            box(key,base,metal,x,1.068,-.73,.077,.05,.009);
            box(key,base,"smooth_sandstone",x,1.068,-.736,.012,.014,.004);
        }
        drum=drive(0,.239,1.246,-.393);
        pen=drive(1,-.121,1.235,-.587);
        door=drive(2,.479,1.235,-.674);
        frame=new Control(Type.FRAME,base);
        for(double s:new double[]{-1,1}){
            box(frame,base,edge,.132,1.235+s*.226,-.675,.721,.026,.032);
            box(frame,base,edge,.132+s*.347,1.235,-.675,.027,.45,.032);
            box(g,base,metal,.481,1.235+s*.168,-.68,.041,.086,.055);
            box(g,base,edge,-.121+s*.022,1.235,-.547,.014,.417,.019);
            box(g,base,metal,-.121,1.235+s*.165,-.56,.091,.029,.047);
        }
        box(frame,base,metal,-.213,1.235,-.707,.038,.107,.041);
        box(g,base,edge,-.121,1.235,-.571,.034,.034,.053);
    }
    void update(double dt){frame.update(dt);dial.update(dt);left.update(dt);right.update(dt);}
}
