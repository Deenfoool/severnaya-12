package bdengine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** Station ambience. Machinery follows shaft speed and distance from each source. */
final class WindAudio implements AutoCloseable {
    private static final class Layer extends AbstractTickableSoundInstance {
        Layer(String name){this(name,SoundSource.WEATHER);}
        Layer(String name,SoundSource source){
            super(Expedition.click(name),source,RandomSource.create());
            looping=true;
            relative=true;
            attenuation=SoundInstance.Attenuation.NONE;
            volume=.001f;
        }
        @Override public boolean canStartSilent(){return true;}
        @Override public void tick(){}
        void mix(float gain,float rate){
            volume=gain;
            pitch=rate;
        }
    }

    private Layer low,high;
    private final Layer[] plant=new Layer[3];
    private final long[] nextPlay=new long[3];
    private void machinery(Expedition game,int i,double x,double z,double volume,double pitch){
        double distance=Math.hypot(game.x-x,game.z-z);
        boolean room=game.x>.17&&game.x<9.5&&game.z>12.66&&game.z<19.34&&game.heightEye<5;
        float gain=game.paused?0:(float)(volume*(room?1:.21)*Math.max(0,1-distance/21)/(1+distance*distance*.044));
        var sound=Minecraft.getInstance().getSoundManager();
        if(gain<.002f){
            if(plant[i]!=null){sound.stop(plant[i]);plant[i]=null;nextPlay[i]=0;}
            return;
        }
        if(plant[i]==null)plant[i]=new Layer(i==2?"pump":"diesel",SoundSource.BLOCKS);
        plant[i].mix(gain,(float)pitch);
        long now=System.nanoTime();
        if(now>nextPlay[i]){
            if(!sound.isActive(plant[i]))sound.play(plant[i]);
            nextPlay[i]=now+2_000_000_000L;
        }
    }
    private Layer van;
    private double duck=1;
    void ride(double dt,double outside,boolean speech){
        duck+=((speech?.27:1)-duck)*(-Math.expm1(-dt*(speech?14:3)));
        update(dt,21,outside,false);
        if(van==null){
            van=new Layer("diesel",SoundSource.BLOCKS);
            Minecraft.getInstance().getSoundManager().play(van);
        }
        van.mix((float)(.16*duck),.87f);
    }
    void endRide(){
        if(van!=null){Minecraft.getInstance().getSoundManager().stop(van);van=null;}
        duck=1;
    }
    private double level,exposed;
    private long retry;
    void update(double dt,double speed,double outside,boolean muted){
        var sound=Minecraft.getInstance().getSoundManager();
        if(low==null){
            low=new Layer("wind_low");
            high=new Layer("wind_high");
        }
        long now=System.nanoTime();
        if(now>retry&&!muted){
            if(!sound.isActive(low))sound.play(low);
            if(!sound.isActive(high))sound.play(high);
            retry=now+2_000_000_000L;
        }
        level+=(Math.min(1,speed/24)-level)*(-Math.expm1(-dt*1.6));
        exposed+=(outside-exposed)*(-Math.expm1(-dt*3));
        float rate=(float)(.82+.31*level);
        low.mix(muted?0:(float)(duck*level*(.22+.33*exposed)),rate);
        high.mix(muted?0:(float)(duck*level*level*(.028+.6*exposed)),rate);
    }
    void station(Expedition game,double dt){
        boolean inside=game.heightEye<5&&game.x>=0&&game.x<=28.5&&game.z>=0&&game.z<=19.5;
        boolean workshop=game.heightEye<4.7&&Math.abs(game.x-20)<5.6&&Math.abs(game.z-40)<6;
        double outside=inside||workshop?0:1;
        if(inside||workshop)for(var g:game.scene.groups){
            if(g.progress<=0||!(g.id.equals("door_entrance")||g.id.startsWith("gate_")))continue;
            double distance=Math.hypot(game.x-g.x,game.z-g.z);
            outside=Math.max(outside,g.progress*Math.max(0,1-distance/6));
        }
        update(dt,game.scene.weather.speed,outside,game.paused);
        var d=game.scene.machinery.diesel;
        for(int i=0;i<2;i++){
            double speed=d.reading(11+i*6)/1500;
            double current=d.reading(29+i*24);
            machinery(game,i,3.04,i==0?14.8:17.57,speed*(.48+current*.004),.52+.48*speed+i*.013);
        }
        machinery(game,2,6.23,18.4,d.transfer?.42:0,d.power()?1:.62);
    }
    @Override public void close(){
        if(low==null)return;
        var sound=Minecraft.getInstance().getSoundManager();
        for(int i=0;i<plant.length;i++)if(plant[i]!=null){sound.stop(plant[i]);plant[i]=null;nextPlay[i]=0;}
        sound.stop(low);sound.stop(high);low=high=null;
    }
}
