package bdengine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static java.lang.Math.*;
import static org.lwjgl.opengl.GL33C.*;


/** Detached roll. Only the centre sample can be copied to the field book. */
final class RecorderView implements AutoCloseable {
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("dd.MM   HH:mm");
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm");
    private final int ch,start,end;
    private final RecorderLog log;
    private final Vec3 position;
    private final LocalDateTime origin;
    private final Carry hands;
    private int selected,centre=Integer.MIN_VALUE,shader,vao,texture;
    private double scroll,lift,clock;
    private boolean returning;
    private String message="";
    private double until;

    RecorderView(Expedition game,int i){
        ch=i;log=game.scene.weather.log;
        start=max(log.first,log.start[i]);selected=end=log.end(i);scroll=end;
        origin=game.startDate.atTime(3,16);
        var m=game.scene.machinery.bodies[i].drum.basis;
        position=new Vec3(m.m30(),m.m31(),m.m32());
        hands=new Carry(game.scene);
        log.taken[i]=true;
    }
    void back(){returning=true;}
    void step(int minutes){
        if(!returning)selected=max(start,min(end,selected+minutes));
    }
    void tick(Expedition game,double dt){
        clock+=dt;
        lift=max(0,min(1,lift+dt*(returning?-2.25:1.55)));
        scroll+=(selected-scroll)*(-expm1(-dt*17));
        if(returning&&lift==0){
            close();game.scene.strip=null;game.save();
        }
    }
    void click(Expedition game){
        if(lift<1||returning||abs(scroll-selected)>.12)return;
        message=write(game);until=clock+1.6;
    }
    private String write(Expedition game){
        if(!game.inventory.containsKey(game.scene.boardId))return "Нужен полевой планшет";
        double v=log.trace(ch,selected);
        if(!Double.isFinite(v))return "На ленте нет записи";
        if(!log.within(ch,v))return "За пределами шкалы";
        String id=ch==0?"obs_039":"obs_079";
        var reading=new FieldBook.Reading(id,id,RecorderLog.TITLE[ch],RecorderLog.UNIT[ch],1,v,position);
        if(!game.scene.field.record(reading,origin.plusMinutes(selected)))return "Этот замер уже записан";
        game.save();
        return "Замер внесён в планшет";
    }
    void draw(Expedition game,GuiGraphics g){
        if(lift<.98||returning)return;
        var font=Minecraft.getInstance().font;
        int x=game.width/2,y=game.height/2;
        String line=clock<until?message:"Перенести запись в планшет?  ЛКМ";
        int w=font.width(line)/2+7;
        g.fill(x-w,y-game.height/4-10,x+w,y-game.height/4+7,0xcf11171a);
        g.drawCenteredString(font,line,x,y-game.height/4-6,Engine.GOLD);
        int t=(int)round(scroll);
        double value=log.trace(ch,t);
        String s=!Double.isFinite(value)?"Пропуск":!log.within(ch,value)?"Вне шкалы":
            String.format(Locale.ROOT,"%.1f %s",value,RecorderLog.UNIT[ch]).replace('.',',');
        g.drawCenteredString(font,RecorderLog.TITLE[ch]+"   "+DATE.format(origin.plusMinutes(t))+"   "+s,x,game.height-40,0xfff9ecd4);
        g.drawCenteredString(font,"Колесо  Прокрутка    Shift  Быстрее    Esc  Вернуть",x,game.height-22,0xffded8cb);
    }

    private static final int W=3072,H=272;
    private int pixel(int t){return W/2+(t-centre)*16;}
    private void paper(){
        centre=(int)round(scroll);
        var image=new BufferedImage(W,H,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        g.setColor(new Color(244,228,209));g.fillRect(0,0,W,H);
        g.setFont(new Font("SansSerif",Font.BOLD,17));
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        int low=log.low(ch),high=log.high(ch);
        for(int i=0;i<=40;i++){
            int y=232-i*5;
            g.setColor(new Color(i%10==0?0xb48375:0xe6c6b7));g.drawLine(0,y,W,y);
        }
        int lastY=-1;
        g.setStroke(new BasicStroke(1));
        for(int t=centre-96;t<=centre+96;t++){
            int x=pixel(t);
            g.setColor(new Color(t%5==0?0xc39582:0xe9c7b6));g.drawLine(x,32,x,232);
            if(t%10==0){
                g.setColor(new Color(0x714e43));g.drawString(TIME.format(origin.plusMinutes(t)),x-24,255);
                if(t%20==0){
                    g.drawString(RecorderLog.TITLE[ch]+"   "+RecorderLog.UNIT[ch],x+10,23);
                    for(int i=0;i<=4;i++)g.drawString(""+(low+i*(high-low)/4),x+4,229-i*50);
                }
            }
            double v=t<=end?log.trace(ch,t):Double.NaN;
            if(!Double.isFinite(v)){lastY=-1;continue;}
            int y=232-(int)round(log.scale(ch,v)*200);
            g.setColor(new Color(ch==0?0x842c26:0x203c72));
            g.setStroke(new BasicStroke(3.2f));
            if(lastY>=0)g.drawLine(x-16,lastY,x,y);
            else g.fillOval(x-2,y-2,5,5);
            g.setStroke(new BasicStroke(1));lastY=y;
        }
        g.dispose();
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,W,H,0,GL_BGRA,GL_UNSIGNED_INT_8_8_8_8_REV,image.getRGB(0,0,W,H,null,0,W));
    }

    private void init(){
        shader=Lighting.program("""
            #version 330 core
            uniform mat4 mvp;
            uniform float offset;
            out vec2 uv;
            out float shade;
            out float axis;
            void main(){
                const vec2 quad[6]=vec2[](vec2(0,0),vec2(1,0),vec2(1),vec2(0,0),vec2(1),vec2(0,1));
                vec2 p=quad[gl_VertexID%6];
                float x=(p.x+float(gl_VertexID/6))/48.-.5;
                uv=vec2(.5+offset+x/3.,1.-p.y);
                axis=x;
                float y=(p.y-.5)*.165+.047*x*x-.018*x;
                float z=.015*cos(8.*x)+.003*sin(24.*x+offset*48.);
                shade=.88+.08*cos(8.*x)+.04*p.y;
                gl_Position=mvp*vec4(x*.72,y,z,1.);
            }
            ""","""
            #version 330 core
            uniform sampler2D tape;
            in vec2 uv;
            in float shade;
            in float axis;
            out vec4 color;
            void main(){
                vec3 paper=texture(tape,uv).rgb*shade;
                float line=1.-smoothstep(.0008,.0022,abs(axis));
                color=vec4(mix(paper,vec3(.32,.08,.04),.64*line),1.);
            }
            """);
        texture=glGenTextures();vao=glGenVertexArrays();
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        hands.arm=new Scene.Group();
        hands.tube(130,.045,.30,.053,.104,.012,-.039,.111,-.245,12);
        hands.tube(131,.023,.064,.05,.058,.008,-.032,.024,-.057,12);
        hands.box(133,.012,-.012,-.008,.097,.103,.057,.25);
        for(int i=0;i<4;i++)hands.box(134,.047-i*.024,.043-i*.004,-.027,.023,.075,.026,-.16);
        hands.box(133,.002,.013,.029,.039,.078,.032,.71);
        hands.box(134,-.023,.04,.031,.034,.049,.032,.65);
        hands.scene.bake(hands.arm);
    }
    void render(int station,Matrix4f view,Matrix4f projection){
        int unit=glGetInteger(GL_ACTIVE_TEXTURE),old=glGetInteger(GL_VERTEX_ARRAY_BINDING);
        glActiveTexture(GL_TEXTURE5);
        int tex=glGetInteger(GL_TEXTURE_BINDING_2D),sampler=glGetInteger(GL_SAMPLER_BINDING);
        try{
            glBindSampler(5,0);
            if(shader==0)init();
            glBindTexture(GL_TEXTURE_2D,texture);
            if(abs(scroll-centre)>46)paper();
            float k=(float)MenuFilm.smooth(lift),aspect=projection.m11()/projection.m00();
            Matrix4f vp=new Matrix4f().perspective(1.22f,aspect,.01f,12);
            Vector3f from=view.transformPosition(position.toVector3f());
            from.x*=projection.m00()/vp.m00();from.y*=projection.m11()/vp.m11();
            from.lerp(new Vector3f(0,-.013f,-max(.41f,.59f/aspect)),k);
            float motion=(float)tanh((selected-scroll)*.6);
            var pose=new Matrix4f().translation(from).rotateZ((1-k)*.44f+.008f*(float)sin(clock*1.6))
                .rotateX(-.11f-(1-k)*.42f).scale(.32f+.68f*k,1,1);
            glClear(GL_DEPTH_BUFFER_BIT);
            glUseProgram(shader);
            Lighting.matrix(shader,"mvp",new Matrix4f(vp).mul(pose));
            glUniform1i(glGetUniformLocation(shader,"tape"),5);
            glUniform1f(glGetUniformLocation(shader,"offset"),(float)((scroll-centre)/192));
            glBindVertexArray(vao);glDrawArrays(GL_TRIANGLES,0,48*6);
            glUseProgram(station);
            glActiveTexture(GL_TEXTURE0);
            Lighting.matrix(station,"vp",new Matrix4f(vp).mul(view));
            glUniform1i(glGetUniformLocation(station,"carry"),1);
            for(int side=-1;side<=1;side+=2){
                float reach=.28f*k+.052f*(1-k);
                var palm=new Matrix4f(view).invert().translate(from).rotateZ((1-k)*.44f)
                    .translate(side*reach-.018f*motion,-.074f-.025f*side-.16f*(1-k),-.009f)
                    .rotateZ(-side*.16f).scale(side*.93f,.93f,.93f);
                hands.render(station,hands.arm,palm);
            }
        }finally{
            glUseProgram(station);glUniform1i(glGetUniformLocation(station,"carry"),0);
            Lighting.matrix(station,"vp",new Matrix4f(projection).mul(view));
            glBindVertexArray(old);glActiveTexture(GL_TEXTURE5);
            glBindTexture(GL_TEXTURE_2D,tex);glBindSampler(5,sampler);glActiveTexture(unit);
        }
    }
    @Override public void close(){
        log.taken[ch]=false;hands.close();
        if(shader!=0){glDeleteProgram(shader);glDeleteTextures(texture);glDeleteVertexArrays(vao);shader=0;}
    }
}
