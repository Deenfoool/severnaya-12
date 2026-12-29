package bdengine;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.*;
import net.minecraft.util.RandomSource;

final class StationAudio {
    private static final SoundSource[] channels={SoundSource.MASTER,SoundSource.VOICE,SoundSource.BLOCKS,SoundSource.WEATHER,SoundSource.PLAYERS};
    private static final String[] names={"Общая громкость","Голоса","Техника и машина","Ветер и метель","Предметы и вода"};
    private final AndreyVoice preview=new AndreyVoice();
    void controls(int x,int y,int width,Consumer<AbstractWidget> add,Runnable back){
        var options=Minecraft.getInstance().options;
        for(int i=0;i<channels.length;i++){
            var setting=options.getSoundSourceOptionInstance(channels[i]);
            String label=names[i];
            add.accept(new AbstractSliderButton(x,y+i*22,width,20,Component.empty(),setting.get()){
                {updateMessage();}
                protected void updateMessage(){setMessage(Component.literal(label+"   "+Math.round(value*100)+"%"));}
                protected void applyValue(){setting.set(value);}
            });
        }
        add.accept(Button.builder(Component.literal("Проверить голос Андрея"),button->{
            preview.play("");preview.play("INTRO_A_003");
        }).bounds(x,y+110,width,20).build());
        add.accept(Button.builder(Component.literal("Назад"),button->back.run()).bounds(x,y+132,width,20).build());
    }
    void close(){preview.play("");Minecraft.getInstance().options.save();}
    static SimpleSoundInstance object(SoundEvent event,float pitch,float gain){
        return new SimpleSoundInstance(event.getLocation(),SoundSource.PLAYERS,gain,pitch,RandomSource.create(),
            false,0,SoundInstance.Attenuation.NONE,0,0,0,true);
    }
}
