package bdengine;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import static bdengine.BdeReader.*;
import static bdengine.Lighting.*;
import static org.lwjgl.opengl.GL33C.*;

final class Labels implements AutoCloseable {
    private static final float PIXEL=.025f;
    private static final int LIGHT=0xF000F0;
    private record Label(TextDisplay text,Matrix4f transform,Scene.Group group){}
    private record Batch(Scene.Group group,RenderType type,int alpha){}
    private record Mesh(Batch batch,VertexBuffer vertices,int texture,int mode){}
    private final List<Label> labels=new ArrayList<>();
    private final List<Mesh> meshes=new ArrayList<>();
    private Language translations;
    private String locale;


    void plate(String s,Matrix4f pose,JsonObject options,Scene.Group group){
        labels.add(new Label(new TextDisplay(s,s,s,options),pose,group));
    }
    void add(JsonObject node,double[] m,Scene.Group group){
        Matrix4f transform=new Matrix4f(
            (float)m[0],(float)m[4],(float)m[8],(float)m[12],
            (float)m[1],(float)m[5],(float)m[9],(float)m[13],
            (float)m[2],(float)m[6],(float)m[10],(float)m[14],
            (float)m[3],(float)m[7],(float)m[11],(float)m[15]);
        labels.add(new Label(textDisplay(node),transform.scale(PIXEL,-PIXEL,PIXEL),group));
    }

    private static int rgb(JsonObject options,String key,int fallback){
        try{return Integer.parseInt(string(options,key,"").replace("#",""),16)&0xffffff;}
        catch(NumberFormatException e){return fallback;}
    }

    private static int alpha(JsonObject options,String key,int fallback){
        try{return Math.round(255*Math.max(0,Math.min(1,Float.parseFloat(string(options,key,"")))));}
        catch(NumberFormatException e){return fallback;}
    }

    private static int lineLength(JsonObject options){
        try{return Math.max(1,Math.min(4096,Integer.parseInt(string(options,"lineLength","250"))));}
        catch(NumberFormatException e){return 250;}
    }

    private static BufferBuilder buffer(LinkedHashMap<Batch,BufferBuilder> batches,Batch batch){
        return batches.computeIfAbsent(batch,key->{
            var b=new BufferBuilder(4096);
            b.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            return b;
        });
    }

    private static void background(BufferBuilder b,Matrix4f m,float width,float height,int argb){
        b.vertex(m,-1,-1,0).color(argb).uv(0,0).uv2(LIGHT).endVertex();
        b.vertex(m,-1,height,0).color(argb).uv(0,0).uv2(LIGHT).endVertex();
        b.vertex(m,width,height,0).color(argb).uv(0,0).uv2(LIGHT).endVertex();
        b.vertex(m,width,-1,0).color(argb).uv(0,0).uv2(LIGHT).endVertex();
    }

    private void rebuild(Font font,String language){
        meshes.forEach(mesh->mesh.vertices.close());
        meshes.clear();
        var backgrounds=new LinkedHashMap<Batch,BufferBuilder>();
        var glyphs=new LinkedHashMap<Batch,BufferBuilder>();
        for(var label:labels){
            String display=label.text.localized(language);
            if(display.isEmpty())continue;
            JsonObject options=label.text.options();
            Style style=Style.EMPTY.withBold(flag(options,"bold")).withItalic(flag(options,"italic"))
                .withUnderlined(flag(options,"underline")).withStrikethrough(flag(options,"strikeThrough"))
                .withObfuscated(flag(options,"obfuscated"));
            var fontId=ResourceLocation.tryParse(string(options,"font","minecraft:default"));
            if(fontId!=null)style=style.withFont(fontId);
            var lines=font.split(Component.literal(display).setStyle(style),lineLength(options));
            int width=lines.stream().mapToInt(font::width).max().orElse(0);
            int step=font.lineHeight+1,height=step*lines.size();
            int opacity=alpha(options,"alpha",255),bgAlpha=alpha(options,"backgroundAlpha",0);
            var m=new Matrix4f(label.transform).translate(1-width/2f,-height,0);
            if(bgAlpha>0)background(buffer(backgrounds,new Batch(label.group,null,255)),m,width,height,
                bgAlpha<<24|rgb(options,"backgroundColor",0));
            if(opacity==0)continue;
            String alignment=string(options,"align","center");
            int color=0xff000000|rgb(options,"color",0xffffff);
            int y=0;
            for(var line:lines){
                int space=width-font.width(line);
                float x=switch(alignment){case "left"->0;case "right"->space;default->space/2f;};
                font.drawInBatch(line,x,y,color,false,m,
                    type->buffer(glyphs,new Batch(label.group,type,opacity)),Font.DisplayMode.NORMAL,0,LIGHT);
                y+=step;
            }
        }
        var textures=new LinkedHashMap<RenderType,Integer>();
        upload(backgrounds,textures);
        upload(glyphs,textures);
    }

    private void upload(LinkedHashMap<Batch,BufferBuilder> batches,LinkedHashMap<RenderType,Integer> textures){
        for(var entry:batches.entrySet()){
            Batch batch=entry.getKey();
            int texture=0,mode=0;
            if(batch.type!=null){
                texture=textures.computeIfAbsent(batch.type,type->{
                    type.setupRenderState();
                    try{return RenderSystem.getShaderTexture(0);}
                    finally{type.clearRenderState();}
                });
                mode=batch.type.toString().contains("text_intensity")?2:1;
            }
            var mesh=new VertexBuffer(VertexBuffer.Usage.STATIC);
            mesh.bind();
            mesh.upload(entry.getValue().end());
            meshes.add(new Mesh(batch,mesh,texture,mode));
        }
    }

    void prepare(){
        if(labels.isEmpty())return;
        var mc=Minecraft.getInstance();
        String language=mc.getLanguageManager().getSelected();
        if(language.equals(locale)&&translations==Language.getInstance())return;
        int unit=glGetInteger(GL_ACTIVE_TEXTURE),stateUnit=GlStateManager._getActiveTexture();
        int oldVao=glGetInteger(GL_VERTEX_ARRAY_BINDING),oldArray=glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int oldDepth=glGetInteger(GL_DEPTH_FUNC),shaderTexture=RenderSystem.getShaderTexture(0);
        int lightmapTexture=RenderSystem.getShaderTexture(2);
        boolean blend=glIsEnabled(GL_BLEND),depth=glIsEnabled(GL_DEPTH_TEST);
        var oldShader=RenderSystem.getShader();
        RenderSystem.activeTexture(GL_TEXTURE0);
        glActiveTexture(GL_TEXTURE0);
        int oldTexture=glGetInteger(GL_TEXTURE_BINDING_2D);
        try{
            rebuild(mc.font,language);
            locale=language;translations=Language.getInstance();
        }finally{
            glBindVertexArray(oldVao);glBindBuffer(GL_ARRAY_BUFFER,oldArray);
            RenderSystem.setShader(()->oldShader);
            RenderSystem.setShaderTexture(0,shaderTexture);
            RenderSystem.setShaderTexture(2,lightmapTexture);
            GlStateManager._bindTexture(oldTexture);
            glBindTexture(GL_TEXTURE_2D,oldTexture);
            RenderSystem.activeTexture(stateUnit);
            glActiveTexture(unit);
            RenderSystem.depthFunc(oldDepth);
            if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();
        }
    }

    void draw(int program){
        if(meshes.isEmpty())return;
        int oldProgram=glGetInteger(GL_CURRENT_PROGRAM),oldUnit=glGetInteger(GL_ACTIVE_TEXTURE);
        int oldVao=glGetInteger(GL_VERTEX_ARRAY_BINDING),oldArray=glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int oldDepth=glGetInteger(GL_DEPTH_FUNC),sampler=glGetIntegeri(GL_SAMPLER_BINDING,0);
        glActiveTexture(GL_TEXTURE0);
        int oldTexture=glGetInteger(GL_TEXTURE_BINDING_2D);
        try{
            glUseProgram(program);
            glUniform1i(glGetUniformLocation(program,"lettering"),1);
            
            RenderSystem.depthFunc(GL_LEQUAL);
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            glBindSampler(0,0);
            for(var mesh:meshes){
                Batch batch=mesh.batch;
                glBindTexture(GL_TEXTURE_2D,mesh.texture);
                glUniform1i(glGetUniformLocation(program,"mode"),mesh.mode);
                glUniform1f(glGetUniformLocation(program,"opacity"),batch.alpha/255f);
                matrix(program,"model",batch.group.model());
                mesh.vertices.bind();
                mesh.vertices.draw();
            }
        }finally{
            glBindVertexArray(oldVao);glBindBuffer(GL_ARRAY_BUFFER,oldArray);
            glUniform1i(glGetUniformLocation(program,"lettering"),0);glUseProgram(oldProgram);
            glBindSampler(0,sampler);
            glBindTexture(GL_TEXTURE_2D,oldTexture);
            glActiveTexture(oldUnit);
            RenderSystem.depthFunc(oldDepth);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }

    @Override public void close(){
        meshes.forEach(mesh->mesh.vertices.close());
        meshes.clear();

    }
}
