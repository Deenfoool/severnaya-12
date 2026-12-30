package bdengine;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

final class AndreyVoice {
    record Line(double duration,String text){}
    static final Map<String,Line> lines=new LinkedHashMap<>();
    static {
        try(var reader=new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                AndreyVoice.class.getResourceAsStream("/assets/bdengine/andrey.tsv")),StandardCharsets.UTF_8))){
            for(String row:reader.lines().toList()){
                String[] fields=row.split("\t",3);
                lines.put(fields[0],new Line(Double.parseDouble(fields[1]),fields[2]));
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    static double duration(String id){
        Line line=lines.get(id);
        return line==null?0:line.duration();
    }
    String current="";
    SimpleSoundInstance sound;
    void play(String id){
        if(!lines.containsKey(id))id="";
        if(current.equals(id))return;
        var manager=Minecraft.getInstance().getSoundManager();
        if(sound!=null)manager.stop(sound);
        sound=null;current=id;
        if(!id.isEmpty()){
            var event=Expedition.click("andrey."+id.toLowerCase(Locale.ROOT));
            sound=new SimpleSoundInstance(event.getLocation(),SoundSource.VOICE,1f,1f,RandomSource.create(),false,0,
                net.minecraft.client.resources.sounds.SoundInstance.Attenuation.NONE,0,0,0,true);
            manager.play(sound);
        }
    }

    private final Set<String> heard=new HashSet<>();
    private final Deque<String> pending=new ArrayDeque<>();
    private int day;
    private boolean inside,power;
    private double remaining;
    boolean mark(String id){return lines.containsKey(id)&&heard.add(id);}
    private void once(String id){
        if(heard.add(id))pending.addLast(id);
    }
    void transmission(int today){
        if(today==2)once("D02_06_A_001");
        else if(today==3)once("GEN_RAD_A_001");
    }
    void channelChanged(int today,int channel){
        if(today==3&&channel!=0)once("D03_02_A_001");
    }
    static boolean call(String id){
        return id.startsWith("D02_01")||id.startsWith("D03_01")||id.startsWith("D02_06")||id.startsWith("GEN_RAD");
    }
    void laterDay(Expedition g,double dt){
        int today=(int)g.day();
        boolean indoors=g.x>.17&&g.x<28.4&&g.z>.1&&g.z<19.32&&g.heightEye<5;
        boolean powered=g.scene.machinery.diesel.power();
        if(today!=day){
            pending.clear();remaining=0;play("");day=today;inside=indoors;power=powered;
            if(today==2||today==3)once(today==2?"D02_01_A_001":"D03_01_A_001");
        }
        if(today==2){
            if(inside&&!indoors)once("D02_02_A_001");
            if(!inside&&indoors&&heard.contains("D02_02_A_001"))once("D02_04_A_001");
        }else if(today==3){
            if(power&&!powered)once("D03_03_A_001");
            if(!power&&powered&&heard.contains("D03_03_A_001"))once("D03_03_A_007");
        }
        inside=indoors;power=powered;
        if(remaining<=0&&pending.isEmpty()){
            String remark=g.survival.remark();
            if(!remark.isEmpty())once(remark);
        }
        if(!g.receiver()&&call(current)){
            pending.addFirst(current);play("");remaining=0;
        }
        if(remaining<=0&&!pending.isEmpty()&&call(pending.peek())&&(!g.receiver()||g.scene.radio.sending())){
            play("");return;
        }
        if(remaining<=0){play(pending.isEmpty()?"":pending.removeFirst());remaining=duration(current)+.22;}
        remaining-=dt;
    }
    void save(Properties p){
        p.setProperty("voice.heard",String.join(",",heard));
        p.setProperty("voice.pending",String.join(",",pending));
        p.setProperty("voice.state",day+" "+inside+" "+power);
    }
    void load(Properties p){
        for(String id:p.getProperty("voice.heard","").split(","))if(lines.containsKey(id))heard.add(id);
        for(String id:p.getProperty("voice.pending","").split(","))if(lines.containsKey(id))pending.add(id);
        String[] state=p.getProperty("voice.state","0 false false").split(" ");
        day=Integer.parseInt(state[0]);inside=Boolean.parseBoolean(state[1]);power=Boolean.parseBoolean(state[2]);
    }
}
