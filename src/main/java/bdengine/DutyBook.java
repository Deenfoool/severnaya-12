package bdengine;

import java.util.*;

/** Front leaves of the field book. Measurement indices and the PC export remain independent. */
final class DutyBook {
    static final int PAGES=3;
    static final int[] SPEEDS={1,15,30,60};
    int speed=2,page;
    boolean heat,torch,radio;
    private static String task(boolean done,String text){return (done?"~":"")+text;}
    void save(Properties p){
        p.setProperty("duties",speed+" "+page+" "+heat+" "+torch+" "+radio);
    }
    void load(Properties p){
        String[] parts=p.getProperty("duties","2 0 false false false").split(" ");
        speed=Math.floorMod(Integer.parseInt(parts[0]),SPEEDS.length);
        page=Math.max(0,Integer.parseInt(parts[1]));
        heat=Boolean.parseBoolean(parts[2]);torch=Boolean.parseBoolean(parts[3]);radio=Boolean.parseBoolean(parts[4]);
    }
    List<String> lines(DayOne story,Dispatch desk,int minute,boolean tank,boolean tablet,boolean[] measured){
        int day=minute/1440,base=day*3,period=Dispatch.period(minute%1440);
        List<String> rows=new ArrayList<>();
        rows.add(switch(page){
            case 0 -> "Поручения диспетчера";
            case 1 -> "Регламентные обязанности";
            default -> "Личные задачи Андрея";
        });
        rows.add(String.format(Locale.ROOT,"День %d     %02d:%02d",day+1,minute/60%24,minute%60));
        if(page==0){
            if(day==0){
                if(story.heard("01_V_006")||story.has("inside"))rows.add(task(story.has("inside"),"Войти и выйти на связь"));
                if(story.heard("02_V_005")||story.has("plant")){
                    rows.add(task(story.has("plant"),"Проверить генератор"));
                    rows.add(task(heat,"Проверить батарею у стены"));
                }
                if(story.heard("03_V_001")||story.heard("04_V_001"))rows.add(task(tank,"Записать остаток топлива"));
                if(story.heard("04_V_001")||story.reported(0))
                    rows.add(task(desk.accepted(0)&&desk.accepted(1)&&desk.accepted(2),"Передать три сводки"));
                if(story.heard("07_V_001")&&desk.get(2,"repeat").isEmpty())rows.add(task(desk.accepted(2),"Дослать вечернюю сводку"));
            }
            for(int i=0;i<3;i++)if(!desk.get(base+i,"repeat").isEmpty())
                rows.add(task(desk.accepted(base+i),Dispatch.NAME[i]+" • перепроверить давление"));
            if(rows.size()==2)rows.add("Новых поручений нет");
        }else if(page==1){
            rows.add("Сроки передачи");
            for(int i=0;i<3;i++){
                int slot=base+i;
                String state=desk.accepted(slot)?"принято":desk.pending==slot?"в очереди":
                    !desk.get(slot,"late").isEmpty()?"опоздание":i==period?"сейчас":"предстоит";
                rows.add(task(desk.accepted(slot),Dispatch.NAME[i]+" до "+switch(i){
                    case 0 -> "12:00";case 1 -> "18:00";default -> "22:10";
                }+" • "+state));
            }
            rows.add(Dispatch.NAME[period]+" • снять показания");
            String[] labels={"Температура воздуха","Давление","Скорость ветра"};
            for(int i=0;i<3;i++)rows.add(task(measured[i],labels[i]));
        }else{
            rows.add(task(tablet,"Найти полевой планшет"));
            rows.add(task(torch,"Взять ручной фонарь"));
            rows.add(task(radio,"Настроить рацию на канал 01"));
            if(day==0&&story.has("knock"))rows.add(task(story.heard("06_A_002"),"Рассказать о стуке (по желанию)"));
            if(day==0&&story.heard("06_V_001"))rows.add("В пургу наружу не выходить");
            rows.add("После 22:10 — отбой");
        }
        return rows;
    }
}
