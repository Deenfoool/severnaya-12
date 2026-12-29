package bdengine;

import java.util.*;

final class DutyTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        var b=new DutyBook();
        var story=new DayOne();
        var d=new Dispatch();
        boolean[] taken={true,false,true};
        check(b.lines(story,d,200,false,true,taken).contains("Новых поручений нет"));
        var p=new Properties();
        p.setProperty("shift1.queue","D01_02_V_005");
        story.load(p);story.tick(10,null);
        check(b.lines(story,d,200,false,true,taken).contains("Проверить генератор"));
        b.heat=true;
        check(b.lines(story,d,200,false,true,taken).contains("~Проверить батарею у стены"));
        b.page=1;
        var rows=b.lines(story,d,720,false,true,taken);
        check(rows.size()==10&&rows.contains("~Скорость ветра")&&rows.contains("Давление"));
        check(rows.get(4).contains("сейчас"));
        double[] values={-20,1000,7,60,180};
        d.submit(new Dispatch.Sheet(1,721,721,values),values,false,721);
        check(b.lines(story,d,721,false,true,taken).get(4).contains("в очереди"));
        d.tick(721,4,false);
        check(b.lines(story,d,721,false,true,taken).get(4).startsWith("~"));
        b.page=2;b.radio=true;b.save(p);
        var copy=new DutyBook();copy.load(p);
        check(copy.page==2&&copy.radio&&copy.heat&&DutyBook.SPEEDS[copy.speed]==30);
        for(int speed:DutyBook.SPEEDS){
            var diesel=new Diesel();
            diesel.tick(3600./speed,speed);
            check(Math.abs(diesel.litres-237.3)<1e-6);
            var weather=new Atmosphere();
            weather.advance(60,60,1,60./speed);
            check(Math.abs(weather.skyTime-60./speed)<.001);
        }
        System.out.println("Duty pages and time OK");
    }
}
