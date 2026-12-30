package bdengine;

import java.util.*;
import static java.lang.Math.*;

/** Temperatures in °C, heat flows in kW, thermal capacities in kJ/K. */
final class Heating {
    enum Room {
        HALL("Коридор"), LAUNDRY("Прачечная"), OBSERVATION("Пункт наблюдения"),
        OFFICE("Кабинет"), RADIO("Радиорубка"), GENERATOR("Генераторная"),
        CANTEEN("Столовая"), LOUNGE("Комната отдыха"), BEDROOM("Спальня");
        final String label;
        Room(String label){this.label=label;}
    }
    static final Room[] ROOMS=Room.values();
    static final List<String> IDS=List.of("hall_024","hall_025","hall_026","hall_027",
        "obs_002","radio35_001","kitchen_153","anim_8f537958f36446");
    // Rooms without a modelled valve use fixed branches.
    static final Room[] BRANCH={Room.HALL,Room.HALL,Room.HALL,Room.HALL,Room.OBSERVATION,
        Room.RADIO,Room.CANTEEN,Room.BEDROOM,Room.LAUNDRY,Room.OFFICE,Room.LOUNGE,Room.GENERATOR};
    static final int BOILER=IDS.size();
    static final int[] TARGET={0,35,55,65,75};
    static final String[] MODES={"Выкл","Дежурный","Эконом","Норма","Усиленный"};
    final double[] air=new double[ROOMS.length],door=new double[ROOMS.length];
    final double[] metal=new double[BRANCH.length],flow=new double[IDS.size()];
    private final double[] watts=new double[ROOMS.length];
    double water=35,entrance,vestibule;
    int mode=1;
    boolean pump=true,inspected;
    int tested=-1;
    Heating(){
        Arrays.fill(air,12);air[0]=10;air[Room.GENERATOR.ordinal()]=16;
        Arrays.fill(metal,30);Arrays.fill(flow,1);
    }
    void adjust(int index,int direction){
        if(index==BOILER)mode=max(0,min(TARGET.length-1,mode+direction));
        else flow[index]=max(0,min(1,flow[index]+.25*direction));
    }
    double position(int index){return index==BOILER?mode/4.:flow[index];}
    double requested(){
        if(mode==0)return 0;
        return .25+min(13,max(0,(TARGET[mode]-water)*2.5));
    }
    boolean working(int i){return pump&&mode>=2&&flow[i]>0&&metal[i]>=39;}
    void inspect(int i){if(i!=BOILER)tested=i;}
    void tick(double seconds,double outside,double wind,boolean power,int engines){
        pump=power&&mode>0;
        if(!pump||mode<2)tested=-1;
        while(seconds>0){
            double step=min(seconds,10);
            Arrays.fill(watts,0);
            double heat=pump?requested()-.25:0;
            for(int i=0;i<metal.length;i++){
                int r=BRANCH[i].ordinal();
                double open=i<flow.length?flow[i]:1;
                double size=r==0?.48:1;
                double input=(pump?.120:.012)*open*(water-metal[i])*size;
                double output=.039*(metal[i]-air[r])*size;
                metal[i]+=(input-output)*step/(27*size);
                watts[r]+=output;
                heat-=input;
            }
            int gen=Room.GENERATOR.ordinal();
            double pipe=.008*(water-air[gen]);
            water+=(heat-pipe)*step/280;
            watts[gen]+=pipe+.6*engines;
            for(int i=1;i<air.length;i++){
                double exchange=(air[i]-air[0])*(.009+.095*door[i]);
                watts[i]-=exchange;watts[0]+=exchange;
            }
            double draft=entrance*(.035+.23*vestibule)*(1+wind/18);
            watts[0]-=draft*(air[0]-outside);
            for(int i=0;i<air.length;i++){
                double size=i==0?1.9:1;
                watts[i]-=.022*size*(1+wind/100)*(air[i]-outside);
                air[i]+=watts[i]*step/(360*size);
            }
            seconds-=step;
        }
        if(tested>=0&&working(tested))inspected=true;
    }
    String diagnosis(int index,boolean power){
        if(!power)return "Нет питания • проверить ГРЩ";
        if(mode==0)return "Котёл выключен";
        if(index!=BOILER&&flow[index]==0)return "Вентиль закрыт";
        if(mode==1)return "Поднять нагрев в генераторной";
        if(index!=BOILER&&!working(index))return "Батарея прогревается";
        return "Циркуляция есть";
    }
    String reading(int i){
        if(i==BOILER)return String.format(Locale.ROOT,"%s • %.0f / %d °C • %.1f кВт",MODES[mode],water,TARGET[mode],pump?requested():0);
        Room room=BRANCH[i];
        return String.format(Locale.ROOT,"%s %.1f °C • батарея %.0f °C • %.0f%%",room.label,air[room.ordinal()],metal[i],flow[i]*100);
    }
    void save(Properties p){
        p.setProperty("heating",mode+" "+water+" "+tested+" "+inspected);
        for(Room r:ROOMS)p.setProperty("air."+r,Double.toString(air[r.ordinal()]));
        for(int i=0;i<metal.length;i++)p.setProperty("metal."+i,Double.toString(metal[i]));
        for(int i=0;i<flow.length;i++)p.setProperty("valve."+IDS.get(i),Double.toString(flow[i]));
    }
    void load(Properties p){
        if(!p.containsKey("heating"))return;
        String[] v=p.getProperty("heating").split(" ");
        mode=Integer.parseInt(v[0]);water=Double.parseDouble(v[1]);tested=Integer.parseInt(v[2]);inspected=Boolean.parseBoolean(v[3]);
        for(Room r:ROOMS)air[r.ordinal()]=Double.parseDouble(p.getProperty("air."+r));
        for(int i=0;i<metal.length;i++)metal[i]=Double.parseDouble(p.getProperty("metal."+i));
        for(int i=0;i<flow.length;i++)flow[i]=Double.parseDouble(p.getProperty("valve."+IDS.get(i)));
    }
}
