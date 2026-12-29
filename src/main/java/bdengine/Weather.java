package bdengine;

import java.util.*;
import org.joml.Matrix4f;
import static java.lang.Math.*;
import bdengine.LevelData.Marker;

/** Continuous station conditions. Fast gusts ride on a slower pressure front.
 * Only integrated quantities need storage in addition to the expedition clock. */
final class Weather {
    private long seed=new Random().nextLong();
    private double accumulation, water, minimum=-31, rotor;
    private long day;
    float cloud, snow, driftX, driftZ, fall;
    float visibility=85,aurora,windX,windZ,skyTime,blowing;
    double pressure=1007,temperature=-25;
    String condition="Штиль";
    private final Map<String,Double> values=new HashMap<>();
    private final List<Drive> drives=new ArrayList<>();

    void save(Properties p){
        p.setProperty("weather",seed+" "+water+" "+minimum+" "+day+" "+rotor+" "+driftX+" "+driftZ+" "+fall+" "+accumulation);
    }
    void restore(Properties p){
        String data=p.getProperty("weather");
        if(data==null)return;
        String[] v=data.split(" ");
        seed=Long.parseLong(v[0]);water=Double.parseDouble(v[1]);minimum=Double.parseDouble(v[2]);
        day=Long.parseLong(v[3]);rotor=Double.parseDouble(v[4]);
        driftX=Float.parseFloat(v[5]);driftZ=Float.parseFloat(v[6]);fall=Float.parseFloat(v[7]);accumulation=Double.parseDouble(v[8]);
    }
    private double knot(long i){
        long z=seed+i*0x9E3779B97F4A7C15L;
        z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;
        z=(z^(z>>>27))*0x94D049BB133111EBL;
        return ((z^(z>>>31))>>>11)*0x1.0p-52-1;
    }
    private double noise(double t,int stream){
        long i=(long)floor(t);
        double f=t-i;
        i+=((long)stream<<32);
        return knot(i)*(1-f*f*(3-2*f))+knot(i+1)*f*f*(3-2*f);
    }
    static double clamp(double x,double lo,double hi){return max(lo,min(hi,x));}
    void update(FieldBook field,double t,double dt,long today){
        double front=.67*sin(t/64+(seed&1023)*.00614)+.33*noise(t/115,1);
        double gust=3.3*noise(t/5,2)+1.4*noise(t/1.7,3)+.33*sin(t*4.1);
        double speed=clamp(13+9*front+4*noise(t/31,4)+gust,.1,39);
        double direction=(492+110*noise(t/215,5)+36*noise(t/38,6)+11*noise(t/4,7)+2*sin(t*1.1))%360;
        pressure=1007-14*front+2.6*noise(t/44,8);
        double rh=clamp(74+23*front+6*noise(t/23,9),32,100);
        double air=-25+5*front+3*noise(t/90,10)+.35*noise(t/7,11);
        cloud=(float)clamp((rh-52)/43,0,1);
        snow=(float)clamp((rh-77)/18,0,1);
        temperature=air;
        skyTime=(float)(t%86400);
        windX=(float)(-sin(toRadians(direction))*speed*.36);
        windZ=(float)(cos(toRadians(direction))*speed*.36);
        blowing=(float)clamp((speed-11)/11,0,1);
        visibility=(float)clamp(96-cloud*22-snow*33-blowing*27,14,96);
        aurora=(float)(clamp((noise(t/190,17)+.25)*1.6,0,1)*clamp((.55-cloud)*3,0,1));
        condition=blowing>.65&&snow>.55?"Пурга":blowing>.22?"Метель":snow>.05?"Снегопад":
            speed<2?"Штиль":cloud>.55?"Пасмурно":"Ясно";
        if(day!=0&&day!=today){minimum=air;water=0;}
        day=today;minimum=min(minimum,air);
        water+=snow*dt/900;accumulation+=snow*dt/900;
        rotor+=speed*dt;
        driftX=(float)((driftX-sin(toRadians(direction))*speed*dt*.36)%32);
        driftZ=(float)((driftZ+cos(toRadians(direction))*speed*dt*.36)%32);
        fall=(float)((fall+dt*1.25)%32);
        values.put("obs_025",direction);values.put("windFrom",direction);
        values.put("obs_032",speed);values.put("windSpeed",speed);
        values.put("obs_039",pressure);values.put("obs_046",rh);
        values.put("obs_079",air);values.put("airC",air);
        values.put("wetBulbC",air-(100-rh)*.035);values.put("minimumC",minimum);
        values.put("precipMm",water);values.put("solarFlux",0.);
        values.put("soilC20",-16+1.6*noise(t/350,12));
        values.put("soilC80",-8+.7*noise(t/1400,13));
        for(var d:drives){
            if(d.channel.startsWith("snowDepth"))values.put(d.channel,d.initial+accumulation);
            d.apply(values.get(d.channel),rotor);
        }
        values.forEach(field::value);
    }

    Scene.Group bind(Marker m){
        String channel=m.get("channel","");
        switch(channel){
            case "obs_025","obs_032","obs_039","obs_046","obs_079","airC","windFrom","windSpeed",
                 "minimumC","wetBulbC","solarFlux","soilC20","soilC80","precipMm","snowDepth1","snowDepth2","snowDepth3":break;
            default:return null;
        }
        var g=new Scene.Group();
        g.motion=new Matrix4f();
        drives.add(new Drive(m,channel,g.motion));
        return g;
    }
    // Geometry is already baked in world coordinates at the authored initial reading.
    private static final class Drive {
        final String channel,mode;
        final Matrix4f basis,inverse,motion;
        final double initial,lo,hi,slope,offset;
        Drive(Marker m,String key,Matrix4f target){
            channel=key;motion=target;mode=m.get("mode","");
            initial=m.number("initial",0);
            lo=m.number("valueMin",0);hi=m.number("valueMax",1);
            offset=m.number("outputMin",0);
            slope=switch(mode){
                case "bearing" -> m.number("radPerDegree",0);
                case "spin" -> m.number("radPerMeter",0);
                default -> (m.number("outputMax",1)-offset)/(hi-lo);
            };
            var a=m.parent();
            basis=new Matrix4f();
            for(int i=0;i<4;i++)for(int j=0;j<4;j++)basis.set(j,i,(float)a[i*4+j]);
            // Indexed writes in JOML 1.10.5 leave the identity fast path set.
            basis.determineProperties();
            inverse=new Matrix4f(basis).invert();
        }
        void apply(double value,double travel){
            float delta=(float)((clamp(value,lo,hi)-initial)*slope);
            motion.set(basis);
            switch(mode){
                case "rotate" -> motion.rotateZ(delta);
                case "bearing" -> motion.rotateY((float)((value-initial)*slope));
                case "spin" -> motion.rotateY((float)((travel*slope)%(2*PI)));
                case "position" -> motion.translate(0,delta,0);
                case "scale" -> {
                    double base=channel.equals("precipMm")?abs(basis.m11()):offset+(initial-lo)*slope;
                    motion.scale(1,(float)((offset+(clamp(value,lo,hi)-lo)*slope)/max(.00001,base)),1);
                }
            }
            motion.mul(inverse);
        }
    }
}
