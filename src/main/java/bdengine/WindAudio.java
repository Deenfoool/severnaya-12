package bdengine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

/** Two seamless, synthesized wind loops mixed on the weather channel. */
final class WindAudio implements AutoCloseable {
    private static final class Layer extends AbstractTickableSoundInstance {
        Layer(String name){
            super(Expedition.click(name),SoundSource.WEATHER,RandomSource.create());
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
        low.mix(muted?0:(float)(level*(.22+.33*exposed)),rate);
        high.mix(muted?0:(float)(level*level*(.028+.6*exposed)),rate);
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
    }
    @Override public void close(){
        if(low==null)return;
        var sound=Minecraft.getInstance().getSoundManager();
        sound.stop(low);sound.stop(high);low=high=null;
    }
}
