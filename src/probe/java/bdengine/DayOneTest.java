package bdengine;

import java.util.*;

final class DayOneTest {
    private static final Set<String> spoken=new HashSet<>();
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static void hear(String line){
        for(var e:DayOne.lines.entrySet())if(line.endsWith("  ·  "+e.getValue()))spoken.add(e.getKey());
    }
    private static DayOne resume(DayOne d){
        var p=new Properties();
        d.save(p);var copy=new DayOne();copy.load(p);
        check(copy.text().equals(d.text())&&copy.choosing()==d.choosing());
        if(d.choosing())check(copy.prompt().equals(d.prompt()));
        return copy;
    }
    private static void drain(DayOne d,int option){
        for(int i=0;d.busy()&&i<50;i++){
            if(d.choosing()){
                d.select(option);resume(d);d.answer();
            }else{
                hear(d.text());resume(d);d.tick(10,null);
            }
        }
        check(!d.busy());
    }
    private static void play(int option,boolean missed){
        var d=new DayOne();
        var outside=new DayOne.State(false,false,false,0,false);
        var room=new DayOne.State(true,false,false,0,false);
        var plant=new DayOne.State(true,true,false,0,false);
        d.tick(3,outside);check(!d.busy());
        d.tick(1,outside);drain(d,option);
        d.tick(4,outside);check(!d.busy());
        d.tick(1,room);drain(d,option);
        d.tick(101,room);drain(d,option);
        d.tick(1,plant);check(!d.busy());
        d.inspect();d.tick(1,plant);drain(d,option);
        d=resume(d);
        d.tick(1,room);check(!d.reported(0));
        var morning=new DayOne.State(true,false,true,0,false);
        d.receipt(0,"-24 °C, 1000 гПа, 9 м/с",true);
        d.tick(1,morning);drain(d,option);check(d.reported(0));
        d.tick(30,morning);drain(d,option);
        check(d.tick(30,morning));drain(d,option);
        check(!d.tick(30,morning)&&!d.busy());
        d.receipt(1,"Дневные данные",false);
        check(!d.busy());
        check(d.reported(1));
        if(missed){
            d.tick(5,new DayOne.State(true,false,true,2,true));drain(d,option);
            check(!d.complete()&&!d.reported(2));
        }
        var evening=new DayOne.State(true,false,true,2,true);
        d.receipt(2,"Вечерние данные",false);
        d.tick(5,evening);drain(d,option);check(d.reported(2));
        d.tick(5,evening);drain(d,option);
        d=resume(d);d.tick(50,evening);check(d.complete());
    }
    public static void main(String[] args){
        check(DayOne.intro(9.9).isEmpty()&&DayOne.intro(49).isEmpty());
        for(int i=0;i<1450;i++)hear(DayOne.intro(i/30.));
        for(int i=0;i<3;i++)play(i,i==1);
        var missing=new TreeSet<>(DayOne.lines.keySet());missing.removeAll(spoken);
        if(!missing.isEmpty()||spoken.size()!=68)throw new AssertionError(missing);
        System.out.println("Day one OK: "+spoken.size()+" cues");
    }
}
