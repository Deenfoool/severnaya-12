package bdengine;

import java.util.*;
import org.joml.Matrix4f;
import static java.lang.Math.*;
import bdengine.LevelData.Marker;

/** Applies atmospheric measurements to the instrument meshes and field book. */
final class Weather extends Atmosphere {
    final RecorderLog log=new RecorderLog();
    @Override void save(Properties p){super.save(p);log.save(p);}
    @Override void restore(Properties p){super.restore(p);log.load(p);}
    private final Map<String,Double> values=new HashMap<>();
    private final List<Drive> drives=new ArrayList<>();

    void update(FieldBook field,double t,double dt,long today){
        update(field,t,dt,today,dt);
    }
    void update(FieldBook field,double t,double dt,long today,double animation){
        advance(t,dt,today,animation);
        record(log,t,dt);
        double rh=humidity,air=temperature;
        values.put("obs_025",direction);values.put("windFrom",direction);
        values.put("obs_032",speed);values.put("windSpeed",speed);
        values.put("obs_039",pressure);values.put("obs_046",rh);
        values.put("obs_079",air);values.put("airC",air);
        values.put("wetBulbC",air-(100-rh)*.035);values.put("minimumC",minimum);
        values.put("precipMm",water);values.put("solarFlux",0.);
        values.put("soilC20",soil20);
        values.put("soilC80",soil80);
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
