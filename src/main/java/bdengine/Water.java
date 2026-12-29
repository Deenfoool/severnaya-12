package bdengine;

import java.util.*;
import org.joml.Matrix4f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import static org.lwjgl.opengl.GL33C.*;

final class Water {
    private int program,vao;
    private double time,nextSound;
    final Map<String,Double> flushes=new HashMap<>();
    boolean startFlush(String id){return !id.isBlank()&&flushes.putIfAbsent(id,3.1)==null;}
    private final Map<String,Float> flow=new HashMap<>();
    boolean blocked(Scene scene,String id){
        if(id.isEmpty())return false;
        for(var g:scene.groups)if(g.open&&g.fixture!=null&&g.fixture.action.equals("supply")&&id.equals(g.fixture.link))return true;
        return false;
    }
    void tick(Expedition game,double dt){
        time+=dt;
        flow.clear();
        if(!flushes.isEmpty()){
            flushes.replaceAll((id,left)->left-dt);
            flushes.values().removeIf(left->left<=0);
            flushes.forEach((id,left)->flow.put(id,(float)Math.min(1,left*2)));
        }
        for(var g:game.scene.groups){
            var f=g.fixture;
            if(f!=null&&f.action.equals("tap")&&g.progress>.01&&!blocked(game.scene,f.supply))
                flow.merge(f.link,(float)g.progress,Float::sum);
        }
        if(!flow.isEmpty()&&time>=nextSound){
            for(var m:game.scene.markers)if(m.type().equals("emitter")&&flow.containsKey(m.get("id",""))){
                boolean flushing=flushes.containsKey(m.get("id",""));
                double d=m.world().distanceTo(new net.minecraft.world.phys.Vec3(game.x,game.heightEye,game.z));
                if(d<6)Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                    flushing?SoundEvents.GENERIC_SPLASH:SoundEvents.AMBIENT_UNDERWATER_EXIT,flushing?.76f:1.55f,(float)(.45*(1-d/6))));
            }
            nextSound=time+(!flushes.isEmpty()?1.2:.81);
        }
    }
    void draw(Scene scene,Matrix4f view,Matrix4f proj){
        if(flow.isEmpty())return;
        if(program==0)try{
            program=Lighting.program(Lighting.source("water.vert"),Lighting.source("water.frag"));
            vao=glGenVertexArrays();
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
        int old=glGetInteger(GL_VERTEX_ARRAY_BINDING),src=glGetInteger(GL_BLEND_SRC_RGB),dst=glGetInteger(GL_BLEND_DST_RGB);
        int a=glGetInteger(GL_BLEND_SRC_ALPHA),b=glGetInteger(GL_BLEND_DST_ALPHA);
        boolean blend=glIsEnabled(GL_BLEND);
        glUseProgram(program);glBindVertexArray(vao);glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDepthMask(false);
        Lighting.matrix(program,"vp",new Matrix4f(proj).mul(view));
        glUniform1f(glGetUniformLocation(program,"seconds"),(float)(time%120));
        for(var m:scene.markers)if(m.type().equals("emitter")){
            float amount=flow.getOrDefault(m.get("id",""),0f);if(amount<=0)continue;
            var p=m.world();
            int type=switch(m.get("spray","")){case "shower"->1;case "flush"->2;default->0;};
            glUniform3f(glGetUniformLocation(program,"startAt"),(float)p.x,(float)p.y,(float)p.z);
            glUniform1i(glGetUniformLocation(program,"kind"),type);
            glUniform1f(glGetUniformLocation(program,"volume"),amount);
            glUniform1f(glGetUniformLocation(program,"fall"),m.number("fall",.25f));
            glDrawArrays(GL_TRIANGLES,0,(type==1?480:type==2?180:45)*6);
        }
        glDepthMask(true);glBlendFuncSeparate(src,dst,a,b);if(!blend)glDisable(GL_BLEND);glBindVertexArray(old);
    }
    void close(){if(program!=0){glDeleteProgram(program);glDeleteVertexArrays(vao);}}
}
