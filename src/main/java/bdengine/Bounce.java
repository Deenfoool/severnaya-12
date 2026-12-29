package bdengine;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.io.IOException;
import java.util.Arrays;
import static org.lwjgl.opengl.GL33C.*;
import static bdengine.Lighting.*;

// Y slices packed vertically, one cell per 25 cm. Only diffuse light uses this grid.
final class Bounce implements AutoCloseable {
    static final int X=128,Y=16,Z=88;
    final int[] shell=new int[X*Y*Z],cells=new int[shell.length];
    final int[] texture=new int[4];
    final int fbo=glGenFramebuffers(),vao=glGenVertexArrays();
    int seed,spread,result;
    float[] last;
    final int[] colors;
    final Scene scene;
    Bounce(Scene scene){
        this.scene=scene;
        colors=scene.paint.colors;
        stamp(scene.building,new Matrix4f(),shell);
    }
    void stamp(Scene.Group group,Matrix4f transform,int[] volume){
        var v=new Vector3f();
        for(var part:group.parts){
            if(!part.solid()||part.texture().endsWith("/glass"))continue;
            int rgb=part.skin()>=0?colors[part.skin()]:part.texture().endsWith("gray_concrete")?0xff686969:0xff886e54;
            float ax=1e6f,ay=ax,az=ax,bx=-ax,by=bx,bz=bx;
            for(var p:part.corners()){
                transform.transformPosition(v.set((float)p.x,(float)p.y,(float)p.z));
                ax=Math.min(ax,v.x);ay=Math.min(ay,v.y);az=Math.min(az,v.z);
                bx=Math.max(bx,v.x);by=Math.max(by,v.y);bz=Math.max(bz,v.z);
            }
            // Conservative coverage for thin doors. Ignore trim smaller than a cell.
            if((bx-ax<.12?1:0)+(by-ay<.12?1:0)+(bz-az<.12?1:0)>1)continue;
            for(int y=Math.max(0,(int)Math.floor(ay*4+2.01));y<Math.min(Y,by*4+1.99);y++)
            for(int z=Math.max(0,(int)Math.floor(az*4+4.01));z<Math.min(Z,bz*4+3.99);z++)
            for(int x=Math.max(0,(int)Math.floor(ax*4+4.01));x<Math.min(X,bx*4+3.99);x++)
                volume[(y*Z+z)*X+x]=rgb;
        }
    }
    void init(Lighting owner)throws IOException{
        String triangle="#version 330 core\nvoid main(){gl_Position=vec4((gl_VertexID==1?3.:-1.),(gl_VertexID==2?3.:-1.),0.,1.);}";
        seed=program(triangle,source("bounce.frag"));
        spread=program(triangle,source("spread.frag"));
        glUseProgram(seed);
        owner.uniforms(seed);
        glUniform1i(glGetUniformLocation(seed,"cells"),0);
        glUseProgram(spread);
        glUniform1i(glGetUniformLocation(spread,"seed"),0);
        glUniform1i(glGetUniformLocation(spread,"prev"),2);
        for(int i=0;i<4;i++){
            texture[i]=glGenTextures();glBindTexture(GL_TEXTURE_2D,texture[i]);
            glTexImage2D(GL_TEXTURE_2D,0,i==0?GL_RGBA8:GL_RGBA16F,X,Y*Z,0,GL_RGBA,GL_FLOAT,0L);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        }
    }
    void pass(int dst){
        glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture[dst],0);
        glDrawArrays(GL_TRIANGLES,0,3);
    }
    void update(Matrix4f[] models,float[] power,boolean moved){
        if(!moved&&Arrays.equals(last,power))return;
        int old=glGetInteger(GL_VERTEX_ARRAY_BINDING);
        glBindVertexArray(vao);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);glViewport(0,0,X,Y*Z);
        glDisable(GL_DEPTH_TEST);
        glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture[0]);
        if(last==null||moved){
            System.arraycopy(shell,0,cells,0,cells.length);
            for(int i=1;i<models.length;i++)if(scene.groups.get(i).rocker==null&&scene.groups.get(i).motion==null)stamp(scene.groups.get(i),models[i],cells);
            // The UI atlas uploader can leave a non-zero row stride and offsets.
            int row=glGetInteger(GL_UNPACK_ROW_LENGTH),sx=glGetInteger(GL_UNPACK_SKIP_PIXELS),sy=glGetInteger(GL_UNPACK_SKIP_ROWS);
            glPixelStorei(GL_UNPACK_ROW_LENGTH,0);glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
            try{
                glTexSubImage2D(GL_TEXTURE_2D,0,0,0,X,Y*Z,GL_BGRA,GL_UNSIGNED_BYTE,cells);
            }finally{
                glPixelStorei(GL_UNPACK_ROW_LENGTH,row);glPixelStorei(GL_UNPACK_SKIP_PIXELS,sx);glPixelStorei(GL_UNPACK_SKIP_ROWS,sy);
            }
        }
        glUseProgram(seed);
        glUniform1fv(glGetUniformLocation(seed,"power[0]"),power);
        pass(1);
        glBindTexture(GL_TEXTURE_2D,texture[1]);
        glActiveTexture(GL_TEXTURE2);glUseProgram(spread);
        result=1;
        for(int i=0;i<36;i++){
            glBindTexture(GL_TEXTURE_2D,texture[result]);
            result=2+(i&1);
            pass(result);
        }
        glBindVertexArray(old);glEnable(GL_DEPTH_TEST);
        last=power;
    }
    public void close(){
        glDeleteTextures(texture);glDeleteFramebuffers(fbo);glDeleteVertexArrays(vao);
        glDeleteProgram(seed);glDeleteProgram(spread);
    }
}
