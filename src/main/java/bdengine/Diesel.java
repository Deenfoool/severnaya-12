package bdengine;

import java.util.Locale;
import java.util.Properties;
import static java.lang.Math.*;

/** gen36 channels. Simulation units are game seconds, litres and kW. */
final class Diesel {
    static final double CAPACITY=240;
    private static final String[] FEED={"закрыта","эконом","полная"};
    private static final String[] PANEL={"ДГ-1","Сеть","ДГ-2"};
    private static final double START=2.4, TRIP=5;
    double litres=CAPACITY,reserve=2160;
    boolean transfer;
    private double demand=18,overload;
    private final boolean[] closed=new boolean[77],running={true,false};
    private final int[] feed={2,2};
    private final double[] rpm={1500,0},heat={77,15},turns={0,0},start={0,0},pulse=new double[77];
    String alarm;

    Diesel(){
        for(int n:new int[]{31,33,35,43,45,47,57,59,76})closed[n]=true;
    }
    void demand(int lamps,boolean computer){demand(lamps,computer,0);}
    void demand(int lamps,boolean computer,double heater){
        demand=14+heater+.18*lamps+(computer?.45:0);
    }
    private boolean supplied(int i){return litres>0&&closed[76]&&feed[i]>0;}
    private boolean line(int n){return closed[n]&&closed[n+2]&&closed[n+4];}
    private boolean online(int i){return running[i]&&start[i]<=0&&line(31+24*i);}
    boolean power(){return line(43)&&(online(0)||online(1));}
    private double capacity(int i){return online(i)?(feed[i]==1?18:36):0;}
    private double capacity(){return capacity(0)+capacity(1);}
    double load(){return power()?demand+(transfer?2:0):0;}
    private double share(int i){return online(i)?load()*capacity(i)/capacity():0;}
    double rate(){return rate(0)+rate(1);}
    private double rate(int i){
        return running[i]?.65+.35*feed[i]+.075*share(i):0;
    }
    private void stop(int i){running[i]=false;start[i]=0;}
    void tick(double dt){tick(dt,1);}
    void tick(double dt,double speed){
        for(int i=0;i<2;i++)if(!supplied(i))stop(i);
        for(int n=0;n<pulse.length;n++)pulse[n]=max(0,pulse[n]-dt);
        // Split at state transitions so sleeping costs the same fuel as staying awake.
        while(dt>0){
            if(litres>=CAPACITY||reserve<=0)transfer=false;
            double inflow=transfer?(power()?2:.3)*speed:0;
            double burn=rate()*speed/3600,step=dt;
            for(double left:start)if(left>0)step=min(step,left);
            boolean trip=load()>capacity();
            if(!trip)overload=0;
            if(trip)step=min(step,TRIP-overload);
            if(transfer)step=min(step,min(reserve/inflow,(CAPACITY-litres)/(inflow-burn)));
            else if(burn>0)step=min(step,litres/burn);
            for(int i=0;i<2;i++){
                double target=running[i]?1500:0;
                double tau=running[i]?.42:1.2;
                double change=(target-rpm[i])*(-expm1(-step/tau));
                turns[i]=(turns[i]+(target*step-change*tau)/60)%1;
                rpm[i]+=change;
                double temperature=running[i]?60+5*feed[i]+.55*share(i):15;
                heat[i]+=(temperature-heat[i])*(-expm1(-step*speed/180));
                start[i]=max(0,start[i]-step);
            }
            litres+=(inflow-burn)*step;
            reserve-=inflow*step;
            if(litres>=CAPACITY-1e-10){litres=CAPACITY;transfer=false;}
            if(reserve<=1e-10){reserve=0;transfer=false;}
            if(litres<=1e-10&&burn>0){
                litres=0;stop(0);stop(1);alarm="Бак пуст. Включите подкачку у бака";
            }
            if(trip&&(overload+=step)>=TRIP-1e-9){
                closed[45]=false;overload=0;
                alarm="Перегрузка. Увеличьте подачу и включите левый автомат сети";
            }
            dt-=step;
        }
    }

    static boolean valve(int n){return n==21||n==23||n==76;}
    String adjust(int n,int delta){
        if(n==76)closed[n]=delta>0;
        else if(n==21||n==23){
            int i=(n-21)/2;
            feed[i]=max(0,min(2,feed[i]+delta));
        }
        tick(0);
        return state(n);
    }
    String use(int n){
        pulse[n]=.35;
        switch(n){
            case 75 -> {
                if(!transfer&&reserve<=0)return "Резерв пуст";
                if(!transfer&&litres>=CAPACITY)return "Бак полон";
                transfer=!transfer;
                return transfer?(power()?"Насос включён":"Резервная подкачка от аккумулятора"):"Насос остановлен";
            }
            case 13,19 -> {
                int i=(n-13)/6;
                if(running[i])return state(n);
                if(litres<=0)return "Бак пуст. Включите подкачку";
                if(!closed[76])return "Откройте кран под расходным баком";
                if(feed[i]==0)return "Откройте подачу ДГ-"+(i+1)+" на коллекторе";
                running[i]=true;start[i]=START;
            }
            case 14,20 -> stop((n-14)/6);
            case 21,23 -> {int i=(n-21)/2;feed[i]=(feed[i]+1)%3;}
            case 32,44,56 -> closed[n-1]=true;
            case 34,46,58 -> closed[n-3]=false;
            case 31,33,35,36,43,45,47,48,55,57,59,60,76 -> closed[n]=!closed[n];
            default -> {return "";}
        }
        tick(0);
        return state(n);
    }
    private String state(int n){
        if(n==76)return closed[n]?"Кран бака открыт":"Кран бака закрыт";
        if(n==21||n==23){int i=(n-21)/2;return "ДГ-"+(i+1)+"   Подача "+FEED[feed[i]];}
        if(n<21){
            int i=(n-9)/6;
            return "ДГ-"+(i+1)+"   "+(!running[i]?"остановлен":start[i]>0?"пуск":online(i)&&power()?"под нагрузкой":"холостой ход");
        }
        int p=(n-25)/12,base=31+12*p;
        String label=PANEL[p]+"   ";
        if(n==base+5)return label+(closed[n]?"Крышка открыта":"Крышка закрыта");
        if(!closed[base])return label+"Рубильник отключён";
        if(!closed[base+2])return label+"Левый автомат отключён";
        if(!closed[base+4])return label+"Правый автомат отключён";
        return label+(live(p)?"Под напряжением":"Нет напряжения");
    }
    String hint(int n,String name){
        if(n==76)return state(n)+"   E / Колесо";
        if(n==21||n==23)return state(n)+"   E → "+FEED[(feed[(n-21)/2]+1)%3]+"   Колесо ±";
        return state(n)+"   E   "+name;
    }
    String status(){
        return String.format(Locale.ROOT,"%.1f л   %.2f л/ч   %s",litres,rate(),
            power()?String.format(Locale.ROOT,"%.1f кВт   %s",load(),load()>capacity()?"ПЕРЕГРУЗКА":"380 В"):"Сеть отключена");
    }
    private boolean live(int p){return p==1?power():running[p/2]&&start[p/2]==0;}
    double reading(int n){
        if(n==75)return litres;
        if(n==22||n==24){int i=(n-22)/2;return supplied(i)?feed[i]*1.9:0;}
        if(n<21){
            int i=(n-9)/6;
            return switch((n-9)%6){
                case 1 -> 4.2*rpm[i]/1500;
                case 2 -> rpm[i];
                case 3 -> heat[i];
                default -> Double.NaN;
            };
        }
        int p=(n-25)/12;
        return switch((n-25)%12){
            case 0 -> live(p)?380:0;
            case 2 -> live(p)?50:0;
            case 4 -> (p==1?load():share(p/2))*1000/(sqrt(3)*380*.85);
            default -> Double.NaN;
        };
    }
    double position(int n){
        if(n==75)return litres/CAPACITY;
        if(n==76)return closed[n]?.75:0;
        if(n>=21&&n<=24)return n%2==1?feed[(n-21)/2]*.375:reading(n)/10;
        if(n<21)return switch((n-9)%6){
            case 0 -> turns[(n-9)/6];
            case 1 -> reading(n)/10;
            case 2 -> reading(n)/2000;
            case 3 -> reading(n)/120;
            default -> pulse[n]>0?1:0;
        };
        int p=(n-25)/12;
        return switch((n-25)%12){
            case 0 -> reading(n)/500;
            case 2 -> max(0,(reading(n)-45)/10);
            case 4 -> reading(n)/200;
            case 1 -> !live(p)||load()>capacity()?1:0;
            case 3 -> live(p)?1:0;
            case 5 -> live(p)&&line(31+12*p)?1:0;
            case 7,9 -> pulse[n]>0?1:0;
            case 11 -> closed[n]?1:0;
            default -> closed[n]?0:1;
        };
    }
    void save(Properties p){
        p.setProperty("diesel.overload",Double.toString(overload));
        p.setProperty("diesel.reserve",Double.toString(reserve));
        p.setProperty("diesel.transfer",Boolean.toString(transfer));
        p.setProperty("diesel.l",Double.toString(litres));
        StringBuilder bits=new StringBuilder();
        for(boolean b:closed)bits.append(b?'1':'0');
        p.setProperty("diesel.panel",bits.toString());
        for(int i=0;i<2;i++)p.setProperty("diesel."+i,feed[i]+" "+running[i]+" "+heat[i]+" "+rpm[i]+" "+start[i]);
    }
    void load(Properties p){
        String bits=p.getProperty("diesel.panel","");
        if(bits.length()!=closed.length)return;
        overload=max(0,min(TRIP,Double.parseDouble(p.getProperty("diesel.overload","0"))));
        reserve=Double.parseDouble(p.getProperty("diesel.reserve","2160"));
        transfer=Boolean.parseBoolean(p.getProperty("diesel.transfer"));
        litres=Double.parseDouble(p.getProperty("diesel.l"));
        for(int i=0;i<closed.length;i++)closed[i]=bits.charAt(i)=='1';
        for(int i=0;i<2;i++){
            String[] v=p.getProperty("diesel."+i).split(" ");
            feed[i]=Integer.parseInt(v[0]);running[i]=Boolean.parseBoolean(v[1]);
            heat[i]=Double.parseDouble(v[2]);rpm[i]=v.length>3?Double.parseDouble(v[3]):running[i]?1500:0;
            start[i]=v.length>4?Double.parseDouble(v[4]):0;
        }
        tick(0);
    }
}
