package bdengine;

import java.util.Locale;
import java.util.Properties;

/** Panel numbers follow the station's gen36 actuator channels. Time is in game seconds. */
final class Diesel {
    static final double CAPACITY=240;
    double litres=CAPACITY, reserve=2160;
    boolean transfer;
    private final boolean[] closed=new boolean[77];
    private final int[] feed={2,2};
    private final boolean[] running={true,false};
    private final double[] rpm={1500,0}, heat={77,15}, turns={0,0};
    private final double[] pulse=new double[77];

    Diesel(){
        for(int i:new int[]{31,33,35,43,45,47,57,59,76})closed[i]=true;
    }
    private boolean supplied(int i){return litres>0&&closed[76]&&feed[i]>0;}
    private boolean line(int n){return closed[n]&&closed[n+2]&&closed[n+4];}
    private boolean online(int i){return running[i]&&line(31+24*i);}
    boolean power(){return line(43)&&(online(0)||online(1));}
    private double rate(int i){
        if(!running[i])return 0;
        return .65+.35*feed[i]+(power()&&online(i)?1.35:0);
    }
    private static final String[] FEED={"закрыта","эконом","полная"};
    String hint(int n,String name){
        if(n==76)return closed[76]?"Бак открыт   E   Закрыть кран":"Бак закрыт   E   Открыть кран";
        if(n!=21&&n!=23)return "E   "+name;
        int i=(n-21)/2, mode=feed[i];
        return "ДГ-"+(i+1)+"   Подача "+FEED[mode]+"   E → "+FEED[(mode+1)%3];
    }
    String status(){
        return String.format(Locale.ROOT,"%.1f л   %.2f л/ч   %s",litres,rate(0)+rate(1),power()?"Сеть 380 В":"Сеть отключена");
    }
    void tick(double dt){
        if(transfer){
            double moved=Math.min(Math.min(CAPACITY-litres,reserve),dt*2);
            litres+=moved;reserve-=moved;
            if(litres>=CAPACITY||reserve<=0)transfer=false;
        }
        litres=Math.max(0,litres-(rate(0)+rate(1))*dt/3600);
        for(int i=0;i<2;i++){
            if(!supplied(i))running[i]=false;
            rpm[i]+=((running[i]?1500:0)-rpm[i])*(-Math.expm1(-dt*2));
            heat[i]+=((running[i]?70+5*feed[i]:15)-heat[i])*(-Math.expm1(-dt/180));
            turns[i]=(turns[i]+rpm[i]*dt/60)%1;
        }
        for(int n=0;n<pulse.length;n++)pulse[n]=Math.max(0,pulse[n]-dt);
    }
    void use(int n){
        pulse[n]=.35;
        switch(n){
            case 75 -> transfer=!transfer&&reserve>0&&litres<CAPACITY;
            case 13,19 -> {int i=(n-13)/6;running[i]=supplied(i);}
            case 14,20 -> running[(n-14)/6]=false;
            case 21,23 -> {int i=(n-21)/2;feed[i]=(feed[i]+1)%3;}
            case 32,44,56 -> closed[n-1]=true;
            case 34,46,58 -> closed[n-3]=false;
            default -> closed[n]=!closed[n];
        }
        tick(0);
    }
    double position(int n){
        if(n==75)return litres/CAPACITY;
        if(n==76)return closed[n]?.75:0;
        if(n>=21&&n<=24){
            int i=(n-21)/2;
            return n%2==1?feed[i]*.375:running[i]?.38:0;
        }
        if(n<21){
            int i=(n-9)/6;
            return switch((n-9)%6){
                case 0 -> turns[i];
                case 1 -> .42*rpm[i]/1500;
                case 2 -> rpm[i]/2000;
                case 3 -> heat[i]/120;
                default -> pulse[n]>0?1:0;
            };
        }
        int panel=(n-25)/12;
        boolean live=panel==1?power():running[panel/2];
        return switch((n-25)%12){
            case 0 -> live?.76:0;
            case 2 -> live?50./55:0;
            case 4 -> power()&&(panel==1||online(panel/2))?.32:0;
            case 1 -> live?0:1;
            case 3 -> live?1:0;
            case 5 -> live&&line(31+12*panel)?1:0;
            case 7,9 -> pulse[n]>0?1:0;
            case 11 -> closed[n]?1:0;
            default -> closed[n]?0:1;
        };
    }
    void save(Properties p){
        p.setProperty("diesel.reserve",Double.toString(reserve));
        p.setProperty("diesel.transfer",Boolean.toString(transfer));
        p.setProperty("diesel.l",Double.toString(litres));
        StringBuilder bits=new StringBuilder();
        for(boolean b:closed)bits.append(b?'1':'0');
        p.setProperty("diesel.panel",bits.toString());
        for(int i=0;i<2;i++)p.setProperty("diesel."+i,feed[i]+" "+running[i]+" "+heat[i]);
    }
    void load(Properties p){
        String bits=p.getProperty("diesel.panel","");
        if(bits.length()!=closed.length)return;
        reserve=Double.parseDouble(p.getProperty("diesel.reserve","2160"));
        transfer=Boolean.parseBoolean(p.getProperty("diesel.transfer"));
        litres=Double.parseDouble(p.getProperty("diesel.l"));
        for(int i=0;i<closed.length;i++)closed[i]=bits.charAt(i)=='1';
        for(int i=0;i<2;i++){
            String[] v=p.getProperty("diesel."+i).split(" ");
            feed[i]=Integer.parseInt(v[0]);running[i]=Boolean.parseBoolean(v[1]);
            heat[i]=Double.parseDouble(v[2]);rpm[i]=running[i]?1500:0;
        }
        tick(0);
    }
}
