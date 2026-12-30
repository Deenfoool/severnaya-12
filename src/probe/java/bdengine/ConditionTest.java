package bdengine;

import java.util.Properties;
import static bdengine.Condition.Food.*;

final class ConditionTest {
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    public static void main(String[] args){
        var calm=new Condition();var wind=new Condition();
        calm.advance(3600,-36,0,true,false,1);
        wind.advance(3600,-36,24,true,false,1);
        check(calm.stage()==1&&wind.stage()==3&&wind.pace()<calm.pace(),"wind chill");
        double t=wind.temperature;
        wind.advance(900,12,32,false,false,1);
        check(wind.temperature>t,"shelter");
        var hot=new Condition();hot.temperature=t;
        hot.advance(900,34,0,false,false,1);
        check(hot.temperature>wind.temperature,"radiator");
        wind.advance(7200,-40,30,true,false,1);
        check(wind.dead()&&wind.pace()==0&&wind.danger(),"hypothermia");
        var body=new Condition();
        body.advance(24*3600,17,0,false,false,1);
        body.morning();
        double fatigue=body.fatigue();
        check(fatigue>.7&&body.pace()<.9,"overnight");
        body.consume(COFFEE);
        check(body.fatigue()<fatigue&&body.energy==9,"coffee");
        body.advance(10800,17,0,false,false,1);
        check(body.caffeine==0&&body.missed==0&&body.fatigue()<.1,"morning recovery");
        double e=body.energy;
        body.consume(BREAD);body.consume(SOUP);
        check(body.energy==e+5,"meal cooldown");
        body.temperature=34;body.consume(TEA);
        body.advance(3600,8,0,false,false,1);
        check(body.temperature>34.5&&body.warmth==0,"hot tea");
        body.consume(SOUP);
        body.moved=true;body.eaten.add("slice");
        var p=new Properties();body.save(p);
        var copy=new Condition();copy.load(p);
        check(copy.temperature==body.temperature&&copy.meal==14400&&copy.moved&&copy.eaten.contains("slice"),"save");
        copy.advance(3600,20,0,false,true,1);copy.wake();
        check(copy.energy<30&&copy.missed>0,"short sleep");
        copy.advance(10800,20,0,false,false,1);
        check(copy.energy>38&&copy.missed==0,"short sleep recovery");
        copy.advance(28800,20,0,false,true,1);copy.wake();
        check(copy.energy==100&&copy.awake==0&&copy.temperature==36.7,"full sleep");
        System.out.println("Condition OK");
    }
}
