package bdengine;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import static org.lwjgl.opengl.GL33C.*;

final class Hotbar implements AutoCloseable {
    private static final int SLOTS=6, GAP=3, SIZE=30, ICON_RES=96, CACHE_LIMIT=24;
    private static final String VERTEX="""
        #version 330 core
        layout(location=0) in vec3 position;
        layout(location=1) in vec2 texcoord;
        layout(location=2) in vec4 encoded;
        uniform mat4 mvp;
        out vec2 uv;
        out vec3 normal;
        flat out int material;
        void main(){
            uv=texcoord;
            normal=encoded.rgb*2.-1.;
            material=int(round(encoded.a*255.));
            gl_Position=mvp*vec4(position,1.);
        }
        """;
    private static final String FRAGMENT="""
        #version 330 core
        in vec2 uv;
        in vec3 normal;
        flat in int material;
        uniform sampler2D blocks,painted;
        out vec4 color;
        void main(){
            bool paint=material==254 || (material>=60 && material<120);
            vec4 source=paint?texture(painted,uv):texture(blocks,uv);
            if(!paint && source.a<.5)discard;
            float light=.66+.34*max(0.,dot(normalize(normal),normalize(vec3(.4,.8,.65))));
            color=vec4(source.rgb*light,1.);
        }
        """;

    private final LinkedHashMap<String,Integer> icons=new LinkedHashMap<>(16,.75f,true);
    private Scene scene;
    private int first,frame,depth,program;

    private int slotSize(Expedition game){
        return Math.max(12,Math.min(SIZE,(game.width-12-(SLOTS-1)*GAP)/SLOTS));
    }

    private int left(Expedition game,int size){
        return (game.width-SLOTS*size-(SLOTS-1)*GAP)/2;
    }

    private int top(Expedition game,int size){return game.height-size-6;}

    private void scroll(Expedition game){
        int count=game.inventory.size();
        int selected=Math.max(0,Math.min(count-1,game.selected));
        first=Math.min(first,Math.max(0,count-SLOTS));
        if(selected<first)first=selected;
        if(selected>=first+SLOTS)first=selected-SLOTS+1;
    }

    int index(Expedition game,int slot){scroll(game);return first+slot;}
    int hit(Expedition game,double x,double y){
        int size=slotSize(game),localX=(int)Math.floor(x-left(game,size));
        if(y<top(game,size)||y>=top(game,size)+size||localX<0)return -1;
        int slot=localX/(size+GAP);
        if(slot>=SLOTS||localX%(size+GAP)>=size)return -1;
        scroll(game);
        return first+slot<game.inventory.size()?first+slot:-1;
    }

    void draw(Expedition game,GuiGraphics g){
        if(game.scene==null||game.scene.lighting==null)return;
        if(scene!=game.scene){
            clearIcons();
            scene=game.scene;
            first=0;
        }
        scroll(game);
        var ids=new ArrayList<>(game.inventory.keySet());
        int size=slotSize(game),left=left(game,size),top=top(game,size);
        int[] textures=new int[SLOTS];
        for(int i=0;i<SLOTS;i++){
            int index=first+i,x=left+i*(size+GAP);
            boolean filled=index<ids.size();
            boolean selected=filled&&index==game.selected;
            int edge=selected?Engine.GOLD:0xff455760;
            g.fill(x,top,x+size,top+size,edge);
            g.fill(x+1,top+1,x+size-1,top+size-1,game.bag?0xee12202a:0xcd111b24);
            if(filled)textures[i]=icon(ids.get(index));
        }
        g.flush();
        drawIcons(g,textures,left,top,size);
        var font=Minecraft.getInstance().font;
        for(int i=0;i<SLOTS;i++){
            int index=first+i;
            g.drawString(font,Integer.toString(i+1),left+i*(size+GAP)+3,top+3,
                index==game.selected&&index<ids.size()?Engine.GOLD:0xffa4b7c1,true);
        }
    }

    private int icon(String id){
        Integer cached=icons.get(id);
        if(cached!=null)return cached;
        var model=scene.library.get(id);
        if(model==null||model.bounds==null)return 0;
        var group=new Scene.Group();
        group.parts.addAll(model.parts);
        scene.bake(group);
        try{
            if(group.mesh==null)return 0;
            int texture=renderIcon(model,group);
            icons.put(id,texture);
            if(icons.size()>CACHE_LIMIT){
                var oldest=icons.entrySet().iterator();
                glDeleteTextures(oldest.next().getValue());
                oldest.remove();
            }
            return texture;
        }finally{
            if(group.mesh!=null)group.mesh.close();
            if(group.outline!=null)group.outline.close();
        }
    }

    private static Matrix4f frame(Carry.Model item){
        Matrix4f rotation=new Matrix4f().rotateX(.48f).rotateY(-.58f);
        var bounds=item.bounds;
        float w=(float)bounds.getXsize()/2,h=(float)bounds.getYsize()/2,d=(float)bounds.getZsize()/2;
        Vector3f corner=new Vector3f();
        float extent=.005f;
        for(int n=0;n<8;n++){
            rotation.transformPosition(corner.set((n&4)==0?-w:w,(n&2)==0?-h:h,(n&1)==0?-d:d));
            extent=Math.max(extent,Math.max(Math.abs(corner.x),Math.abs(corner.y)));
        }
        float fit=extent*1.16f,range=Math.max(.1f,2*(w+h+d));
        return new Matrix4f().ortho(-fit,fit,-fit,fit,-range,range).mul(item.center(rotation));
    }

    private int renderIcon(Carry.Model item,Scene.Group group){
        int oldFrame=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING),oldProgram=glGetInteger(GL_CURRENT_PROGRAM);
        int oldVao=glGetInteger(GL_VERTEX_ARRAY_BINDING),oldArray=glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int oldUnit=glGetInteger(GL_ACTIVE_TEXTURE),oldRenderbuffer=glGetInteger(GL_RENDERBUFFER_BINDING);
        int oldDepth=glGetInteger(GL_DEPTH_FUNC);
        int[] viewport=new int[4];
        glGetIntegerv(GL_VIEWPORT,viewport);
        boolean blend=glIsEnabled(GL_BLEND),test=glIsEnabled(GL_DEPTH_TEST),cull=glIsEnabled(GL_CULL_FACE);
        boolean mask=glGetBoolean(GL_DEPTH_WRITEMASK),scissor=glIsEnabled(GL_SCISSOR_TEST);
        glActiveTexture(GL_TEXTURE0);int oldBlocks=glGetInteger(GL_TEXTURE_BINDING_2D);
        glActiveTexture(GL_TEXTURE1);int oldPaint=glGetInteger(GL_TEXTURE_BINDING_2D);
        int texture=0;
        try{
            if(program==0)program=Lighting.program(VERTEX,FRAGMENT);
            if(frame==0){
                frame=glGenFramebuffers();
                depth=glGenRenderbuffers();
                glBindRenderbuffer(GL_RENDERBUFFER,depth);
                glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT24,ICON_RES,ICON_RES);
            }
            texture=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,texture);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,ICON_RES,ICON_RES,0,GL_RGBA,GL_UNSIGNED_BYTE,0L);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,frame);
            glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
            glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth);
            if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
                throw new IllegalStateException("Inventory thumbnail framebuffer is incomplete");
            glViewport(0,0,ICON_RES,ICON_RES);
            glDisable(GL_SCISSOR_TEST);
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDepthMask(true);
            glClearBufferfv(GL_COLOR,0,new float[]{0,0,0,0});
            glClearBufferfv(GL_DEPTH,0,new float[]{1});
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program,"painted"),1);
            glUniform1i(glGetUniformLocation(program,"blocks"),0);
            glBindTexture(GL_TEXTURE_2D,scene.lighting.skins);
            glActiveTexture(GL_TEXTURE0);
            int blocks=Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getId();
            glBindTexture(GL_TEXTURE_2D,blocks);
            Lighting.matrix(program,"mvp",frame(item));
            group.mesh.bind();
            group.mesh.draw();
            return texture;
        }catch(RuntimeException e){
            if(texture!=0)glDeleteTextures(texture);
            throw e;
        }finally{
            glBindVertexArray(oldVao);glBindBuffer(GL_ARRAY_BUFFER,oldArray);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,oldFrame);
            glBindRenderbuffer(GL_RENDERBUFFER,oldRenderbuffer);
            glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
            glUseProgram(oldProgram);
            glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,oldPaint);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,oldBlocks);
            glActiveTexture(oldUnit);
            glDepthFunc(oldDepth);glDepthMask(mask);
            if(!test)glDisable(GL_DEPTH_TEST);
            if(cull)glEnable(GL_CULL_FACE);
            if(scissor)glEnable(GL_SCISSOR_TEST);
            if(blend)glEnable(GL_BLEND);
        }
    }

    private static void drawIcons(GuiGraphics g,int[] textures,int left,int top,int size){
        int shaderTexture=RenderSystem.getShaderTexture(0);
        int oldUnit=glGetInteger(GL_ACTIVE_TEXTURE),stateUnit=GlStateManager._getActiveTexture();
        int oldProgram=glGetInteger(GL_CURRENT_PROGRAM);
        var shader=RenderSystem.getShader();
        boolean blend=glIsEnabled(GL_BLEND),test=glIsEnabled(GL_DEPTH_TEST);
        RenderSystem.activeTexture(GL_TEXTURE0);glActiveTexture(GL_TEXTURE0);
        int oldTexture=glGetInteger(GL_TEXTURE_BINDING_2D);
        int priorSampler=glGetIntegeri(GL_SAMPLER_BINDING,0);
        float[] tint=RenderSystem.getShaderColor().clone();
        try{
            glBindSampler(0,0);
            RenderSystem.setShaderColor(1,1,1,1);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            Matrix4f pose=g.pose().last().pose();
            for(int i=0;i<textures.length;i++){
                if(textures[i]==0)continue;
                int x=left+i*(size+GAP)+2,y=top+2,endX=x+size-4,endY=y+size-4;
                RenderSystem.setShaderTexture(0,textures[i]);
                BufferBuilder buf=Tesselator.getInstance().getBuilder();
                buf.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX);
                buf.vertex(pose,x,y,0).uv(0,1).endVertex();
                buf.vertex(pose,x,endY,0).uv(0,0).endVertex();
                buf.vertex(pose,endX,endY,0).uv(1,0).endVertex();
                buf.vertex(pose,endX,y,0).uv(1,1).endVertex();
                BufferUploader.drawWithShader(buf.end());
            }
        }finally{
            RenderSystem.setShaderTexture(0,shaderTexture);
            RenderSystem.setShaderColor(tint[0],tint[1],tint[2],tint[3]);
            RenderSystem.setShader(()->shader);
            RenderSystem.defaultBlendFunc();
            if(!blend)RenderSystem.disableBlend();
            if(test)RenderSystem.enableDepthTest();
            GlStateManager._bindTexture(oldTexture);
            glBindTexture(GL_TEXTURE_2D,oldTexture);
            glBindSampler(0,priorSampler);
            RenderSystem.activeTexture(stateUnit);glActiveTexture(oldUnit);
            glUseProgram(oldProgram);
        }
    }

    private void clearIcons(){
        for(int texture:icons.values())glDeleteTextures(texture);
        icons.clear();
    }

    @Override public void close(){
        clearIcons();
        if(frame!=0)glDeleteFramebuffers(frame);
        if(depth!=0)glDeleteRenderbuffers(depth);
        if(program!=0)glDeleteProgram(program);
        frame=depth=program=0;
        scene=null;
        first=0;
    }
}
