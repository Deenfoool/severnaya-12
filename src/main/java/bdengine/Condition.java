package bdengine;

import java.util.*;
import static java.lang.Math.*;

/** All durations except blink animation are in simulated seconds. */
final class Condition {
    enum Food { BREAD, SOUP, TEA, COFFEE }
    double temperature=36.7,energy=95,health=100;
    double caffeine,meal,drink,awake,missed,nap,warmth;
    final Set<String> eaten=new HashSet<>();
    boolean moved;
    private static double clip(double value){return max(0,min(1,value));}
    double cold(){return clip((36-temperature)/3.7);}
    double fatigue(){return clip((38-energy-22*clip(caffeine/1800))/38);}
    double pace(){return dead()?0:(1-.48*cold())*(1-.26*fatigue());}
    boolean dead(){return health<=0;}
    boolean danger(){return temperature<34.5||health<50;}
    int stage(){return temperature<32?4:temperature<34?3:temperature<35?2:temperature<36?1:0;}
    String state(){
        return switch(stage()){
            case 4 -> "Теряю сознание…";
            case 3 -> "Срочно в тепло!";
            case 2 -> "Руки не слушаются";
            case 1 -> "Знобит";
            default -> fatigue()>.6?"Глаза слипаются":fatigue()>.15?"Клонит в сон":"Самочувствие в норме";
        };
    }
    void advance(double seconds,double ambient,double wind,boolean outside,boolean sleeping,double severity){
        while(seconds>0&&!dead()){
            double dt=min(15,seconds),hours=dt/3600;
            seconds-=dt;
            // A winter coat provides a comfort band. Wind only acts in the open.
            double loss=max(0,8-ambient)*(outside?.028:.021)*(outside?1+min(32,wind)*.051:1)*severity;
            double recovery=max(0,ambient-7)*.17+(warmth>0?.95:0);
            temperature=max(29,min(36.7,temperature+(recovery-loss)*hours));
            if(temperature<32)health=max(0,health-hours*(95+55*(32-temperature)));
            else if(temperature>35.5)health=min(100,health+hours*12);
            caffeine=max(0,caffeine-dt);warmth=max(0,warmth-dt);
            meal=max(0,meal-dt);drink=max(0,drink-dt);
            if(sleeping){
                nap+=dt;
                energy=min(100,energy+hours*14.5);
            }else{
                awake+=dt;
                energy=max(0,energy-hours*(3.45+.7*cold()+(outside?.7:0)));
                if(missed>0){
                    double amount=min(missed,dt);
                    energy=min(100,energy+amount*38/10800);
                    missed-=amount;
                }
            }
        }
    }
    void wake(){
        if(nap>=7*3600)energy=100;
        else energy=min(energy,9+91*nap/(7*3600));
        awake=0;nap=0;caffeine=0;
        missed=energy<38?10800:0;
    }
    void morning(){
        if(awake>=18*3600){energy=min(energy,9);missed=10800;}
    }
    String refusal(Food food){
        boolean solid=food==Food.SOUP||food==Food.BREAD;
        if(solid&&meal>0)return "Недавно ел";
        if(!solid&&drink>0)return "Пока хватит горячего";
        if(food==Food.COFFEE&&caffeine>0)return "Кофе ещё действует";
        return "";
    }
    String consume(Food food){
        String reason=refusal(food);
        if(!reason.isEmpty())return reason;
        switch(food){
            case BREAD -> {energy=min(100,energy+5);meal=3600;return "Перекусил хлебом";}
            case SOUP -> {energy=min(100,energy+13);meal=4*3600;warmth=1800;return "Поел горячего супа";}
            case TEA -> {warmth=1800;drink=3600;return "Чай • понемногу согреваюсь";}
            case COFFEE -> {caffeine=2*3600;drink=3600;return "Кофе • взбодрился на пару часов";}
        }
        throw new AssertionError(food);
    }
    void save(Properties p){
        p.setProperty("condition",temperature+" "+energy+" "+health+" "+caffeine+" "+meal+" "+drink+" "+awake+" "+missed+" "+warmth+" "+moved);
        p.setProperty("food.eaten",String.join(",",eaten));
    }
    void load(Properties p){
        if(!p.containsKey("condition"))return;
        var a=p.getProperty("condition").split(" ");
        temperature=Double.parseDouble(a[0]);energy=Double.parseDouble(a[1]);health=Double.parseDouble(a[2]);
        caffeine=Double.parseDouble(a[3]);meal=Double.parseDouble(a[4]);drink=Double.parseDouble(a[5]);
        awake=Double.parseDouble(a[6]);missed=Double.parseDouble(a[7]);warmth=Double.parseDouble(a[8]);
        moved=Boolean.parseBoolean(a[9]);
        for(String id:p.getProperty("food.eaten","").split(","))if(!id.isBlank())eaten.add(id);
    }
}
