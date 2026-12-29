package dev.deenfoool.polus90;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.HitResult;
import org.lwjgl.glfw.GLFW;
import java.io.*;
import java.nio.file.*;
import java.util.*;

final class Paper {
    private final List<String[]> rows=new ArrayList<>();
    private boolean prev,cal;
    private int repeats,clock;
    private double[] offset=new double[3];
    private Path config;
    String pending;
    int ticket;
    void reset(){config=null;pending=null;prev=cal=false;offset=new double[3];}
    private double number(String value){
        double v=Double.parseDouble(value);if(!Double.isFinite(v))throw new IllegalArgumentException("Координаты");return v;
    }
    private void init(MinecraftClient mc)throws IOException {
        if(rows.isEmpty()){
            try(var in=Paper.class.getResourceAsStream("/assets/polus90/sheets.tsv")){
                for(String s:new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).split("\n")){
                    String[] a=s.split("\t");if(a.length==7&&a[0].matches("[a-z0-9_]+"))rows.add(a);
                }
            }
        }
        Path path=mc.getServer().getSavePath(WorldSavePath.ROOT).resolve("s12-paper-origin.txt");
        config=path;
        if(Files.exists(path)){
            String[] a=Files.readString(path).trim().split("\\s+");
            offset=new double[]{number(a[0]),number(a[1]),number(a[2])};
        }
    }
    private boolean down(long w,int key){return GLFW.glfwGetKey(w,key)==1;}
    String poll(MinecraftClient mc)throws IOException{
        if(config==null)init(mc);
        long win=mc.getWindow().getHandle();
        boolean e=down(win,69),b=down(win,66),r=down(win,82);
        boolean fresh=!prev&&(b||e||r);prev=b||e||r;
        boolean set=down(win,297)&&down(win,340);
        if(set&&!cal&&mc.currentScreen==null){
            Vec3d p=mc.player.getPos();
            offset=new double[]{p.x-51.6,p.y-.548125,p.z-10.42};
            Files.writeString(config,offset[0]+" "+offset[1]+" "+offset[2]);
            mc.player.sendMessage(Text.literal("Листы привязаны к точке высадки V44"),true);
        }
        cal=set;
        if(pending!=null){
            if(mc.currentScreen instanceof Terminal){if(++repeats<120)return pending;return null;}
            pending=null;
        }
        if(mc.currentScreen!=null&&!(e&&fresh&&mc.currentScreen instanceof InventoryScreen))return null;
        if(b&&fresh&&mc.currentScreen==null){ticket++;repeats=0;return "board";}
        if(!fresh&&++clock%5!=0)return null;
        Vec3d eye=mc.player.getEyePos(),dir=mc.player.getRotationVec(1);
        String id=select(new double[]{eye.x-offset[0],eye.y-offset[1],eye.z-offset[2]},new double[]{dir.x,dir.y,dir.z},mc);
        if(id==null)return null;
        if(fresh&&(e||r)){ticket++;repeats=0;return id;}
        if(clock%20==0)mc.player.sendMessage(Text.literal("[E / R] Изучить   ·   [B] Планшет"),true);
        return null;
    }
    private String select(double[] pos,double[] ray,MinecraftClient mc){
        String hit=null;double nearest=2.25;
        for(String[] row:rows){
            double enter=0,exit=nearest;
            for(int i=0;i<3;i++){
                double mid=number(row[i+1])-pos[i],half=number(row[i+4])*.5+.022;
                if(Math.abs(ray[i])<1e-8){if(Math.abs(mid)>half)exit=-1;}
                else{
                    double a=(mid-half)/ray[i],b=(mid+half)/ray[i];
                    enter=Math.max(enter,Math.min(a,b));exit=Math.min(exit,Math.max(a,b));
                }
                if(exit<enter)break;
            }
            if(enter<=exit&&enter<nearest){hit=row[0];nearest=enter;}
        }
        if(hit!=null&&mc.player.raycast(Math.max(0,nearest-.055),1,false).getType()!=HitResult.Type.MISS)return null;
        return hit;
    }
}
