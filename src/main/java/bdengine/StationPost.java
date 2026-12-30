package bdengine;

import org.joml.Matrix4f;
import java.io.IOException;
import static org.lwjgl.opengl.GL33C.*;

final class StationPost {
    private static final String VERT="#version 330 core\nout vec2 uv;void main(){uv=vec2(gl_VertexID==1?2:0,gl_VertexID==2?2:0);gl_Position=vec4(uv*2.-1.,0,1);}";
    private int light,resolve,fbo,width,height;
    private final int[] textures=new int[3],previous=new int[3],samplers=new int[3];
    void init() throws IOException{
        light=program("contact-fog.frag","simplex2.glsl");
        resolve=program("resolve.frag","fxaa.glsl");
        fbo=glGenFramebuffers();
        glGenTextures(textures);
    }
    private int program(String frag,String library)throws IOException{
        return Lighting.program(VERT,Lighting.source(frag).replace("#version 330 core","#version 330 core\n"+Lighting.source(library)));
    }
    void draw(int target,int[] vp,int vao,Matrix4f view,Matrix4f proj,Carry.Beam beam,int count,int rows,float haze,float time){
        int w=vp[2],h=vp[3],hw=Math.max(1,w/2),hh=Math.max(1,h/2);
        if(w==0||h==0)return;
        int read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING),unit=glGetInteger(GL_ACTIVE_TEXTURE),oldVao=glGetInteger(GL_VERTEX_ARRAY_BINDING);
        boolean depth=glIsEnabled(GL_DEPTH_TEST),blend=glIsEnabled(GL_BLEND);
        try{
            glBindFramebuffer(GL_READ_FRAMEBUFFER,target);
            for(int i=0;i<3;i++){
                glActiveTexture(GL_TEXTURE6+i);
                previous[i]=glGetInteger(GL_TEXTURE_BINDING_2D);samplers[i]=glGetInteger(GL_SAMPLER_BINDING);
                glBindSampler(6+i,0);glBindTexture(GL_TEXTURE_2D,textures[i]);
                if(w!=width||h!=height){
                    int format=i==1?GL_DEPTH_COMPONENT:GL_RGBA;
                    glTexImage2D(GL_TEXTURE_2D,0,i==1?GL_DEPTH_COMPONENT24:GL_RGBA8,i==2?hw:w,i==2?hh:h,0,format,GL_UNSIGNED_INT,0L);
                    int filter=i==1?GL_NEAREST:GL_LINEAR;
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,filter);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,filter);
                    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
                }
                if(i<2)glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,vp[0],vp[1],w,h);
            }
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);
            if(width!=w||height!=h){
                glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,textures[2],0);
                if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)throw new IllegalStateException("Station effects framebuffer");
                width=w;height=h;
            }
            glBindVertexArray(vao);glDisable(GL_BLEND);glDisable(GL_DEPTH_TEST);
            glViewport(0,0,hw,hh);glUseProgram(light);
            glUniform1i(glGetUniformLocation(light,"sceneColor"),6);glUniform1i(glGetUniformLocation(light,"sceneDepth"),7);
            glUniform1i(glGetUniformLocation(light,"atlas"),1);
            Lighting.matrix(light,"camera",new Matrix4f(view).invert());
            Lighting.matrix(light,"invProjection",new Matrix4f(proj).invert());
            glUniform1f(glGetUniformLocation(light,"haze"),haze);glUniform1f(glGetUniformLocation(light,"time"),time);
            glUniform1i(glGetUniformLocation(light,"torch"),beam!=null&&beam.spot()?1:0);
            if(beam!=null){
                Lighting.matrix(light,"torchVP",beam.projection());
                var v=beam.origin();glUniform3f(glGetUniformLocation(light,"lens"),v.x,v.y,v.z);
                v=beam.dir();glUniform3f(glGetUniformLocation(light,"beam"),v.x,v.y,v.z);
                glUniform2f(glGetUniformLocation(light,"tile"),count%8,count/8);
                glUniform2f(glGetUniformLocation(light,"grid"),8,rows);
            }
            glDrawArrays(GL_TRIANGLES,0,3);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);glViewport(vp[0],vp[1],w,h);
            glUseProgram(resolve);glUniform1i(glGetUniformLocation(resolve,"sceneColor"),6);glUniform1i(glGetUniformLocation(resolve,"effects"),8);
            glDrawArrays(GL_TRIANGLES,0,3);
        }finally{
            for(int i=0;i<3;i++){glActiveTexture(GL_TEXTURE6+i);glBindTexture(GL_TEXTURE_2D,previous[i]);glBindSampler(6+i,samplers[i]);}
            glActiveTexture(unit);glBindVertexArray(oldVao);glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,target);glViewport(vp[0],vp[1],w,h);
            if(depth)glEnable(GL_DEPTH_TEST);if(blend)glEnable(GL_BLEND);
        }
    }
    void close(){glDeleteTextures(textures);glDeleteFramebuffers(fbo);glDeleteProgram(light);glDeleteProgram(resolve);}
}
