package bdengine;

import java.util.*;

final class HeatingTest {
    private static void check(boolean test,String what){if(!test)throw new AssertionError(what);}
    private static Heating warm(){
        var h=new Heating();
        h.adjust(Heating.BOILER,2);
        h.tick(8*3600,-26,10,true,1);
        return h;
    }
    public static void main(String[] args){
        var h=new Heating();
        h.inspect(7);h.tick(3600,-26,10,true,1);
        check(!h.inspected,"standby cannot complete inspection");
        h.adjust(Heating.BOILER,2);
        h.tick(3600,-26,10,true,1);h.inspect(7);h.tick(1,-26,10,true,1);
        check(h.inspected&&h.metal[7]>39,"working radiator");
        h=warm();
        int bed=Heating.Room.BEDROOM.ordinal();
        check(h.air[bed]>18&&h.air[bed]<24,"normal bedroom");
        double initial=h.air[bed];
        h.adjust(7,-4);h.tick(7200,-26,10,true,1);
        check(h.air[bed]<initial-5&&h.metal[7]<h.metal[6]-15,"independent valve");
        Properties saved=new Properties();h.save(saved);
        var copy=new Heating();copy.load(saved);
        var again=new Properties();copy.save(again);
        check(again.equals(saved),"saves");
        var cold=warm();cold.tick(3600,-26,10,false,0);
        check(!cold.pump&&cold.water<40&&cold.air[bed]<initial,"blackout");
        cold.tick(7200,-26,10,true,1);
        check(cold.pump&&cold.water>45,"power restored");
        var open=warm();open.entrance=1;open.vestibule=1;open.door[bed]=1;
        open.tick(3600,-26,16,true,1);
        var shut=warm();shut.entrance=1;shut.tick(3600,-26,16,true,1);
        check(open.air[0]<shut.air[0]-5&&open.air[bed]<shut.air[bed],"draft");
        var plant=new Diesel();
        plant.demand(20,false);double idle=plant.rate();
        plant.demand(20,false,shut.requested());
        check(plant.rate()>idle,"electrical load");
        plant.adjust(21,-1);plant.tick(6);
        check(!plant.power(),"overload protection");
        var sleep=new Heating();var real=new Heating();
        sleep.mode=real.mode=3;
        for(int i=0;i<1920;i++)sleep.tick(15,-26,10,true,1);
        for(int i=0;i<28800;i++)real.tick(1,-26,10,true,1);
        check(Math.abs(sleep.air[bed]-real.air[bed])<.05,"sleep integration");
        System.out.printf(Locale.ROOT,"Heating OK. Bedroom %.1f, valve closed %.1f, hall open %.1f, hall vestibule closed %.1f%n",
            initial,h.air[bed],open.air[0],shut.air[0]);
    }
}
