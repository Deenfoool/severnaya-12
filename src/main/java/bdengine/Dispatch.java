package bdengine;

import java.util.*;
import static java.lang.Math.*;

/** Observation periods use station time. Only the dispatcher receipt closes a period. */
final class Dispatch {
    static final String[] NAME={"Утро","День","Вечер"};
    static final int[] DEADLINE={720,1080,1330};
    static final String[] FIELD={"температура","давление","ветер","влажность","направление"};
    static int period(int minute){return minute<720?0:minute<1080?1:2;}
    record Sheet(int slot,int minute,int pressureMinute,double[] data){
        String summary(){
            return String.format(Locale.ROOT,"%.1f °C, %.1f гПа, %.1f м/с",data[0],data[1],data[2]);
        }
    }
    private final Properties log=new Properties();
    int reputation=50;
    int pending=-1;
    double remaining;
    String transport="";
    String message="";
    boolean connected=true;
    int revision;
    private double outage;
    private int checked=-1;
    private int last=-1;
    private String key(int slot,String field){return "dispatch."+slot+"."+field;}
    String get(int slot,String field){return log.getProperty(key(slot,field),"");}
    boolean accepted(int slot){return !get(slot,"receipt").isEmpty();}
    private void put(int slot,String field,Object value){log.setProperty(key(slot,field),String.valueOf(value));}
    private void score(int delta){reputation=max(0,min(100,reputation+delta));}
    String status(int slot){
        if(accepted(slot))return get(slot,"receipt");
        if(slot==pending)return connected?"Ожидается ответ":"В очереди • нет связи";
        if(!get(slot,"repeat").isEmpty())return "Нужен повторный замер давления";
        return get(slot,"late").isEmpty()?"Не передано":"Просрочено";
    }
    private String notifyPlayer(String text){revision++;return message=text;}
    String submit(Sheet sheet,double[] typed,boolean radio,int now){
        int slot=sheet.slot();
        if(accepted(slot))return notifyPlayer("Уже принято • "+status(slot));
        if(pending>=0)return notifyPlayer("В очереди • "+NAME[pending%3]);
        if(slot/3!=now/1440||slot%3>period(now%1440))return notifyPlayer("Проверьте срок наблюдения");
        double[] data=sheet.data();
        for(int i=0;i<5;i++){
            if(i>=3&&Double.isNaN(typed[i]))continue;
            if(!Double.isFinite(data[i]))return notifyPlayer("Нет замера • "+FIELD[i]);
            if(!Double.isFinite(typed[i]))return notifyPlayer("Заполните графу • "+FIELD[i]);
            if(abs(typed[i]-data[i])>.0001){
                if(get(slot,"error").isEmpty()){put(slot,"error",true);score(-1);}
                return notifyPlayer("Расхождение с планшетом • "+FIELD[i]);
            }
        }
        String repeat=get(slot,"repeat");
        if(!repeat.isEmpty()&&sheet.pressureMinute()<=Integer.parseInt(repeat))
            return notifyPlayer("Повторите замер давления в следующую минуту");
        put(slot,"summary",sheet.summary());
        put(slot,"pressure",data[1]);
        put(slot,"pressureMinute",sheet.pressureMinute());
        put(slot,"sent",now);
        put(slot,"time",sheet.minute());
        for(int i=0;i<5;i++)put(slot,"v"+i,Double.isFinite(typed[i])?Double.toString(typed[i]):"");
        pending=slot;remaining=3;
        transport=radio?"Рация":"ПК";
        return notifyPlayer(connected?"Сводка отправлена • ждём приёма":"Нет связи • сводка сохранена в очереди");
    }
    private String receive(int now){
        int slot=pending;pending=-1;
        double pressure=Double.parseDouble(get(slot,"pressure"));
        if(last>=0&&last<slot&&get(slot,"repeat").isEmpty()&&
            abs(pressure-Double.parseDouble(get(last,"pressure")))>=12){
            put(slot,"repeat",get(slot,"pressureMinute"));
            if(slot<checked&&get(slot,"late").isEmpty()){put(slot,"late",true);score(-2);}
            return notifyPlayer("Диспетчер • резкий перепад. Перепроверьте давление и передайте снова");
        }
        boolean late=!get(slot,"late").isEmpty();
        if(!late)score(2);
        String receipt=String.format(Locale.ROOT,"%s • %02d:%02d • %s%s",NAME[slot%3],now/60%24,now%60,
            transport,late?" • опоздание":"");
        put(slot,"receipt",receipt);
        last=max(slot,last);
        return notifyPlayer("Принято • "+receipt);
    }
    String tick(int now,double dt,boolean storm){
        boolean was=connected;
        // Brief fades during severe blowing snow. A queued packet survives loss of mains.
        if(storm&&outage<=0)outage=90;
        connected=outage<=65;
        outage=max(0,outage-dt);
        if(was!=connected)revision++;
        int current=now/1440*3+period(now%1440);
        if(checked<0)checked=now/1440*3;
        String note=null;
        while(checked<=current&&now>=checked/3*1440+DEADLINE[checked%3]){
            if(!accepted(checked)&&pending!=checked&&get(checked,"late").isEmpty()){
                put(checked,"late",true);score(-2);
                note=notifyPlayer(NAME[checked%3]+" • сводка просрочена");
            }
            checked++;
        }
        if(pending>=0&&connected&&(remaining-=dt)<=0)return receive(now);
        return note;
    }
    void save(Properties p){
        p.putAll(log);
        p.setProperty("dispatch",reputation+" "+checked+" "+last+" "+pending+" "+remaining+" "+outage+" "+transport);
        p.setProperty("dispatchMessage",message);
    }
    void load(Properties p){
        for(String k:p.stringPropertyNames())if(k.startsWith("dispatch."))log.setProperty(k,p.getProperty(k));
        String[] data=p.getProperty("dispatch","50 -1 -1 -1 0 0 ").split(" ",-1);
        reputation=Integer.parseInt(data[0]);checked=Integer.parseInt(data[1]);last=Integer.parseInt(data[2]);
        pending=Integer.parseInt(data[3]);remaining=Double.parseDouble(data[4]);outage=Double.parseDouble(data[5]);
        connected=outage<=65;transport=data[6];message=p.getProperty("dispatchMessage","");
        revision++;
    }
}
