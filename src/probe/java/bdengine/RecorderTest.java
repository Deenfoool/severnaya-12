package bdengine;

import java.util.Properties;

final class RecorderTest {
    private static void check(boolean yes){if(!yes)throw new AssertionError("Recorder log");}
    public static void main(String[] args){
        var log=new RecorderLog();
        log.load(new Properties());
        log.update(600,1002.17,-29.47);
        check(log.first==10&&Double.isNaN(log.get(1,9)));
        check(!log.begin(1,0)&&!log.ready(0));
        check(Double.isNaN(log.get(1,10)));
        log.turn(0,1);log.turn(1,-1);
        check(log.begin(0,1)&&log.begin(1,0));
        check(log.duration(0)==720&&log.duration(1)==10080);
        check(log.within(1,-29)&&!log.within(1,1));
        log.update(615,1003,-30);
        check(Math.abs(log.trace(0,10)-1002.2)<.001);
        log.open[1]=log.taken[1]=true;
        log.update(660,1001,-33);
        check(Double.isNaN(log.trace(1,11))&&log.trace(0,11)==1001);
        var p=new Properties();log.save(p);
        var copy=new RecorderLog();copy.load(p);
        check(!copy.taken[1]&&copy.open[1]&&!copy.open[0]);
        for(int i=12;i<=731;i++)copy.update(i*60.,1005,-28);
        check(copy.end(0)==730&&!copy.running(0)&&copy.running(1));
        check(Double.isNaN(copy.trace(0,731))&&copy.trace(1,731)==-28);
        copy.turn(0,1);check(copy.duration(0)==720);
        check(copy.begin(0,0)&&copy.duration(0)==1440&&copy.start[0]==731);
        copy.turn(0,1);check(copy.begin(0,1)&&copy.duration(0)==2880);
        check(copy.scale(0,980)==0&&copy.scale(1,0)==1);
        copy.save(p);p.remove("recorder.config.1");log.load(p);
        check(log.range[1]==0&&log.period[1]==1&&log.get(1,731)==-28);
        var weather=new Atmosphere();var fast=new Atmosphere();
        p.setProperty("weather","0 0 -31 1 0 0 0 0 0");
        weather.restore(p);fast.restore(p);
        var normal=new RecorderLog();var sleep=new RecorderLog();
        for(int t=0;t<=36000;t++){
            weather.advance(t,t==0?0:1,1);
            weather.record(normal,t,1);
            if(t==0){normal.turn(0,1);normal.begin(0,0);}
            if(t==0||t%15==7||t==36000){
                double dt=t==0?0:t==7?7:t==36000?8:15;
                fast.advance(t,dt,1);
                fast.record(sleep,t,dt);
                if(t==0){sleep.turn(0,1);sleep.begin(0,0);}
            }
        }
        var a=new Properties();var b=new Properties();normal.save(a);sleep.save(b);
        check(a.equals(b));
        System.out.println("Recorder OK");
    }
}
