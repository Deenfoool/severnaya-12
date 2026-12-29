package bdengine;

import java.util.Properties;

final class PlantTest {
    private static void check(boolean ok,String step){
        if(!ok)throw new AssertionError(step);
    }
    private static void near(double a,double b,String step){
        check(Math.abs(a-b)<1e-6,step+" "+a+" != "+b);
    }
    private static Diesel restore(Diesel d){
        Properties save=new Properties();
        d.save(save);
        Diesel copy=new Diesel();
        copy.load(save);
        return copy;
    }
    public static void main(String[] args){
        var d=new Diesel();
        check(d.power(),"initial supply");
        near(d.position(27),.5,"50 Hz on 45..55");
        d.tick(3600);
        near(d.litres,237.3,"nominal hourly consumption");
        d.use(14);check(!d.power(),"stop");
        d.use(19);d.tick(1);
        d=restore(d);
        d.use(56);check(!d.power(),"starter interlock");
        d.tick(1.5);check(d.power(),"standby connected");
        d.use(45);check(!d.power(),"breaker");
        d.use(45);d.use(23);check(!d.power(),"closed feed");
        check(d.use(19).contains("коллекторе"),"blocked start");
        d.use(23);d.use(19);d.tick(3);
        d=restore(d);
        check(d.power()&&d.position(23)==.375,"restore economy");
        double initial=d.litres;
        d.tick(3600);
        near(initial-d.litres,2.35,"economy");
        d.demand(35,true);d.tick(4);
        check(d.power(),"trip delay");
        d=restore(d);d.demand(35,true);d.tick(1.1);
        check(!d.power()&&d.alarm!=null,"overload trips network");
        d.adjust(23,1);d.use(45);check(d.power(),"reset");
        d.use(13);d.tick(3);
        near(d.reading(29)+d.reading(53),d.reading(41),"current sharing");
        check(d.reading(29)>0&&d.reading(53)>0,"both running");
        double rate=d.rate();d.demand(0,false);check(d.rate()<rate,"lighting load");
        d.tick(3600*200);
        check(d.litres==0&&!d.power(),"empty tank");
        d.use(75);d.tick(10);near(d.litres,3,"battery pump");
        d=restore(d);d.tick(900);
        check(d.litres==240&&!d.transfer,"automatic shutoff");
        near(d.reserve,1920,"reserve");
        d.use(76);d.use(13);d.tick(3);check(!d.power(),"tank valve");
        d.use(76);check(!d.power(),"no automatic restart");
        d.use(13);d.tick(3);check(d.power(),"restart");
        d.litres=10;d.use(75);d.use(19);
        var slow=restore(d);
        d.tick(28800);
        for(int i=0;i<28800;i++)slow.tick(1);
        near(d.litres,slow.litres,"overnight burn");near(d.reserve,slow.reserve,"overnight transfer");
        d.reserve=1;d.use(75);d.tick(3);
        check(d.reserve==0&&!d.transfer,"empty reserve");
        var old=new Properties();d.save(old);
        old.setProperty("diesel.0","2 true 79.0");old.setProperty("diesel.1","1 false 18.0");
        old.remove("diesel.overload");d.load(old);
        check(d.power()&&d.reading(11)==1500,"legacy save");
        for(int base:new int[]{31,43,55}){
            d.use(base+3);near(d.position(base),1,"disconnect");
            d.use(base+1);near(d.position(base),0,"connect");
            for(int i:new int[]{0,2,4,5}){
                double v=d.position(base+i);d.use(base+i);
                check(v!=d.position(base+i),"moving control "+(base+i));d.use(base+i);
            }
        }
        for(int n=9;n<=60;n++)check(d.position(n)>=0&&d.position(n)<=1,"travel "+n);
        System.out.println("Diesel OK");
    }
}
