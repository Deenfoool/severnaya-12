package dev.deenfoool.polus90;

import com.cinemamod.mcef.MCEFBrowser;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

final class Terminal extends Screen {
    private final MCEFBrowser browser;
    private int left,top,w,h;
    private float[] quad;
    Terminal(MCEFBrowser browser){super(Text.literal("ПОЛЮС-90"));this.browser=browser;}
    @Override protected void init(){
        w=Math.min(width,height*4/3);h=w*3/4;left=(width-w)/2;top=(height-h)/2;
        quad=new float[]{left,top,0,0,0,left+w,top,0,1,0,left+w,top+h,0,1,1,left,top+h,0,0,1};
        browser.setFocus(true);
    }
    @Override public boolean shouldPause(){return false;}
    @Override public void removed(){browser.executeJavaScript("window.Polus && Polus.flush()",browser.getURL(),0);browser.setFocus(false);}
    @Override public void render(DrawContext ctx,int mouseX,int mouseY,float delta){
        ctx.fill(0,0,width,height,0xff020808);ctx.draw();
        int tex=browser.getRenderer().getTextureID();
        if(tex<=0)return;
        RenderSystem.disableDepthTest();RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0,tex);
        Polus.draw(quad,ctx.getMatrices().peek().getPositionMatrix());
        RenderSystem.setShaderTexture(0,0);RenderSystem.enableCull();RenderSystem.enableDepthTest();
    }
    private int x(double x){return (int)((x-left)*Polus.WIDTH/w);}
    private int y(double y){return (int)((y-top)*Polus.HEIGHT/h);}
    @Override public void mouseMoved(double a,double b){browser.sendMouseMove(x(a),y(b));}
    @Override public boolean mouseClicked(double a,double b,int button){
        if(a>=left&&a<left+w&&b>=top&&b<top+h)browser.sendMousePress(x(a),y(b),button);
        return true;
    }
    @Override public boolean mouseReleased(double a,double b,int button){browser.sendMouseRelease(x(a),y(b),button);return true;}
    @Override public boolean mouseScrolled(double a,double b,double dx,double dy){browser.sendMouseWheel(x(a),y(b),dy,0);return true;}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==GLFW.GLFW_KEY_ESCAPE){close();return true;}
        browser.sendKeyPress(key,scan,mods);return true;
    }
    @Override public boolean keyReleased(int key,int scan,int mods){browser.sendKeyRelease(key,scan,mods);return true;}
    @Override public boolean charTyped(char c,int mods){browser.sendKeyTyped(c,mods);return true;}
}
