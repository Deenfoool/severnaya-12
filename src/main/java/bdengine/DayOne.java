package bdengine;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** First shift. Queue entries are script IDs, question markers or a saved measurement snapshot. */
final class DayOne {
    static final Map<String,String> lines=new HashMap<>();
    static {
        try(var in=new BufferedReader(new InputStreamReader(
            DayOne.class.getResourceAsStream("/assets/bdengine/day1.tsv"),StandardCharsets.UTF_8))){
            for(String line:in.lines().toList()){
                String[] pair=line.split("\t",2);
                lines.put(pair[0],pair[1]);
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    private static final double[] times={10,13,15,17,23,27,30,32,37,40,44,45,48.33};
    private static final String[] intro={"DRV_001","DRV_002","A_001","DRV_003","DRV_004","DRV_005",
        "A_002","DRV_006","DRV_007","DRV_008","A_003","DRV_009"};
    static String intro(double seconds){String id=introId(seconds);return id.isEmpty()?"":line(id);}
    static String introId(double seconds){
        for(int i=0;i<intro.length;i++)
            if(seconds>=times[i]&&seconds<times[i+1])return "INTRO_"+intro[i];
        return "";
    }
    private static String line(String id){
        if(id.startsWith("="))return "Андрей  ·  "+id.substring(1);
        String who=id.contains("_V_")?"Виктор":id.contains("_DRV_")?"Водитель":"Андрей";
        return who+"  ·  "+Objects.requireNonNull(lines.get(id),id);
    }
    private final Deque<String> queue=new ArrayDeque<>();
    private final Set<String> done=new HashSet<>();
    private double elapsed,age;
    private int selected;
    private void say(int part,String sequence){
        for(String code:sequence.split(" "))queue.add(code.startsWith("?")?code:
            "D01_0"+part+"_"+code.charAt(0)+"_00"+code.charAt(1));
    }
    boolean choosing(){return !queue.isEmpty()&&queue.peek().startsWith("?");}
    String cue(){return queue.isEmpty()?"":queue.peek();}
    boolean busy(){return !queue.isEmpty();}
    String text(){return busy()&&!choosing()?line(queue.peek()):"";}
    private String[] options(){
        return switch(queue.element()){
            case "?arrival" -> new String[]{"01_A_001","01_A_002","01_A_003"};
            case "?room" -> new String[]{"02_A_002","02_A_003","02_A_004"};
            case "?talk" -> new String[]{"05_A_001","05_A_002","05_A_003"};
            case "?heat" -> new String[]{"","03_A_004"};
            case "?noise" -> new String[]{"06_A_002",""};
            default -> throw new IllegalStateException(queue.element());
        };
    }
    String prompt(){
        String[] list=options();
        String id=list[selected];
        return "◀ "+(selected+1)+"/"+list.length+" ▶   "+(id.isEmpty()?"Промолчать":lines.get("D01_"+id))+"   [Enter / V]";
    }
    void select(int delta){selected=Math.floorMod(selected+delta,options().length);}
    void answer(){
        String code=queue.remove();
        var tail=new ArrayDeque<>(queue);
        queue.clear();
        int i=selected;
        elapsed=0;selected=0;
        switch(code){
            case "?arrival" -> say(1,"A"+(i+1)+" V"+(i+2)+" V5 A4 V6");
            case "?room" -> say(2,"A"+(i+2)+" V"+(i+2)+" V5 A5 ?heat");
            case "?heat" -> {if(i==1)say(3,"A4 V5");}
            case "?talk" -> say(5,"A"+(i+1)+" V"+(i+2)+" A4 V5");
            case "?noise" -> {if(i==0)say(6,"A2 V1 A3");}
        }
        queue.addAll(tail);
    }
    record State(boolean inside,boolean powered,boolean windy,int period,boolean late){}
    boolean has(String flag){return done.contains(flag);}
    boolean heard(String cue){return has("D01_"+cue);}
    void inspect(){done.add("inspected");}
    boolean reported(int period){return done.contains("report"+period);}
    void receipt(int period,String summary,boolean radio){
        if(!done.add("report"+period))return;
        if(radio){
            say(4,"A3 V4");queue.add("="+summary);say(4,"V5");
        }
        age=0;
    }
    boolean complete(){return done.contains("end")&&!busy();}
    // Return true for the one physical knock, before Андрей comments on it.
    boolean tick(double dt,State s){
        age+=dt;
        if(busy()){
            elapsed+=dt;
            if(choosing()){
                if(elapsed>=12)answer();
            }else if(elapsed>=Math.max(AndreyVoice.duration(cue())+.18,Math.max(1.9,.45+text().length()/15.))){
                String finished=queue.remove();
                if(finished.startsWith("D01_"))done.add(finished);
                elapsed=0;
            }
            return false;
        }
        if(age<4||complete())return false;
        if(done.add("arrival"))say(1,"V1 ?arrival");
        else if(!done.contains("inside")){
            if(s.inside){done.add("inside");say(2,"A1 V1 ?room");age=0;}
        }else if(s.late&&reported(2)){
            done.add("end");say(7,"A1 V2 A3 V3");
        }else if(!done.contains("plant")){
            if(s.late&&!reported(2)&&!done.contains("missed")){
                done.add("missed");say(7,"A1 V1 A2");
            }else if(s.powered&&done.contains("inspected")){
                done.add("plant");say(3,"A1 V1 A2 V2");
                say(4,"V1 A1 V2 A2 V3");
            }else if(age>=100&&done.add("reminder"))say(3,"V3 A3 V4");
        }else if(s.late){
            if(done.add("missed"))say(7,"A1 V1 A2");
        }else if((reported(0)||reported(1))&&age>25&&s.inside){
            if(done.add("talk")){say(5,"V1 ?talk");age=0;}
            else if(s.windy&&done.add("knock")){say(6,"A1 ?noise");return true;}
        }
        return false;
    }
    void save(Properties p){
        p.setProperty("shift1.events",String.join(",",done));
        p.setProperty("shift1.queue",String.join("\n",queue));
        p.setProperty("shift1.time",age+" "+elapsed+" "+selected);
    }
    void load(Properties p){
        done.clear();queue.clear();
        for(String id:p.getProperty("shift1.events","").split(","))if(!id.isEmpty())done.add(id);
        for(String id:p.getProperty("shift1.queue","").split("\n"))
            if(lines.containsKey(id)||id.startsWith("=")||id.startsWith("?"))queue.add(id);
        String[] state=p.getProperty("shift1.time","0 0 0").split(" ");
        age=Double.parseDouble(state[0]);elapsed=Double.parseDouble(state[1]);selected=Integer.parseInt(state[2]);
    }
}
