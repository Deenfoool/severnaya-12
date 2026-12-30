package bdengine;

import java.util.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static bdengine.Scene.*;
import static org.lwjgl.opengl.GL33C.*;

// Map models keep their original UVs. Only their world transform is saved per expedition.
final class Carry {
    static final class Model {
        Item item;
        final List<Part> parts=new ArrayList<>();
        AABB bounds;
        Model(Item item){this.item=item;}
        void add(Part p){
            parts.add(p);
            bounds=bounds==null?p.box():bounds.minmax(p.box());
        }
        double size(){return Math.max(bounds.getXsize(),Math.max(bounds.getYsize(),bounds.getZsize()));}
        boolean radio(){return Radio.ID.equals(item.id());}
        boolean flashlight(){return item.name().equals("Ручной фонарь");}
        boolean binocular(){return item.name().equals("Бинокль");}
        boolean ruler(){return item.name().equals("Линейка");}
        boolean clock(){return item.name().equals("Часы")||item.name().equals("Будильник");}
        boolean hammer(){return item.name().startsWith("Молоток");}
        String action(){
            if(radio())return "Вкл/выкл";
            if(light())return "Свет";
            if(binocular())return "Приблизить";
            if(clock())return "Время";
            if(ruler())return "Измерить";
            if(hammer())return "Удар";
            return "Осмотреть";
        }
        boolean light(){return flashlight()||item.firstLight()<item.endLight();}
        Matrix4f center(Matrix4f m){
            Vec3 c=bounds.getCenter();
            return m.translate((float)-c.x,(float)-c.y,(float)-c.z);
        }
    }
    record Spot(double x,double y,double z,int turn,boolean on){
        Matrix4f matrix(Model m){
            return m.center(new Matrix4f().translation((float)x,(float)(y+m.bounds.getYsize()/2),(float)z)
                .rotateY((float)(turn*Math.PI/2)));
        }
        String encode(){return x+" "+y+" "+z+" "+turn+" "+on;}
        static Spot decode(String s){
            var a=s.split(" ");
            return new Spot(Double.parseDouble(a[0]),Double.parseDouble(a[1]),Double.parseDouble(a[2]),Integer.parseInt(a[3]),Boolean.parseBoolean(a[4]));
        }
    }
    static Part transform(Part p,Matrix4f m){
        Vec3[] pts=new Vec3[8];
        for(int i=0;i<8;i++){
            var a=p.corners()[i];
            var b=m.transformPosition(new Vector3f((float)a.x,(float)a.y,(float)a.z));
            pts[i]=new Vec3(b.x,b.y,b.z);
        }
        return new Part(bounds(pts),p.texture(),p.skin(),pts,p.circuit(),p.solid(),p.emitter(),p.uv());
    }
    static AABB bounds(Vec3[] points){
        AABB b=new AABB(points[0],points[0]);
        for(var p:points)b=b.minmax(new AABB(p,p));
        return b;
    }
    final Scene scene;
    Carry(Scene scene){this.scene=scene;}
    Model held;
    Group arm,object,pad,switchCap,dialMark;
    boolean placing,inspect,valid;
    Spot preview;
    int turn;
    double swing;
    double tremor;
    double lagX,lagY,phase,stride,spin,lift,zoom;
    String id(){return held==null?"":held.item.id();}
    void close(){
        for(Group g:new Group[]{arm,object,pad,switchCap,dialMark})if(g!=null){
            if(g.mesh!=null)g.mesh.close();
            if(g.outline!=null)g.outline.close();
        }
        arm=object=pad=switchCap=dialMark=null;
    }
    void equip(String id){
        close();held=scene.library.get(id);
        inspect=placing=scene.torch=valid=false;turn=0;preview=null;spin=zoom=lift=swing=0;
        if(held==null)return;
        arm=new Group();object=new Group();
        object.parts.addAll(held.parts);
        if(held.radio())radioGlove(false);else glove(held.flashlight());
        scene.bake(arm);scene.bake(object);
    }
    void update(double dt,double dx,double dy,double travel){
        double decay=Math.exp(-dt*12);
        lagX=Math.max(-.17,Math.min(.17,lagX*decay+dx*.38));
        lagY=Math.max(-.13,Math.min(.13,lagY*decay-dy*.38));
        swing=Math.max(0,swing-dt*3.4);
        phase+=travel*4.15;
        stride+=(Math.min(1,travel/Math.max(.0001,dt*2.35))-stride)*(1-decay);
        lift=Math.min(1,lift+dt*4);
        zoom+=((inspect?1:0)-zoom)*(1-decay);
    }
    void project(double px,double feet,double pz,double head){
        preview=null;valid=false;
        if(!placing||held==null||scene.surface==null)return;
        Vec3 pt=scene.surface;
        AABB b=held.bounds;
        double w=(turn%2==0?b.getXsize():b.getZsize())*.5;
        double d=(turn%2==0?b.getZsize():b.getXsize())*.5;
        double top=pt.y;
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++)
            top=Math.max(top,scene.snow.height(pt.x+i*w,pt.z+j*d));
        preview=new Spot(pt.x,top+.002,pt.z,turn,scene.torch);
        if(top-pt.y>.055)return;
        var box=new AABB(pt.x-w,preview.y,pt.z-d,pt.x+w,preview.y+b.getYsize(),pt.z+d);
        if(box.intersects(new AABB(px-.22,feet,pz-.22,px+.22,head,pz+.22)))return;
        for(var g:scene.groups){
            var center=g.local(box.getCenter(),g.progress);
            double c=Math.abs(Math.cos(g.angle*g.progress)),s=Math.abs(Math.sin(g.angle*g.progress));
            var local=new AABB(center,center).inflate(w*c+d*s,b.getYsize()*.5,d*c+w*s);
            for(var p:g.parts)if(p.box().intersects(local)&&!scene.snow.terrain(p.skin()))return;
        }
        valid=true;
    }
    // Local -Z follows the barrel. Both the lens and the light use this exact pose.
    Matrix4f pose(){
        float x=(float)(.226+.006*tremor+.009*stride*Math.sin(phase)-.23*lagX);
        float y=(float)(-.171+.004*tremor+.006*stride*Math.sin(2*phase)+.23*lagY-.23*(1-lift)*(1-lift));
        float strike=(float)Math.sin(swing*Math.PI);
        return new Matrix4f().translation(x-(float)(.158*zoom),y-(float)(.017*zoom),-.436f-.13f*strike)
            .rotateY((float)(.088+lagX-.009*stride*Math.sin(phase))).rotateX((float)(.067+lagY+.007*stride*Math.sin(2*phase)-.45*strike))
            .rotateZ((float)(-.07+.028*tremor+lagX*.4+.025*stride*Math.sin(phase)));
    }
    record Beam(Vector3f origin,Vector3f dir,Matrix4f projection,boolean spot){}
    Beam beam(Matrix4f view){
        if(!scene.torch||held==null||!held.light())return null;
        var camera=new Matrix4f(view).invert();
        var m=new Matrix4f(camera).mul(pose());
        var dir=m.transformDirection(new Vector3f(0,0,-1)).normalize();
        var lens=scene.safeLens(camera.getTranslation(new Vector3f()),m.transformPosition(new Vector3f(0,0,-.157f)));
        var up=m.transformDirection(new Vector3f(0,1,0));
        var projection=new Matrix4f().perspective(held.flashlight()?1.14f:2.86f,1,.018f,65)
            .lookAt(lens,new Vector3f(lens).add(dir),up);
        return new Beam(lens,dir,projection,held.flashlight());
    }
    void draw(int shader,Matrix4f view,Matrix4f proj){
        if(held==null||inspect&&held.binocular())return;
        int mode=glGetUniformLocation(shader,"carry");
        if(placing&&preview!=null){
            glUniform1i(mode,valid?2:3);
            var placement=preview.matrix(held);
            render(shader,object,placement);
            if(held.radio()){
                render(shader,switchCap,placement);
                render(shader,dialMark,placement);
            }
        }
        glClear(GL_DEPTH_BUFFER_BIT);
        glUniform1i(mode,1);
        // Keep the hand at a consistent apparent size when changing field of view.
        Matrix4f camera=new Matrix4f(view).invert();
        var hand=camera.mul(pose());
        Lighting.matrix(shader,"vp",new Matrix4f().perspective(1.22f,proj.m11()/proj.m00(),.01f,12).mul(view));
        if(held.radio()){
            drawRadio(shader,view,scene.radioLift,false);
            glUniform1i(mode,0);
            return;
        }
        render(shader,arm,hand);
        if(!held.flashlight()){
            float scale=(float)(Math.min(1.5,.205/Math.max(.001,held.size()))*(1+.26*zoom));
            var m=new Matrix4f(hand).translate(-.037f,(float)(.052+held.bounds.getYsize()*scale*.5+.004*zoom),-.012f)
                .rotateY((float)spin).scale(scale);
            render(shader,object,held.center(m));
        }
        glUniform1i(mode,0);
    }
    void drawLeftRadio(int shader,Matrix4f view,Matrix4f proj,double lift){
        if(object==null){
            held=scene.library.get(Radio.ID);
            arm=new Group();object=new Group();object.parts.addAll(held.parts);
            radioGlove(true);scene.bake(arm);scene.bake(object);
        }
        glClear(GL_DEPTH_BUFFER_BIT);
        glUniform1i(glGetUniformLocation(shader,"carry"),1);
        Lighting.matrix(shader,"vp",new Matrix4f().perspective(1.22f,proj.m11()/proj.m00(),.01f,12).mul(view));
        drawRadio(shader,view,lift,true);
        glUniform1i(glGetUniformLocation(shader,"carry"),0);
    }
    private void drawRadio(int shader,Matrix4f view,double call,boolean left){
        var r=scene.radio;
        var motion=scene.hand;
        float side=left?-1:1, up=(float)MenuFilm.smooth(call);
        float speak=(float)MenuFilm.smooth(r.press);
        float bring=up*(.72f+.28f*speak);
        float bob=(float)(.009*motion.stride*Math.sin(motion.phase)*(1-.75*bring)+.004*motion.tremor);
        float drop=left?.52f*(1-up):(float)(.48*(1-lift)*(1-lift));
        // Grip origin at the base of the battery. Keep the aerial clear of the sight line.
        var grip=new Matrix4f(view).invert()
            .translate(side*(.226f-.15f*bring)-(float)motion.lagX*.13f,
                -.244f+.098f*bring-drop+bob+(float)motion.lagY*.10f,-.46f+.183f*bring)
            .rotateY((float)(side*(-.63+.24*bring)+motion.lagX))
            .rotateZ((float)(side*(.14-.20*bring)+.022*motion.tremor))
            .rotateX((float)(-.22+.13*bring+motion.lagY)).scale(.91f);
        var glove=new Matrix4f(grip).scale(side,1,1);
        render(shader,arm,glove);
        render(shader,pad,new Matrix4f(glove).translate((left?1:-1)*.0035f*speak,0,0));
        // Mirror only the glove. The actual controls stay on the same side.
        var device=grip.rotateY((float)Math.PI);
        render(shader,object,device);
        render(shader,switchCap,new Matrix4f(device).translate(.0035f*speak,0,0));
        render(shader,dialMark,new Matrix4f(device).translate(.027f,0,0)
            .rotateY((float)(r.dial*Math.PI/8)).translate(-.027f,0,0));
    }
    void render(int shader,Group g,Matrix4f m){
        if(g.mesh==null)return;
        Lighting.matrix(shader,"model",m);
        g.mesh.bind();g.mesh.draw();
    }
    void shape(int material,Vec3[] pts){
        arm.parts.add(new Part(bounds(pts),"minecraft:block/stone",-material,pts,"",false,null,null));
    }
    void box(int mat,double x,double y,double z,double w,double h,double d,double roll){
        Vec3[] pts=new Vec3[8];
        for(int i=0;i<8;i++){
            double a=((i&4)==0?-.5:.5)*w,b=((i&2)==0?-.5:.5)*h;
            pts[i]=new Vec3(x+a*Math.cos(roll)-b*Math.sin(roll),y+a*Math.sin(roll)+b*Math.cos(roll),z+((i&1)==0?-.5:.5)*d);
        }
        shape(mat,pts);
    }
    // Faceted sections for the insulated sleeve, bezel and rubberised grip.
    void tube(int mat,double z0,double z1,double r0,double r1,double x0,double y0,double x1,double y1,int sides){
        for(int i=0;i<sides;i++){
            Vec3[] pts=new Vec3[8];
            for(int k=0;k<8;k++){
                boolean front=(k&1)==0;
                double a=(i+((k&4)==0?0:1))*2*Math.PI/sides;
                double r=(front?r0:r1)*((k&2)==0?.001:1);
                pts[k]=new Vec3((front?x0:x1)+r*Math.cos(a),(front?y0:y1)+r*Math.sin(a),front?z0:z1);
            }
            shape(mat,pts);
        }
    }
    void ring(int mat,double z,double end,double r,double r2){tube(mat,z,end,r,r2,0,0,0,0,16);}
    private void radioGlove(boolean left){
        var r=scene.radio;
        switchCap=new Group();dialMark=new Group();
        switchCap.parts.add(object.parts.get(r.keyIndex));
        dialMark.parts.add(object.parts.get(r.dialIndex));
        object.parts.remove(r.dialIndex);object.parts.remove(r.keyIndex);
        scene.bake(switchCap);scene.bake(dialMark);
        // Wrist behind the heel of the palm, four fingers curled around the back.
        tube(130,.066,.32,.052,.083,.086,-.013,.216,-.255,12);
        tube(131,.035,.082,.046,.057,.073,.004,.094,-.023,12);
        tube(132,.069,.076,.056,.057,.088,-.016,.091,-.021,12);
        box(133,.061,.041,.002,.038,.101,.063,-.12);
        box(134,.054,.03,.028,.028,.057,.024,-.12);
        for(int i=0;i<4;i++){
            double y=.086-i*.022;
            box(133,.029,y,-.043,.061,.021,.027,.02);
            box(134,-.022,y,-.042,.05,.020,.023,-.035);
            if(left&&i==0)continue;
            box(133,-.051,y,-.019,.021,.020,.046,-.06);
            box(134,-.05,y,.011,.018,.019,.022,.04);
            box(133,-.04,y,.028,.024,.018,.017,.05);
        }
        box(133,.063,.071,.023,.027,.057,.028,.11);
        pad=new Group();
        var palm=arm;arm=pad;
        if(left){
            // The left index reaches the switch from behind.
            box(134,-.055,.096,-.019,.021,.026,.043,-.19);
            box(133,-.059,.108,.002,.021,.026,.023,0);
        }else{
            box(134,.061,.094,.013,.024,.037,.026,.15);
            box(133,.059,.111,0,.021,.024,.026,.08);
        }
        arm=palm;scene.bake(pad);
    }
    void glove(boolean torch){
        tube(130,.066,.36,.069,.112,.032,-.062,.137,-.28,12);
        tube(131,.048,.095,.063,.079,.025,-.054,.046,-.083,12);
        tube(132,.079,.087,.078,.079,.038,-.073,.043,-.078,12);
        tube(133,-.049,.069,.051,.056,.021,-.024,.019,-.046,10);
        for(int i=0;i<4;i++){
            double z=-.042+i*.025;
            box(134,-.022,-.025,z,.056,.025,.023,.34);
            box(133,-.041,.001,z,.023,.042,.022,-.22);
            box(134,-.032,.019,z,.03,.017,.021,-.53);
        }
        box(134,.024,.016,.018,.034,.051,.045,.58);
        box(133,.003,.034,.01,.046,.023,.035,-.23);
        box(135,.035,-.021,.067,.041,.018,.008,.2);
        if(!torch)return;
        ring(136,-.092,.089,.028,.028);
        ring(137,-.126,-.09,.046,.029);
        ring(138,-.16,-.125,.046,.046);
        ring(132,-.154,-.148,.047,.047);
        ring(136,-.164,-.158,.048,.048);
        for(int i=0;i<5;i++)ring(137,-.088+i*.007,-.085+i*.007,.031,.031);
        ring(137,.086,.102,.032,.032);
        ring(136,.102,.106,.029,.028);
        ring(138,.106,.107,.022,.022);
        box(136,0,.028,-.057,.024,.009,.025,0);
        box(139,0,.034,-.057,.016,.004,.015,0);
    }
}
