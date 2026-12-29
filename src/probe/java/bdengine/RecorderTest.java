package bdengine;

import java.util.Properties;

final class RecorderTest {
    private static void check(boolean yes){if(!yes)throw new AssertionError("Recorder log");}
    public static void main(String[] args){
        var log=new RecorderLog();
        log.load(new Properties());
        log.update(600,1002.17,-29.47);
        check(log.first==10&&Double.isNaN(log.get(1,9)));
        log.update(615,1003,-30);
        check(Math.abs(log.get(0,10)-1002.2)<.001);
        log.open[1]=log.lifted[1]=true;
        log.update(660,1001,-33);
        check(Double.isNaN(log.get(1,11))&&log.get(0,11)==1001);
        var p=new Properties();log.save(p);
        var copy=new RecorderLog();copy.load(p);
        check(copy.lifted[1]&&copy.open[1]&&!copy.open[0]);
        copy.lifted[1]=false;
        for(int i=12;i<=RecorderLog.LIMIT+10;i++)copy.update(i*60.,1005,-28);
        check(copy.first==11&&Double.isNaN(copy.get(1,11))&&copy.get(1,12)==-28);
        copy.save(p);log.load(p);
        check(log.last==copy.last&&log.get(0,copy.last)==1005&&Double.isNaN(log.get(0,10)));
        check(RecorderLog.scale(0,985)==0&&RecorderLog.scale(1,-10)==1);
        var weather=new Atmosphere();var fast=new Atmosphere();
        p.setProperty("weather","0 0 -31 1 0 0 0 0 0");
        weather.restore(p);fast.restore(p);
        var normal=new RecorderLog();var sleep=new RecorderLog();
        for(int t=0;t<=36000;t++){
            weather.advance(t,t==0?0:1,1);
            weather.record(normal,t,1);
            if(t==0||t%15==7||t==36000){
                double dt=t==0?0:t==7?7:t==36000?8:15;
                fast.advance(t,dt,1);
                fast.record(sleep,t,dt);
            }
        }
        var a=new Properties();var b=new Properties();normal.save(a);sleep.save(b);
        check(a.equals(b));
        System.out.println("Recorder OK");
    }
}
