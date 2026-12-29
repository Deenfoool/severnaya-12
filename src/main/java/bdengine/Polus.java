package bdengine;

import com.google.gson.Gson;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryUtil;
import java.nio.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.lwjgl.opengl.GL33C.*;
import static org.lwjgl.glfw.GLFW.*;

// The browser lives on its own STA inside the client. A single virtual desktop
// and its existing WebView2 profile are shared by the monitor and document viewer.
final class Polus implements AutoCloseable {
    private static native void start(String path,String url);
    static native void send(String method,String json);
    static native int frame(ByteBuffer target,int rate);
    private static native void stop();
    private static final Gson JSON=new Gson();
    private static boolean loaded;
    private static String world;
    private static final ByteBuffer buffer=MemoryUtil.memAlloc(4*1024*1024);
    boolean started,failed,ready;
    int shader,vao,texture,tw,th;
    int mx=-1,my=-1,buttons;
    private long clickTime;
    private int clickCount,lastButton,lastX,lastY;
    private long minute=-1;
    private int imported=-1;
    private ReportPort port;
    private int revision=-1;
    private long retrySync;
    private boolean triedPort;
    private void reports(Expedition game,boolean changed){
        if(!interactive()||!ready)return;
        if(!triedPort){
            triedPort=true;
            try{port=new ReportPort();}
            catch(java.io.IOException|LinkageError|SecurityException ex){System.err.println("Polus report port: "+ex);}
        }
        var d=game.dispatch;
        String packet=port==null?null:port.poll();
        if(packet!=null){
            try{
                String[] row=JSON.fromJson(packet,String[].class);
                if(row.length!=7)throw new IllegalArgumentException();
                int period=Integer.parseInt(row[0]);
                if(period<0||period>2)throw new IllegalArgumentException();
                var sheet=game.sheet(period);
                if(!row[1].equals(stamp(game,sheet)))throw new IllegalArgumentException();
                double[] values=new double[5];
                for(int i=0;i<5;i++){
                    String value=row[i+2];
                    values[i]=value.isBlank()?Double.NaN:Double.parseDouble(value);
                    if(!value.isBlank()&&!Double.isFinite(values[i]))throw new IllegalArgumentException();
                }
                d.submit(sheet,values,false,game.stationMinute());
                game.save();
            }catch(RuntimeException invalid){
                d.message="Бланк устарел • обновите замеры";d.revision++;
            }
        }
        long now=System.nanoTime();
        if(!changed&&revision==d.revision&&now<retrySync)return;
        retrySync=now+3_000_000_000L;revision=d.revision;
        var periods=new ArrayList<Map<String,Object>>();
        for(int i=0;i<3;i++){
            var sheet=game.sheet(i);
            String[] values=new String[5];
            for(int j=0;j<5;j++)values[j]=Double.isFinite(sheet.data()[j])?Double.toString(sheet.data()[j]):"";
            String[] submitted=new String[5];
            for(int j=0;j<5;j++)submitted[j]=d.get(sheet.slot(),"v"+j).replace('.',',');
            String stamp=stamp(game,sheet);
            if(d.accepted(sheet.slot())||d.pending==sheet.slot()){
                int m=Integer.parseInt(d.get(sheet.slot(),"time"));
                stamp=stamp.substring(0,11)+String.format(Locale.ROOT,"%02d:%02d",m/60,m%60);
            }
            periods.add(Map.of("submitted",submitted,"label",Dispatch.NAME[i],"stamp",stamp,"values",values,
                "status",d.status(sheet.slot()),"receipt",d.get(sheet.slot(),"receipt"),
                "summary",d.get(sheet.slot(),"summary"),"slot",sheet.slot()));
        }
        var info=Map.of("url",port==null?"":port.url,"periods",periods,
            "current",Dispatch.period(game.stationMinute()%1440),"message",d.message,
            "online",d.connected,"reputation",d.reputation,"pending",d.pending);
        send("","window.stationDispatch?.("+JSON.toJson(info)+")");
    }
    private static String stamp(Expedition game,Dispatch.Sheet sheet){
        int m=sheet.minute();
        return game.gameTime().toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"))+
            (m<0?" --:--":String.format(Locale.ROOT," %02d:%02d",m/60,m%60));
    }
    final Matrix4f panel=new Matrix4f(),inverse=new Matrix4f();
    Vec3 center,normal,right,up,seat;
    double width,height,range;
    double progress;
    boolean seated,near;
    boolean active(){return seated||progress>0;}
    static double smooth(double t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
    void screen(Scene.Part p,float interaction){
        Vec3[] v=p.corners();
        right=v[0].subtract(v[4]);up=v[2].subtract(v[0]);
        width=right.length();height=up.length();
        right=right.normalize();up=up.normalize();normal=right.cross(up).normalize();
        center=v[4].add(v[2]).scale(.5).add(normal.scale(.001));
        range=interaction;
    }
    void proximity(Vec3 eye,Vec3 dir,Scene scene){
        near=false;
        if(center==null||seat==null)return;
        var delta=center.subtract(eye);
        if(delta.length()>range+.65||delta.dot(normal)>=0||delta.normalize().dot(dir)<.52)return;
        near=scene.visible(eye,center.add(normal.scale(.026)))||"desktop".equals(scene.reading);
    }
    void boot(Path file){
        if(started||failed)return;
        try{
            Path root=file.toAbsolutePath().getParent().getParent().resolve("polus90");
            if(!loaded){
                System.load(root.resolve("PolusBridge.dll").toString());
                loaded=true;
                Runtime.getRuntime().addShutdownHook(new Thread(Polus::stop));
            }
            String name=file.getFileName().toString();
            if(!name.equals(world)){
                start(root.toString(),"https://polus.example/index.html?world="+java.net.URLEncoder.encode(name,java.nio.charset.StandardCharsets.UTF_8));
                world=name;
            }
            started=true;
        }catch(LinkageError|RuntimeException e){failed=true;e.printStackTrace();}
    }
    void sync(Expedition game){
        if(!started||failed)return;
        LocalDateTime t=game.gameTime();
        long m=t.toLocalDate().toEpochDay()*1440+t.getHour()*60+t.getMinute();
        boolean changed=m!=minute||imported!=game.scene.field.count();
        if(m!=minute){
            minute=m;
            send("","window.Polus?.update({time:'"+t.toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))+"',day:"+game.day()+"})");
        }
        int count=game.scene.field.count();
        if(ready&&imported!=count){
            imported=count;
            if(count>0)send("","window.receiveField("+game.scene.field.export()+")");
        }
        reports(game,changed);
    }
    void enter(Expedition game){
        if(active())return;
        if(!near)return;
        boot(game.file);
        if(failed){game.notice("Не удалось загрузить Полюс-90");return;}
        game.save();sync(game);
        seated=true;
        game.capture(false);
        var win=game.minecraftWindow();
        glfwSetCursorPos(game.win(),win.getScreenWidth()*.5,win.getScreenHeight()*.5);
        buttons=0;mx=my=-1;
    }
    void leave(Expedition game){
        if(buttons!=0)for(int i=0;i<3;i++)if((buttons&(1<<i))!=0)click(i,false);
        seated=false;buttons=0;
        if(port!=null){port.close();port=null;}
        triedPort=false;retrySync=0;
        if(progress<=0)game.capture(true);
    }
    void tick(Expedition game,double dt){
        progress=Math.max(0,Math.min(1,progress+(seated?1:-1)*dt/.8));
        if(!active()){game.capture(true);return;}
        if(failed){leave(game);return;}
        sync(game);
        if(interactive()){
            var w=game.minecraftWindow();
            glfwGetCursorPos(game.win(),game.mx,game.my);
            pointer(game.mx[0]/w.getScreenWidth(),game.my[0]/w.getScreenHeight());
        }
    }
    boolean interactive(){return seated&&progress>=.995;}
    float camera(Matrix4f view,float fov,float aspect){
        if(center==null||progress<=0)return fov;
        double t=smooth(progress),lean=smooth((progress-.35)/.65);
        var c=new Matrix4f(view).invert().getTranslation(new Vector3f());
        var pos=new Vec3(c.x,c.y,c.z);
        var look=new Vec3(-view.m02(),-view.m12(),-view.m22());
        var sit=seat.add(0,.82,0);
        double dist=Math.max(.44,Math.max(height/.75,width/(aspect*.84))*.94);
        var work=center.add(normal.scale(dist)).add(up.scale(height*.14));
        Vec3 eye=pos.lerp(sit,smooth(progress/.73)).lerp(work,lean);
        var aim=look.lerp(center.subtract(eye).normalize(),t).normalize();
        if(aim.lengthSqr()>.1)view.identity().lookAt(eye.toVector3f(),eye.add(aim).toVector3f(),new Vector3f(0,1,0));
        return (float)(fov+(Math.toRadians(56)-fov)*t);
    }
    private void init(){
        shader=Lighting.program("""
            #version 330 core
            uniform mat4 panel;
            out vec2 uv;
            void main(){
                vec2 q=vec2(gl_VertexID&1,gl_VertexID>>1);
                uv=vec2(q.x,1.-q.y);
                gl_Position=panel*vec4(q-.5,0,1);
            }
            ""","""
            #version 330 core
            uniform sampler2D desktop;
            in vec2 uv;
            out vec4 color;
            void main(){color=vec4(texture(desktop,uv).rgb,1.);}
            """);
        texture=glGenTextures();vao=glGenVertexArrays();
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    }
    private void upload(int size){
        int[] w={0},h={0},ch={0};
        buffer.position(0).limit(size);
        var pixels=STBImage.stbi_load_from_memory(buffer,w,h,ch,4);
        buffer.clear();
        if(pixels==null)return;
        int row=glGetInteger(GL_UNPACK_ROW_LENGTH),sx=glGetInteger(GL_UNPACK_SKIP_PIXELS),sy=glGetInteger(GL_UNPACK_SKIP_ROWS);
        glPixelStorei(GL_UNPACK_ROW_LENGTH,0);glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
        try{
            if(tw!=w[0]||th!=h[0]){
                tw=w[0];th=h[0];glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,tw,th,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            }else glTexSubImage2D(GL_TEXTURE_2D,0,0,0,tw,th,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            glGenerateMipmap(GL_TEXTURE_2D);ready=true;
        }finally{
            glPixelStorei(GL_UNPACK_ROW_LENGTH,row);glPixelStorei(GL_UNPACK_SKIP_PIXELS,sx);glPixelStorei(GL_UNPACK_SKIP_ROWS,sy);
            STBImage.stbi_image_free(pixels);
        }
    }
    void draw(Matrix4f view,Matrix4f proj){
        if(!started||failed)return;
        boolean nearby=center!=null&&view.transformPosition(center.toVector3f()).lengthSquared()<49;
        int n=frame(buffer,active()?30:nearby?2:0);
        if(n<0){System.err.println("Polus WebView2 error "+n);failed=true;return;}
        if(!nearby&&!active())return;
        int program=glGetInteger(GL_CURRENT_PROGRAM),array=glGetInteger(GL_VERTEX_ARRAY_BINDING),unit=glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int tex=glGetInteger(GL_TEXTURE_BINDING_2D);
        try{
            if(shader==0)init();
            glBindTexture(GL_TEXTURE_2D,texture);
            if(n>0)upload(n);
            if(!ready)return;
            {
                var transform=new Matrix4f().setColumn(0,new org.joml.Vector4f(right.scale(width).toVector3f(),0))
                    .setColumn(1,new org.joml.Vector4f(up.scale(height).toVector3f(),0))
                    .setColumn(2,new org.joml.Vector4f(normal.toVector3f(),0))
                    .setColumn(3,new org.joml.Vector4f(center.toVector3f(),1));
                panel.set(proj).mul(view).mul(transform);
            }
            inverse.set(panel).invert();
            glUseProgram(shader);Lighting.matrix(shader,"panel",panel);
            glBindVertexArray(vao);
            glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        }finally{
            glBindVertexArray(array);glUseProgram(program);glBindTexture(GL_TEXTURE_2D,tex);glActiveTexture(unit);
        }
    }
    void pointer(double u,double v){
        var a=inverse.transformProject(new Vector3f((float)(u*2-1),(float)(1-v*2),-1));
        var b=inverse.transformProject(new Vector3f((float)(u*2-1),(float)(1-v*2),1));
        if(Math.abs(b.z-a.z)<1e-8)return;
        a.lerp(b,-a.z/(b.z-a.z));
        int x=(int)Math.floor((a.x+.5)*800),y=(int)Math.floor((.5-a.y)*600);
        if(x==mx&&y==my)return;
        mx=x;my=y;
        mouse("mouseMoved","none",0,0);
    }
    boolean inside(){return mx>=0&&mx<800&&my>=0&&my<600;}
    private void mouse(String type,String button,int count,int wheel){
        String data="{\"type\":\""+type+"\",\"x\":"+mx+",\"y\":"+my+",\"button\":\""+button+"\",\"buttons\":"+buttons+",\"clickCount\":"+count;
        if(wheel!=0)data+=",\"deltaX\":0,\"deltaY\":"+wheel;
        send("Input.dispatchMouseEvent",data+"}");
    }
    void click(int i,boolean down){
        if(!interactive()||i<0||i>2||down&&!inside())return;
        if(down){
            long now=System.nanoTime();
            clickCount=(lastButton==i&&Math.abs(mx-lastX)<5&&Math.abs(my-lastY)<5&&now-clickTime<400000000L&&clickCount==1)?2:1;
            lastX=mx;lastY=my;lastButton=i;clickTime=now;buttons|=1<<i;
        }else buttons&=~(1<<i);
        mouse(down?"mousePressed":"mouseReleased",i==0?"left":i==1?"right":"middle",clickCount,0);
    }
    void wheel(double d){if(inside()&&interactive())mouse("mouseWheel","none",0,(int)(-90*d));}
    void character(char c){if(interactive()&&!Character.isISOControl(c))send("Input.insertText","{\"text\":"+JSON.toJson(String.valueOf(c))+"}");}
    void key(int k,boolean down,int mods){
        if(!interactive())return;
        int code=switch(k){
            case GLFW_KEY_ENTER,GLFW_KEY_KP_ENTER->13;case GLFW_KEY_TAB->9;case GLFW_KEY_BACKSPACE->8;
            case GLFW_KEY_DELETE->46;case GLFW_KEY_LEFT->37;case GLFW_KEY_RIGHT->39;case GLFW_KEY_UP->38;case GLFW_KEY_DOWN->40;
            case GLFW_KEY_HOME->36;case GLFW_KEY_END->35;case GLFW_KEY_PAGE_UP->33;case GLFW_KEY_PAGE_DOWN->34;
            default->k>=32&&k<=90?k:0;
        };
        if(code==0)return;
        String key=switch(code){case 13->"Enter";case 9->"Tab";case 8->"Backspace";case 46->"Delete";
            case 37->"ArrowLeft";case 38->"ArrowUp";case 39->"ArrowRight";case 40->"ArrowDown";case 36->"Home";
            case 35->"End";case 33->"PageUp";case 34->"PageDown";default->Character.toString((char)code).toLowerCase(Locale.ROOT);};
        int m=(mods&2)|((mods&1)<<3)|((mods&4)>>2);
        String data="{\"type\":\""+(down?"rawKeyDown":"keyUp")+"\",\"key\":"+JSON.toJson(key)+",\"windowsVirtualKeyCode\":"+code+",\"modifiers\":"+m;
        if(k>=65&&k<=90)data+=",\"code\":\"Key"+(char)k+"\"";
        send("Input.dispatchKeyEvent",data+"}");
        if(code==13&&down)send("Input.dispatchKeyEvent","{\"type\":\"char\",\"text\":\"\\r\",\"windowsVirtualKeyCode\":13}");
    }
    public void close(){
        if(port!=null)port.close();
        if(started)frame(buffer,0);
        if(shader!=0){glDeleteProgram(shader);glDeleteTextures(texture);glDeleteVertexArrays(vao);}
    }
}
