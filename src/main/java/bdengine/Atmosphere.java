package bdengine;

import java.util.Properties;
import java.util.Random;
import static java.lang.Math.*;

/** Station clock in seconds since arrival. One integration grid for sleep and real time. */
class Atmosphere {
    private long seed=new Random().nextLong(),day;
    double water, minimum, rotor, accumulation, driftX,driftZ,fall;
    double sweepX,sweepZ;
    double pressure,temperature,speed,direction,humidity,soil20,soil80;
    float cloud,snow,visibility=85,aurora,windX,windZ,skyTime,blowing,fog;
    String condition="Штиль";

    void save(Properties p){
        p.setProperty("weather",seed+" "+water+" "+minimum+" "+day+" "+rotor+" "+driftX+" "+driftZ+" "+fall+" "+accumulation+" "+sweepX+" "+sweepZ+" "+skyTime);
    }
    void restore(Properties p){
        String data=p.getProperty("weather");
        if(data==null)return;
        String[] v=data.split(" ");
        seed=Long.parseLong(v[0]);water=Double.parseDouble(v[1]);minimum=Double.parseDouble(v[2]);
        day=Long.parseLong(v[3]);rotor=Double.parseDouble(v[4]);
        driftX=Double.parseDouble(v[5]);driftZ=Double.parseDouble(v[6]);fall=Double.parseDouble(v[7]);
        accumulation=Double.parseDouble(v[8]);
        sweepX=v.length>10?Double.parseDouble(v[9]):0;
        sweepZ=v.length>10?Double.parseDouble(v[10]):0;
        skyTime=v.length>11?Float.parseFloat(v[11]):0;
    }
    private double knot(long i){
        long z=seed+i*0x9E3779B97F4A7C15L;
        z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;
        z=(z^(z>>>27))*0x94D049BB133111EBL;
        return ((z^(z>>>31))>>>11)*0x1.0p-52-1;
    }
    static double clamp(double x,double lo,double hi){return max(lo,min(hi,x));}
    private static double ramp(double x,double a,double b){
        double u=clamp((x-a)/(b-a),0,1);
        return u*u*(3-2*u);
    }
    private double noise(double t,int stream){
        long i=(long)floor(t);
        double f=ramp(t-i,0,1);
        i+=((long)stream<<32);
        return knot(i)*(1-f)+knot(i+1)*f;
    }

    private void sample(double t){
        // Broad pressure systems, local snow bands, then short gusts.
        double arrival=1-ramp(t,45,420);
        double front=arrival*.87+(1-arrival)*(.72*noise(t/1560,1)+.28*noise(t/510,2));
        double band=.61*arrival+(1-arrival)*noise(t/310,3);
        double wind=clamp(10+12*front+6*noise(t/430,4)*(1-arrival),.15,30);
        double gust=(2.7*noise(t/7,5)+1.2*noise(t/2,6))*ramp(wind,0,9);
        speed=clamp(wind+gust,.1,36);
        direction=(540+112*arrival+(1-arrival)*(165*noise(t/1900,7)+42*noise(t/360,8))+8*noise(t/11,9))%360;
        pressure=1007-15*front+1.4*noise(t/680,10);
        temperature=-26+5*front+6*noise(t/3300,11)+.4*noise(t/85,12);
        humidity=clamp(75+20*front+12*band+6*noise(t/560,13),38,100);
        cloud=(float)ramp(humidity+4*front,53,91);
        snow=(float)(ramp(humidity,77,97)*ramp(front+.55*band,-.3,.57));
        blowing=(float)(.78*ramp(wind,7,21)+.22*ramp(speed,7,21));
        fog=(float)((1-ramp(wind,2,7))*ramp(humidity,76,92)*(1-snow));
        visibility=(float)clamp(96-cloud*14-snow*30-blowing*28-15*snow*blowing-58*fog,14,96);
        aurora=(float)(ramp(noise(t/960,17),.16,.83)*(1-ramp(cloud,.1,.61))*(1-fog));
        windX=(float)(-sin(toRadians(direction))*speed*.36);
        windZ=(float)(cos(toRadians(direction))*speed*.36);
        condition=blowing>.65&&snow>.53?"Пурга":snow>.09&&blowing>.2?"Метель":
            fog>.34?"Ледяной туман":snow>.09?"Снегопад":blowing>.17?"Позёмка":
            wind<1?"Штиль":cloud>.55?"Пасмурно":"Ясно";
    }

    void record(RecorderLog log,double t,double dt){
        // Sleep can cross HH:mm:00 by up to 15 seconds. Sample the boundary itself.
        int minute=(int)(t/60);
        if(log.last>=0&&minute>log.last&&dt>0){
            int start=Math.max(log.last+1,(int)Math.ceil((t-dt)/60.-1e-8));
            for(int i=Math.max(start,minute-RecorderLog.LIMIT+1);i<=minute;i++){
                sample(i*60.);
                log.update(i*60.,pressure,temperature);
            }
            sample(t);
        }
        log.update(t,pressure,temperature);
    }

    void advance(double t,double dt,long today){advance(t,dt,today,dt);}
    void advance(double t,double dt,long today,double animation){
        double ratio=dt>0?animation/dt:1;
        // Midpoint values are constant within each whole second, including partial frames.
        double midnight=floor((t+11760)/86400)*86400-11760; // 03:16 local start
        for(double at=max(0,t-dt);at<t;){
            double second=floor(at),end=min(t,second+1),step=end-at;
            sample(second+.5);
            long date=at<midnight?today-1:today;
            if(day!=date){minimum=temperature;water=0;day=date;}
            minimum=min(minimum,temperature);
            double mm=snow*step/1800;
            water+=mm;
            // Snow depth in cm, separate from liquid equivalent in mm.
            double decay=-expm1(-step/604800);
            accumulation=clamp(accumulation+(snow/1800*(1.15-.55*blowing)*604800-accumulation)*decay,0,150);
            step*=ratio;
            rotor+=speed*step;
            driftX=(driftX+windX*step)%32;
            driftZ=(driftZ+windZ*step)%32;
            // Surface friction slows drifting snow relative to airborne flakes.
            double transport=step*(.35+.23*blowing);
            sweepX=(sweepX+windX*transport)%64;
            sweepZ=(sweepZ+windZ*transport)%64;
            fall=(fall+step*1.25)%32;
            at=end;
        }
        sample(t);
        if(day!=today){minimum=temperature;water=0;day=today;}
        skyTime=(float)((skyTime+animation)%(200*PI));
        soil20=-16+1.6*noise(t/9000,14);
        soil80=-8+.7*noise(t/35000,15);
    }
}
