package dev.deenfoool.polus90;

import com.cinemamod.mcef.MCEF;
import com.cinemamod.mcef.MCEFBrowser;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.*;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import java.io.*;
import java.nio.file.*;
import java.util.Locale;
import java.util.UUID;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class Polus implements ClientModInitializer {
    static final int WIDTH=800, HEIGHT=600;
    private MCEFBrowser browser;
    private Disk disk;
    private int photoTicks;
    private ClientWorld world;
    private Vec3d origin;
    private boolean pressed, power=true;
    private int ticks;
    private float[] mesh;
    private static final Identifier DESK=Identifier.of("polus90","desk.png");
    private static final float[] DISPLAY={
        -.266f,1.7235f,.001f,0,0, .266f,1.7235f,.001f,1,0,
        .266f,1.3245f,.001f,1,1, -.266f,1.3245f,.001f,0,1
    };

    @Override public void onInitializeClient(){
        ClientCommandRegistrationCallback.EVENT.register((dispatcher,registry)-> dispatcher.register(literal("polus")
            .executes(c->command("open"))
            .then(literal("place").executes(c->command("place")))
            .then(literal("remove").executes(c->command("remove")))
            .then(literal("photo").executes(c->command("photo")))
            .then(literal("power").executes(c->command("power")))));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.LAST.register(this::render);
        ClientLifecycleEvents.CLIENT_STOPPING.register(c->dispose());
    }

    private InputStream asset(String name) throws IOException {
        var stream=Polus.class.getResourceAsStream("/assets/polus90/"+name);
        if(stream==null)throw new FileNotFoundException(name);
        return stream;
    }

    private void start(MinecraftClient mc) throws IOException {
        if(browser!=null)return;
        if(!MCEF.isInitialized())throw new IOException("MCEF ещё не готов");
        if(mesh==null){
            try(var in=new DataInputStream(asset("desk.bin"))){
                int n=in.readInt();
                if(n<4||n>100000||n%4!=0)throw new IOException("Неверная сетка");
                float[] data=new float[n*5];
                for(int i=0;i<data.length;i++)data[i]=in.readFloat();
                mesh=data;
            }
        }
        Path base=FabricLoader.getInstance().getGameDir().resolve("polus90");
        Files.createDirectories(base);
        var page=base.resolve("index.html");
        try(var in=asset("index.html")){Files.copy(in,page,StandardCopyOption.REPLACE_EXISTING);}
        String save=mc.getServer().getSavePath(WorldSavePath.ROOT).toAbsolutePath().normalize().toString();
        String url=page.toUri().toASCIIString()+"?fabric&world="+UUID.nameUUIDFromBytes(save.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        disk=new Disk(base.resolve(url.substring(url.indexOf("world=")+6)+".json"));
        try{
            browser=MCEF.createBrowser(url,false,WIDTH,HEIGHT);
            disk.attach(browser);
        }catch(RuntimeException ex){disk.close();disk=null;throw ex;}
        browser.useBrowserControls(false);
        world=mc.world;
    }

    private int command(String action){
        var mc=MinecraftClient.getInstance();
        if(mc.player==null||mc.getServer()==null||!mc.isInSingleplayer()){
            if(mc.player!=null)mc.player.sendMessage(Text.literal("ПОЛЮС-90 работает в одиночном мире."),false);
            return 0;
        }
        if(action.equals("remove")){origin=null;return 1;}
        try{start(mc);}catch(Exception e){
            mc.player.sendMessage(Text.literal("ПОЛЮС-90: "+e.getMessage()),false);return 0;
        }
        switch(action){
            case "place" -> {
                origin=mc.player.getPos().add(0,0,-1.7);
                mc.player.sendMessage(Text.literal("Стол установлен к северу от вас. Наведите прицел на экран и нажмите ПКМ."),false);
            }
            case "photo" -> photoTicks=28;
            case "power" -> {power=!power;sync(mc);}
            default -> mc.send(()->{if(browser!=null&&mc.world==world)mc.setScreen(new Terminal(browser));});
        }
        return 1;
    }

    private void sync(MinecraftClient mc){
        long time=mc.world.getTimeOfDay();
        int minutes=(int)((time%24000)*1440/24000+360)%1440;
        String js=String.format(Locale.ROOT,"window.Polus && window.Polus.update({time:'%02d:%02d',day:%d,power:%b});",
            minutes/60,minutes%60,time/24000+1,power);
        browser.executeJavaScript(js,browser.getURL(),0);
    }

    private Paper paper;
    private void paperTick(MinecraftClient mc){
        if(paper==null)paper=new Paper();
        if(paper.pending!=null&&browser!=null&&!(mc.currentScreen instanceof Terminal))browser.executeJavaScript("if(window.s12Open)window.s12Open('close')",browser.getURL(),0);
        if(mc.player==null || mc.world==null || !mc.isInSingleplayer() || mc.getServer()==null){
            paper.reset();return;
        }
        if(world!=null&&mc.world!=world){paper.reset();return;}
        try{
            String id=paper.poll(mc);
            if(id==null)return;
            start(mc);
            if(paper.pending==null){
                paper.pending=id;
                mc.setScreen(new Terminal(browser));
            }
            if(mc.currentScreen instanceof Terminal){
                String script="if(window.s12Open&&!window.s12Ticket"+paper.ticket+"){window.s12Ticket"+paper.ticket+"=1;window.s12Open('"+id+"',true)}";
                browser.executeJavaScript(script,browser.getURL(),0);
            }
        }catch(Exception e){
            paper.pending=null;
            mc.player.sendMessage(Text.literal("Планшет: "+e.getMessage()),true);
        }
    }
    private void tick(MinecraftClient mc){
        paperTick(mc);
        if(browser==null)return;
        if(mc.world!=world||mc.player==null){dispose();return;}
        if(++ticks%10==0)sync(mc);
        if(photoTicks>0&&--photoTicks==0&&mc.currentScreen==null){
            try(var source=net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(mc.getFramebuffer());
                var small=new net.minecraft.client.texture.NativeImage(400,Math.max(1,400*source.getHeight()/source.getWidth()),false)){
                source.resizeSubRectTo(0,0,source.getWidth(),source.getHeight(),small);
                String encoded=java.util.Base64.getEncoder().encodeToString(small.getBytes());
                browser.executeJavaScript("window.Polus && Polus.update({photo:{name:'Кадр "+mc.world.getTime()+"',url:'data:image/png;base64,"+encoded+"'}})",browser.getURL(),0);
            }catch(Exception e){mc.player.sendMessage(Text.literal("Кадр недоступен"),false);}
        }
        boolean down=GLFW.glfwGetMouseButton(mc.getWindow().getHandle(),GLFW.GLFW_MOUSE_BUTTON_RIGHT)==GLFW.GLFW_PRESS;
        if(down&&!pressed&&mc.currentScreen==null&&origin!=null){
            Vec3d eye=mc.player.getEyePos(),dir=mc.player.getRotationVec(1);
            if(dir.z<-.01){
                double t=(origin.z-eye.z)/dir.z;
                Vec3d p=eye.add(dir.multiply(t)).subtract(origin);
                if(t>0&&t<2.6&&Math.abs(p.x)<.33&&Math.abs(p.y-1.524)<.26
                    &&mc.player.raycast(t,1,false).getType()==net.minecraft.util.hit.HitResult.Type.MISS)
                    mc.setScreen(new Terminal(browser));
            }
        }
        pressed=down;
    }

    private void dispose(){
        if(disk!=null){disk.close();disk=null;}photoTicks=0;
        if(browser!=null){browser.close();browser=null;}
        origin=null;world=null;power=true;pressed=false;
    }

    static void draw(float[] data,Matrix4f mat){
        var buf=Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS,VertexFormats.POSITION_TEXTURE_COLOR);
        for(int i=0;i<data.length;i+=5)
            buf.vertex(mat,data[i],data[i+1],data[i+2]).texture(data[i+3],data[i+4]).color(255,255,255,255);
        BufferRenderer.drawWithGlobalProgram(buf.end());
    }

    private void render(WorldRenderContext ctx){
        if(origin==null||browser==null||ctx.world()!=world)return;
        var pos=origin.subtract(ctx.camera().getPos());
        if(pos.lengthSquared()>48*48)return;
        var mat=new Matrix4f(ctx.positionMatrix()).translate((float)pos.x,(float)pos.y,(float)pos.z);
        RenderSystem.enableDepthTest();RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0,DESK);draw(mesh,mat);
        int tex=browser.getRenderer().getTextureID();
        if(tex>0){RenderSystem.setShaderTexture(0,tex);draw(DISPLAY,mat);}
        RenderSystem.setShaderTexture(0,0);RenderSystem.enableCull();
    }
}
