package bdengine;

import java.io.IOException;
import java.nio.file.*;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

final class Subtitles {
    static boolean enabled=true,background=true;
    static int size=1;
    static final String[] sizes={"Мелкий","Средний","Крупный"};
    private static final float[] scales={1,1.25f,1.55f};
    private static final Path file=Minecraft.getInstance().gameDirectory.toPath().resolve("config/severnaya-subtitles.properties");
    static {
        if(Files.isRegularFile(file))try(var in=Files.newInputStream(file)){
            var p=new Properties();p.load(in);
            enabled=Boolean.parseBoolean(p.getProperty("enabled","true"));
            background=Boolean.parseBoolean(p.getProperty("background","true"));
            size=Math.max(0,Math.min(2,Integer.parseInt(p.getProperty("size","1"))));
        }catch(IOException|IllegalArgumentException e){System.err.println(e);}
    }
    static void save(){
        var p=new Properties();
        p.setProperty("enabled",""+enabled);p.setProperty("background",""+background);p.setProperty("size",""+size);
        try{
            Files.createDirectories(file.getParent());
            try(var out=Files.newOutputStream(file)){p.store(out,null);}
        }catch(IOException e){System.err.println(e);}
    }
    static void draw(GuiGraphics g,String text,int width,int bottom){
        if(enabled)prompt(g,text,width,bottom);
    }
    static void prompt(GuiGraphics g,String text,int width,int bottom){
        if(text.isEmpty())return;
        var font=Minecraft.getInstance().font;
        float scale=scales[size];
        int max=Math.min(380,(int)((width-30)/scale));
        var lines=font.split(Component.literal(text),max);
        int w=0;
        for(var line:lines)w=Math.max(w,font.width(line));
        int h=lines.size()*11;
        g.pose().pushPose();
        g.pose().translate(width/2f,bottom-scale*h,0);
        g.pose().scale(scale,scale,1);
        if(background)g.fill(-w/2-6,-4,w/2+6,h+2,0xd0080d12);
        int y=0;
        for(var line:lines){
            g.drawString(font,line,-font.width(line)/2,y,0xfffcf6e8,true);
            y+=11;
        }
        g.pose().popPose();
    }
}
