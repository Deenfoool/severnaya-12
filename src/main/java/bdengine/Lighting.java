package bdengine;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.io.*;
import java.util.*;
import static org.lwjgl.opengl.GL33C.*;

final class Lighting implements AutoCloseable {
    final Scene scene;
    final StationPost post=new StationPost();
    record Light(Matrix4f projection,float x,float y,float z,float energy,int kind,
        Vector3f direction,Vector3f tint,float radius,boolean shadow,boolean flicker,String group){}
    void lamp(LevelData.Marker mark){
        float x=(float)mark.pos().x,y=(float)mark.pos().y,z=(float)mark.pos().z;
        boolean window=mark.type().equals("window");
        var dir=mark.direction(window);
        Vector3f up=Math.abs(dir.y)>.98f?new Vector3f(0,0,-1):new Vector3f(0,1,0);
        float radius=Math.max(.5f,Math.min(64,mark.number("radius",9)));
        float energy=Math.max(0,mark.number("intensity",12));
        String circuit=mark.get("group",window?"sky":"main");
        boolean shadows=mark.enabled("shadows",true),flicker=mark.enabled("flicker",false);
        if(!window){
            int rgb=Integer.parseInt(mark.get("color","#FFC482").replace("#",""),16);
            Vector3f tint=new Vector3f(rgb>>16&255,rgb>>8&255,rgb&255).div(255);
            var m=new Matrix4f().perspective(2.78f,1,.04f,radius+1).lookAt(new Vector3f(x,y,z),new Vector3f(x,y,z).add(dir),up);
            lights.add(new Light(m,x,y,z,energy,0,dir,tint,radius,shadows,flicker,circuit));
        }else{
            var center=new Vector3f(x,y,z);
            var near=new Vector3f(center).fma(.26f,dir);
            var sky=new Matrix4f().perspective(2.72f,1,.045f,radius+1).lookAt(near,new Vector3f(near).add(dir),up);
            lights.add(new Light(sky,near.x,near.y,near.z,mark.number("sky",5.4f)*.035f,1,dir,new Vector3f(.48f,.74f,1),radius,shadows,false,circuit));
            Vector3f ray=new Vector3f(dir).add(.32f,-.41f,0).normalize();
            var sun=new Matrix4f().ortho(-3,3,-3,3,.1f,radius+8)
                .lookAt(new Vector3f(center).fma(-3,ray),center,up);
            lights.add(new Light(sun,x,y,z,energy*.012f,2,ray,new Vector3f(.48f,.69f,1),radius,shadows,false,circuit));
        }
    }
    final List<Light> lights=new ArrayList<>();
    final List<Light> originals=new ArrayList<>();
    void relocate(){
        for(var e:scene.relocated.entrySet()){
            int i=e.getKey();
            var l=originals.get(i);
            var m=e.getValue();
            var pos=m.transformPosition(new Vector3f(l.x,l.y,l.z));
            var dir=m.transformDirection(new Vector3f(l.direction));
            lights.set(i,new Light(new Matrix4f(l.projection).mul(new Matrix4f(m).invert()),pos.x,pos.y,pos.z,
                l.energy,l.kind,dir,l.tint,l.radius,l.shadow,l.flicker,l.group));
        }
        if(main!=0){
            int old=glGetInteger(GL_CURRENT_PROGRAM);
            glUseProgram(main);uniforms(main);
            glUseProgram(bounce.seed);uniforms(bounce.seed);glUseProgram(old);
        }
    }
    static final int SIZE=1024,COLS=8;
    final int ROWS;
    int skins,wire,night,flakes,spindrift;
    int atlas,frame,depth,main;
    double[] previous;
    static String source(String name)throws IOException{
        try(var in=Lighting.class.getResourceAsStream("/assets/bdengine/light/"+name)){
            return new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    static int shader(int type,String src){
        int id=glCreateShader(type);
        // Supply a terminated native string, including for concatenated shader libraries.
        var code=org.lwjgl.system.MemoryUtil.memUTF8(src);
        try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
            glShaderSource(id,stack.pointers(org.lwjgl.system.MemoryUtil.memAddress(code)),(java.nio.IntBuffer)null);
        }finally{org.lwjgl.system.MemoryUtil.memFree(code);}
        glCompileShader(id);
        if(glGetShaderi(id,GL_COMPILE_STATUS)==0){
            String error=glGetShaderInfoLog(id);glDeleteShader(id);throw new IllegalStateException(error);
        }
        return id;
    }
    static int program(String vertex,String fragment){
        int id=glCreateProgram();
        try{
            for(int type:new int[]{GL_VERTEX_SHADER,GL_FRAGMENT_SHADER}){
                int s=shader(type,type==GL_VERTEX_SHADER?vertex:fragment);
                glAttachShader(id,s);glDeleteShader(s);
            }
            glLinkProgram(id);
            if(glGetProgrami(id,GL_LINK_STATUS)==0)throw new IllegalStateException(glGetProgramInfoLog(id));
            return id;
        }catch(RuntimeException e){glDeleteProgram(id);throw e;}
    }
    static void matrix(int program,String key,Matrix4f value){
        glUniformMatrix4fv(glGetUniformLocation(program,key),false,value.get(new float[16]));
    }
    Lighting(Scene scene)throws IOException{
        this.scene=scene;
        for(var mark:scene.markers)if(mark.type().equals("light")||mark.type().equals("window"))lamp(mark);
        originals.addAll(lights);relocate();
        if(lights.size()>60||scene.circuits.size()>60)throw new IOException("Maximum 60 light views");
        ROWS=Math.max(1,(lights.size()+COLS)/COLS);
        int old=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),tex=glGetInteger(GL_TEXTURE_BINDING_2D),prog=glGetInteger(GL_CURRENT_PROGRAM);
        try{
            depth=program("#version 330 core\nlayout(location=0) in vec3 pos; uniform mat4 mvp;void main(){gl_Position=mvp*vec4(pos,1);}",
                          "#version 330 core\nvoid main(){}");
            night=program("#version 330 core\nout vec2 pos;void main(){pos=vec2(gl_VertexID==1?3:-1,gl_VertexID==2?3:-1);gl_Position=vec4(pos,0,1);}",source("night.frag"));
            spindrift=program(source("spindrift.vert"),source("spindrift.frag").replace("#version 330 core","#version 330 core\n"+source("psrdnoise2.glsl")));
            post.init();
            flakes=program(source("snow.vert"),source("snow.frag"));
            main=program(source("station.vert"),source("station.frag"));
            wire=program("#version 330 core\nlayout(location=0) in vec3 pos; uniform mat4 mvp;void main(){gl_Position=mvp*vec4(pos,1);}",
                         "#version 330 core\nout vec4 color; void main(){color=vec4(.13,1.,.76,1.);}");
            skins=glGenTextures();glBindTexture(GL_TEXTURE_2D,skins);
            int row=glGetInteger(GL_UNPACK_ROW_LENGTH),sx=glGetInteger(GL_UNPACK_SKIP_PIXELS),sy=glGetInteger(GL_UNPACK_SKIP_ROWS);
            glPixelStorei(GL_UNPACK_ROW_LENGTH,0);glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
            try{
                scene.paint.upload();
            }finally{
                glPixelStorei(GL_UNPACK_ROW_LENGTH,row);glPixelStorei(GL_UNPACK_SKIP_PIXELS,sx);glPixelStorei(GL_UNPACK_SKIP_ROWS,sy);
            }
            bounce=new Bounce(scene);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);

            atlas=glGenTextures();glBindTexture(GL_TEXTURE_2D,atlas);
            glTexImage2D(GL_TEXTURE_2D,0,GL_DEPTH_COMPONENT24,SIZE*COLS,SIZE*ROWS,0,GL_DEPTH_COMPONENT,GL_UNSIGNED_INT,0L);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_COMPARE_MODE,GL_COMPARE_REF_TO_TEXTURE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_COMPARE_FUNC,GL_LEQUAL);
            frame=glGenFramebuffers();glBindFramebuffer(GL_DRAW_FRAMEBUFFER,frame);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_TEXTURE_2D,atlas,0);
            glDrawBuffer(GL_NONE);
            if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)throw new IOException("Shadow atlas unavailable");
            glUseProgram(main);
            glUniform1i(glGetUniformLocation(main,"albedo"),0);
            glUniform1i(glGetUniformLocation(main,"skins"),2);
            uniforms(main);
            glUniform1i(glGetUniformLocation(main,"rawDepth"),3);
            glUniform1i(glGetUniformLocation(main,"bounce"),4);
            raw=glGenSamplers();
            glSamplerParameteri(raw,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
            glSamplerParameteri(raw,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
            bounce.init(this);
            System.out.println("S12 lighting: "+lights.size()+" shadow views");
        }catch(Exception e){close();throw e;}
        finally{glBindFramebuffer(GL_DRAW_FRAMEBUFFER,old);glBindTexture(GL_TEXTURE_2D,tex);glUseProgram(prog);}
    }
    Bounce bounce;
    int raw;
    void uniforms(int program){
            glUniform1i(glGetUniformLocation(program,"shadows"),1);
            glUniform1i(glGetUniformLocation(program,"count"),lights.size());
            glUniform2f(glGetUniformLocation(program,"grid"),COLS,ROWS);
            for(int i=0;i<lights.size();i++){
                Light l=lights.get(i);
                matrix(program,"project["+i+"]",l.projection);
                if(program==main)matrix(main,"invProject["+i+"]",new Matrix4f(l.projection).invert());
                glUniform4f(glGetUniformLocation(program,"source["+i+"]"),l.x,l.y,l.z,l.energy);
                glUniform1i(glGetUniformLocation(program,"kind["+i+"]"),l.kind);
                glUniform4f(glGetUniformLocation(program,"axis["+i+"]"),l.direction.x,l.direction.y,l.direction.z,l.radius);
                glUniform4f(glGetUniformLocation(program,"hue["+i+"]"),l.tint.x,l.tint.y,l.tint.z,l.shadow?1:0);
            }
    }
    boolean refresh(List<Scene.Group> groups,Matrix4f[] models){
        boolean first=previous==null;
        if(first)previous=new double[groups.size()];
        List<Scene.Group> moved=new ArrayList<>();
        for(int i=1;i<groups.size();i++){
            var g=groups.get(i);
            if(previous[i]!=g.progress)moved.add(g);
            previous[i]=g.progress;
        }
        if(!first&&moved.isEmpty())return false;
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,frame);
        glUseProgram(depth);glEnable(GL_SCISSOR_TEST);
        glEnable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(2.4f,1f);
        for(int i=0;i<lights.size();i++){
            var l=lights.get(i);
            if(!l.shadow||(!first&&moved.stream().noneMatch(g->Math.hypot(g.x-l.x,g.z-l.z)<l.radius+2)))continue;
            shadowTile(i,l.projection,groups,models);
        }
        glDisable(GL_SCISSOR_TEST);glDisable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(0,0);
        return first||moved.stream().anyMatch(g->g.rocker==null);
    }
    void shadowTile(int i,Matrix4f projection,List<Scene.Group> groups,Matrix4f[] models){
            int x=i%COLS*SIZE,y=i/COLS*SIZE;
            glViewport(x,y,SIZE,SIZE);glScissor(x,y,SIZE,SIZE);
            glClear(GL_DEPTH_BUFFER_BIT);
            for(int j=0;j<groups.size();j++){
                if(groups.get(j).motion!=null&&i<lights.size())continue;
                matrix(depth,"mvp",new Matrix4f(projection).mul(models[j]));
                if(groups.get(j).mesh==null)continue;
                groups.get(j).mesh.bind();groups.get(j).mesh.draw();
            }
    }
    void flashlight(Carry.Beam beam,List<Scene.Group> groups,Matrix4f[] models){
        // Use the spare atlas tile. Moving the beam never invalidates room lights or bounce.
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,frame);glUseProgram(depth);
        glEnable(GL_SCISSOR_TEST);glEnable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(1.3f,1f);
        shadowTile(lights.size(),beam.projection(),groups,models);
        glDisable(GL_POLYGON_OFFSET_FILL);glPolygonOffset(0,0);glDisable(GL_SCISSOR_TEST);
    }
    float power(int i,double time){
        Light l=lights.get(i);
        if(scene.relocated.containsKey(i))return scene.portableOn.get(i)?1:0;
        if(l.kind==0&&!scene.machinery.diesel.power())return 0;
        if(scene.off.contains(l.group))return 0;
        Double elapsed=scene.starting.get(l.group);
        if(l.kind==0&&elapsed!=null){
            // Two starter strikes, dark gaps, then a short ramp to full output.
            double t=elapsed-(i*7%5)*.032;
            if(t<.055)return 0;
            if(t<.145)return .62f;
            if(t<.26)return .012f;
            if(t<.375)return .92f;
            if(t<.51)return .022f;
            if(t<.63)return (float)(.25+.75*(t-.51)/.12);
        }
        return l.flicker&&Math.sin(time*38+i)+Math.sin(time*14+i)>1.35?.18f:1;
    }
    void draw(List<Scene.Group> groups,Matrix4f view,Matrix4f proj,double brightness){
        scene.labels.prepare();
        var mc=Minecraft.getInstance();
        int diffuse=mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();
        int old=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),prog=glGetInteger(GL_CURRENT_PROGRAM),unit=glGetInteger(GL_ACTIVE_TEXTURE);
        int[] vp=new int[4];glGetIntegerv(GL_VIEWPORT,vp);
        glActiveTexture(GL_TEXTURE0);int t0=glGetInteger(GL_TEXTURE_BINDING_2D);
        glActiveTexture(GL_TEXTURE1);int t1=glGetInteger(GL_TEXTURE_BINDING_2D);
        glActiveTexture(GL_TEXTURE2);int t2=glGetInteger(GL_TEXTURE_BINDING_2D);
        glActiveTexture(GL_TEXTURE3);int t3=glGetInteger(GL_TEXTURE_BINDING_2D),sampler=glGetInteger(GL_SAMPLER_BINDING);
        glActiveTexture(GL_TEXTURE5);int t5=glGetInteger(GL_TEXTURE_BINDING_2D),s5=glGetInteger(GL_SAMPLER_BINDING);
        glActiveTexture(GL_TEXTURE4);int t4=glGetInteger(GL_TEXTURE_BINDING_2D);
        Matrix4f[] models=new Matrix4f[groups.size()];
        for(int i=0;i<models.length;i++){
            var g=groups.get(i);
            models[i]=g.model();
        }
        RenderSystem.enableDepthTest();RenderSystem.depthMask(true);RenderSystem.disableCull();RenderSystem.disableBlend();
        try{
            boolean moved=refresh(groups,models);
            var beam=scene.occupied()?null:scene.hand.beam(view);
            if(beam!=null)flashlight(beam,groups,models);
            glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,atlas);
            float[] strength=new float[60],bulbs=new float[60];
            Arrays.fill(bulbs,1);
            double time=System.nanoTime()*1e-9;
            for(int i=0;i<lights.size();i++){
                Light l=lights.get(i);
                strength[i]=scene.missingLights.get(i)?0:power(i,time);
                int index=scene.circuits.indexOf(l.group);
                if(index>=0)bulbs[index]=strength[i];
            }
            bounce.update(models,strength,moved);
            glActiveTexture(GL_TEXTURE3);glBindTexture(GL_TEXTURE_2D,atlas);glBindSampler(3,raw);
            glActiveTexture(GL_TEXTURE4);glBindTexture(GL_TEXTURE_2D,bounce.texture[bounce.result]);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,old);glViewport(vp[0],vp[1],vp[2],vp[3]);
            glClear(GL_DEPTH_BUFFER_BIT);
            int vao=glGetInteger(GL_VERTEX_ARRAY_BINDING);
            glDisable(GL_DEPTH_TEST);
            var weather=scene.weather;
            glUseProgram(night);
            float haze=Math.max(weather.fog,weather.blowing*.62f+weather.snow*.38f);
            glUniform1f(glGetUniformLocation(night,"haze"),haze);
            glUniform2f(glGetUniformLocation(night,"wind"),weather.windX,weather.windZ);
            glUniform1f(glGetUniformLocation(night,"skyTime"),weather.skyTime);
            glUniform1f(glGetUniformLocation(night,"aurora"),weather.aurora);
            glUniform1f(glGetUniformLocation(night,"menuTime"),scene.menuTime);
            glUniform1f(glGetUniformLocation(night,"cloud"),weather.cloud);
            matrix(night,"rays",new Matrix4f(proj).mul(new Matrix4f(view).setTranslation(0,0,0)).invert());
            glBindVertexArray(bounce.vao);glDrawArrays(GL_TRIANGLES,0,3);glBindVertexArray(vao);
            glEnable(GL_DEPTH_TEST);
            glUseProgram(main);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,diffuse);
            glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,atlas);
            glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,skins);
            glBindSampler(5,0);bindCharts(weather.log);
            glUniform1fv(glGetUniformLocation(main,"power[0]"),strength);
            glUniform1fv(glGetUniformLocation(main,"bulb[0]"),bulbs);
            matrix(main,"vp",new Matrix4f(proj).mul(view));
            if(scene.intro!=null){
                glUniform1i(glGetUniformLocation(main,"arrival"),1);
                matrix(main,"cabin",scene.intro.cabin);
            }
            var eye=new Matrix4f(view).invert().getTranslation(new Vector3f());
            glUniform3f(glGetUniformLocation(main,"eye"),eye.x,eye.y,eye.z);
            glUniform1f(glGetUniformLocation(main,"cloud"),weather.cloud);
            glUniform1f(glGetUniformLocation(main,"haze"),haze);
            glUniform1f(glGetUniformLocation(main,"fogRange"),weather.visibility);
            glUniform1f(glGetUniformLocation(main,"exposure"),(float)(.38+brightness*.88));
            glUniform1f(glGetUniformLocation(main,"flash"),beam==null?0:beam.spot()?1:2);
            if(beam!=null){
                var dir=beam.dir();var lens=beam.origin();
                glUniform3f(glGetUniformLocation(main,"beam"),dir.x,dir.y,dir.z);
                glUniform3f(glGetUniformLocation(main,"lens"),lens.x,lens.y,lens.z);
                matrix(main,"torchVP",beam.projection());
                matrix(main,"torchInverse",new Matrix4f(beam.projection()).invert());
            }
            for(int i=0;i<models.length;i++){
                if(groups.get(i) instanceof Machinery.Drive d&&d.glass)continue;
                matrix(main,"model",models[i]);
                if(groups.get(i).mesh==null)continue;
                boolean lamp=groups.get(i) instanceof Machinery.Drive led&&led.indicator&&led.value>.5
                    ||groups.get(i) instanceof HeatingRig.Lamp heat&&heat.lit;
                if(lamp)glUniform1i(glGetUniformLocation(main,"panelLight"),1);
                boolean drum=groups.get(i) instanceof Machinery.Drive drive&&drive.drum();
                if(drum){
                    var roll=(Machinery.Drive)groups.get(i);
                    matrix(main,"chartSpace",roll.inverse);
                    int ch=roll.channel();var log=weather.log;
                    glUniform1i(glGetUniformLocation(main,"recorder"),log.taken[ch]?-1:ch+1);
                    glUniform2f(glGetUniformLocation(main,"rollTime"),(float)log.phase(ch),log.duration(ch));
                }
                groups.get(i).mesh.bind();groups.get(i).mesh.draw();
                if(drum)glUniform1i(glGetUniformLocation(main,"recorder"),0);
                if(lamp)glUniform1i(glGetUniformLocation(main,"panelLight"),0);
            }
            if(weather.blowing>.01f)drawDrifts(view,proj,eye,beam,vao);
            float amount=weather.snow;
            if(amount>.001f){
                RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);
                glUseProgram(flakes);
                glUniform1f(glGetUniformLocation(flakes,"spread"),weather.blowing);
                glUniform1f(glGetUniformLocation(flakes,"fogRange"),weather.visibility);
                glUniform1i(glGetUniformLocation(flakes,"torch"),beam==null?0:beam.spot()?1:2);
                if(beam!=null){
                    var dir=beam.dir();
                    glUniform3f(glGetUniformLocation(flakes,"beam"),dir.x,dir.y,dir.z);
                }
                glUniform2f(glGetUniformLocation(flakes,"wind"),weather.windX,weather.windZ);
                glUniform1f(glGetUniformLocation(flakes,"clockTime"),weather.skyTime);
                if(scene.intro!=null){
                    glUniform1i(glGetUniformLocation(flakes,"menu"),1);
                    matrix(flakes,"cabin",scene.intro.cabin);
                }
                matrix(flakes,"vp",new Matrix4f(proj).mul(view));
                glUniform3f(glGetUniformLocation(flakes,"eye"),eye.x,eye.y,eye.z);
                glUniform3f(glGetUniformLocation(flakes,"offset"),(float)weather.driftX,(float)-weather.fall,(float)weather.driftZ);
                glUniform1f(glGetUniformLocation(flakes,"amount"),amount);
                glBindVertexArray(bounce.vao);
                glDrawArrays(GL_TRIANGLES,0,3*(int)(10000*amount));
                glBindVertexArray(vao);
                RenderSystem.depthMask(true);RenderSystem.disableBlend();
            }
            if(scene.debug){
                glUseProgram(wire);
                int depthFunc=glGetInteger(GL_DEPTH_FUNC);glDepthFunc(GL_LEQUAL);
                for(int i=0;i<models.length;i++){
                    var box=groups.get(i).outline;
                    if(box==null)continue;
                    matrix(wire,"mvp",new Matrix4f(proj).mul(view).mul(models[i]));
                    box.bind();box.draw();
                }
                glDepthFunc(depthFunc);
            }
            scene.labels.draw(main);
            glUseProgram(main);
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);
            glUniform1i(glGetUniformLocation(main,"instrumentGlass"),1);
            for(var d:scene.machinery.drives)if(d.glass&&d.mesh!=null){
                matrix(main,"model",d.motion);
                d.mesh.bind();d.mesh.draw();
            }
            glUniform1i(glGetUniformLocation(main,"instrumentGlass"),0);
            RenderSystem.depthMask(true);RenderSystem.disableBlend();
            scene.water.draw(scene,view,proj);
            post.draw(old,vp,bounce.vao,view,proj,beam,lights.size(),ROWS,haze,weather.skyTime);
            glUseProgram(main);
            scene.paper.draw(main,view,proj);
            if(scene.machinery.diesel.power())scene.pc.draw(view,proj);
            glUseProgram(main);
            if(scene.strip!=null)scene.strip.render(main,view,proj);
            else if(!scene.resting&&!scene.paper.drawing()&&!scene.pc.active()){
                if(scene.tablet.drawing())scene.tablet.draw(main,view,proj);
                else {
                    scene.hand.draw(main,view,proj);
                    if(scene.radioLift>0&&!Radio.ID.equals(scene.hand.id()))scene.leftRadio.drawLeftRadio(main,view,proj,scene.radioLift);
                }
            }
        }finally{
            VertexBuffer.unbind();
            glActiveTexture(GL_TEXTURE5);glBindTexture(GL_TEXTURE_2D,t5);glBindSampler(5,s5);
            glActiveTexture(GL_TEXTURE4);glBindTexture(GL_TEXTURE_2D,t4);
            glActiveTexture(GL_TEXTURE3);glBindTexture(GL_TEXTURE_2D,t3);glBindSampler(3,sampler);
            glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,t2);glUseProgram(prog);
            glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,t1);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,t0);glActiveTexture(unit);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,old);glViewport(vp[0],vp[1],vp[2],vp[3]);
            RenderSystem.enableCull();RenderSystem.disableDepthTest();glClear(GL_DEPTH_BUFFER_BIT);
        }
    }
    // A half-metre terrain cache follows the camera in 6 m increments. Retain the
    // overlapping rows so walking never requires resampling the entire square.
    private static final int GRID=96;
    private final float[] heights=new float[GRID*GRID],previousHeights=new float[GRID*GRID];
    private int heightMap,centerX,centerZ;
    private void terrain(Vector3f eye){
        int x=Math.round(eye.x/6)*6,z=Math.round(eye.z/6)*6;
        if(heightMap!=0&&x==centerX&&z==centerZ){
            glBindTexture(GL_TEXTURE_2D,heightMap);return;
        }
        boolean first=heightMap==0;
        if(first){
            heightMap=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,heightMap);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        }else{
            glBindTexture(GL_TEXTURE_2D,heightMap);
            System.arraycopy(heights,0,previousHeights,0,heights.length);
        }
        for(int j=0;j<GRID;j++)for(int i=0;i<GRID;i++){
            int u=i+2*(x-centerX),v=j+2*(z-centerZ);
            if(!first&&u>=0&&v>=0&&u<GRID&&v<GRID){
                heights[j*GRID+i]=previousHeights[v*GRID+u];continue;
            }
            double wx=x+(i-47.5)*.5,wz=z+(j-47.5)*.5;
            double y=scene.snow.height(wx,wz);
            // The stripped intro has only the winter road, without the station terrain grid.
            heights[j*GRID+i]=Double.isFinite(y)?(float)y:scene.intro!=null?.50f:-50f;
        }
        centerX=x;centerZ=z;
        int row=glGetInteger(GL_UNPACK_ROW_LENGTH),sx=glGetInteger(GL_UNPACK_SKIP_PIXELS),sy=glGetInteger(GL_UNPACK_SKIP_ROWS);
        try{
            glPixelStorei(GL_UNPACK_ROW_LENGTH,0);glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
            glTexImage2D(GL_TEXTURE_2D,0,GL_R32F,GRID,GRID,0,GL_RED,GL_FLOAT,heights);
        }finally{
            glPixelStorei(GL_UNPACK_ROW_LENGTH,row);glPixelStorei(GL_UNPACK_SKIP_PIXELS,sx);glPixelStorei(GL_UNPACK_SKIP_ROWS,sy);
        }
    }
    private void drawDrifts(Matrix4f view,Matrix4f proj,Vector3f eye,Carry.Beam beam,int vao){
        var w=scene.weather;
        glUseProgram(spindrift);
        glActiveTexture(GL_TEXTURE5);
        try{
            terrain(eye);
            glUniform1i(glGetUniformLocation(spindrift,"terrain"),5);
            glUniform2f(glGetUniformLocation(spindrift,"origin"),centerX,centerZ);
            glUniform2f(glGetUniformLocation(spindrift,"travel"),(float)w.sweepX,(float)w.sweepZ);
            glUniform2f(glGetUniformLocation(spindrift,"wind"),w.windX,w.windZ);
            glUniform3f(glGetUniformLocation(spindrift,"eye"),eye.x,eye.y,eye.z);
            glUniform1f(glGetUniformLocation(spindrift,"strength"),w.blowing);
            glUniform1f(glGetUniformLocation(spindrift,"visibility"),w.visibility);
            glUniform1f(glGetUniformLocation(spindrift,"clockTime"),w.skyTime);
            glUniform1f(glGetUniformLocation(spindrift,"cloud"),w.cloud);
            glUniform1i(glGetUniformLocation(spindrift,"torch"),beam==null?0:beam.spot()?1:2);
            if(beam!=null){
                var dir=beam.dir();
                glUniform3f(glGetUniformLocation(spindrift,"beam"),dir.x,dir.y,dir.z);
            }
            glUniform1i(glGetUniformLocation(spindrift,"arrival"),scene.intro==null?0:1);
            if(scene.intro!=null)matrix(spindrift,"cabin",scene.intro.cabin);
            matrix(spindrift,"vp",new Matrix4f(proj).mul(view));
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);
            glBindVertexArray(bounce.vao);
            glDrawArraysInstanced(GL_TRIANGLES,0,72,320);
        }finally{
            glBindVertexArray(vao);RenderSystem.depthMask(true);RenderSystem.disableBlend();
            glBindTexture(GL_TEXTURE_2D,chartTexture);glActiveTexture(GL_TEXTURE2);
        }
    }
    private int chartTexture,chartRevision=-1;
    private void bindCharts(RecorderLog log){
        glActiveTexture(GL_TEXTURE5);
        if(chartTexture==0){
            chartTexture=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,chartTexture);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        }else glBindTexture(GL_TEXTURE_2D,chartTexture);
        if(chartRevision!=log.revision){
            float[] history=new float[128*80*2];
            for(int j=0;j<128*80;j++)for(int i=0;i<2;i++){
                double v=log.trace(i,log.start[i]+j);
                history[j*2+i]=Double.isNaN(v)?-1:(float)log.scale(i,v);
            }
            int rowLength=glGetInteger(GL_UNPACK_ROW_LENGTH);
            int skipPixels=glGetInteger(GL_UNPACK_SKIP_PIXELS);
            int skipRows=glGetInteger(GL_UNPACK_SKIP_ROWS);
            try {
                glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
                glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
                glTexImage2D(GL_TEXTURE_2D,0,GL_RG32F,128,80,0,GL_RG,GL_FLOAT,history);
            } finally {
                glPixelStorei(GL_UNPACK_ROW_LENGTH,rowLength);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS,skipPixels);
                glPixelStorei(GL_UNPACK_SKIP_ROWS,skipRows);
            }
            chartRevision=log.revision;
        }
        glUniform1i(glGetUniformLocation(main,"history"),5);
        glActiveTexture(GL_TEXTURE2);
    }
    public void close(){
        if(heightMap!=0)glDeleteTextures(heightMap);
        if(spindrift!=0)glDeleteProgram(spindrift);
        post.close();
        if(chartTexture!=0)glDeleteTextures(chartTexture);
        if(bounce!=null)bounce.close();glDeleteSamplers(raw);
        glDeleteFramebuffers(frame);glDeleteTextures(atlas);glDeleteTextures(skins);if(wire!=0)glDeleteProgram(wire);
        if(flakes!=0)glDeleteProgram(flakes);if(night!=0)glDeleteProgram(night);if(main!=0)glDeleteProgram(main);if(depth!=0)glDeleteProgram(depth);
    }
}


