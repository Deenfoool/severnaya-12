package bdengine;

import java.util.*;

final class WeatherTest {
    static Atmosphere start(){
        var w=new Atmosphere();
        var p=new Properties();
        p.setProperty("weather","0 0 -31 1 0 0 0 0 0");
        w.restore(p);
        w.advance(0,0,1);
        return w;
    }
    static void same(double a,double b){
        if(!(Math.abs(a-b)<1e-6))throw new AssertionError(a+" != "+b);
    }
    public static void main(String[] args){
        var w=start();
        double first=w.pressure;
        if(!"Пурга".equals(w.condition))throw new AssertionError("Arrival");
        w.advance(180,180,1);
        if(Math.abs(w.pressure-first)<1)throw new AssertionError("Pressure drive");
        System.out.println("180s pressure delta "+(w.pressure-first));
        var states=new HashSet<String>();
        double maxAurora=0,minRange=100,maxRange=0;
        for(int t=0;t<30*86400;t+=30){
            w.advance(t,0,1+(t+11760)/86400);
            states.add(w.condition);
            if(!(w.visibility>=14&&w.visibility<=96&&w.direction>=0&&w.direction<360
                &&w.speed>=0&&w.speed<=36&&w.snow>=0&&w.snow<=1&&w.humidity<=100))
                throw new AssertionError("Invalid atmosphere at "+t);
            if(w.snow>.1&&w.aurora>.01)throw new AssertionError("Aurora in snow");
            maxAurora=Math.max(maxAurora,w.aurora);
            minRange=Math.min(minRange,w.visibility);maxRange=Math.max(maxRange,w.visibility);
        }
        if(maxAurora<.8||states.size()!=8||minRange>17||maxRange<93)throw new AssertionError(states);
        var fast=start();var normal=start();
        for(int i=1;i<=3600*30;i++)normal.advance(i/30.,1./30,1);
        for(int i=15;i<=3600;i+=15)fast.advance(i,15,1);
        same(fast.water,normal.water);same(fast.accumulation,normal.accumulation);
        same(fast.minimum,normal.minimum);same(fast.rotor,normal.rotor);
        same(fast.driftX,normal.driftX);same(fast.driftZ,normal.driftZ);
        same(fast.sweepX,normal.sweepX);same(fast.sweepZ,normal.sweepZ);
        var frozen=start();frozen.advance(30,30,1,0);
        same(frozen.sweepX,0);same(frozen.sweepZ,0);
        var save=new Properties();fast.save(save);
        var copy=new Atmosphere();copy.restore(save);copy.advance(3600,0,1);
        var roundTrip=new Properties();copy.save(roundTrip);
        if(!save.equals(roundTrip))throw new AssertionError("Save mismatch");
        same(fast.skyTime,copy.skyTime);same(fast.pressure,copy.pressure);same(fast.visibility,copy.visibility);
        copy.advance(74640,71040,2);
        same(copy.water,0);same(copy.temperature,copy.minimum);
        System.out.println("Weather OK "+states+" visibility "+minRange+".."+maxRange);
    }
}
