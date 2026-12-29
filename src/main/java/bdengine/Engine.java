package bdengine;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.concurrent.*;
import static bdengine.MenuFilm.Route.*;

@Mod("bdengine")
@Mod.EventBusSubscriber(modid="bdengine", value=Dist.CLIENT)
public class Engine {
    static final Executor ASSET_LOADER = task -> {
        Thread thread = new Thread(task, "Severnaya asset loader");
        thread.setDaemon(true);
        thread.setContextClassLoader(Engine.class.getClassLoader());
        thread.start();
    };
    @SubscribeEvent
    public static void opening(ScreenEvent.Opening event) {
        if(event.getNewScreen() instanceof TitleScreen && !Minecraft.getInstance().isDemo())
            event.setNewScreen(new Home());
    }
    static final int GOLD=0xffffbe77;
    static class Home extends Screen {
        MenuFilm.Route route=HOME;
        MenuFilm film;
        CompletableFuture<MenuFilm> loading;
        boolean moving,back,failed,captionPage,audioPage;
        final StationAudio audio=new StationAudio();
        double position,fade;
        long last;
        int left,top,panel;
        Home(){super(Component.literal("Северная-12"));}
        public boolean shouldCloseOnEsc(){return route!=HOME;}
        public void onClose(){
            if(audioPage){audio.close();audioPage=false;rebuildWidgets();return;}
            if(captionPage){captionPage=false;rebuildWidgets();return;}
            if(route==HOME)return;
            moving=back=true;clearWidgets();
        }
        void travel(MenuFilm.Route target){
            route=target;moving=true;back=false;position=0;clearWidgets();
        }
        void arrived(){
            if(back)route=HOME;
            back=moving=false;
            if(route==CONTINUE){minecraft.setScreen(new Expedition(null,true));return;}
            rebuildWidgets();
        }
        void row(int i,String label,Runnable action){row(i,label,"",action);}
        void row(int i,String label,String detail,Runnable action){
            boolean van=route==VAN;
            addRenderableWidget(new Button(left,top+51+i*(van?41:route==WORKSHOP&&!captionPage?22:25),panel,detail.isEmpty()?21:37,Component.literal(label),
                b->action.run(),s->s.get()){
                public void renderWidget(GuiGraphics g,int mx,int my,float delta){
                    int x=getX(),y=getY();
                    boolean hot=active&&isHoveredOrFocused();
                    int ink=!active?0xff76838d:hot?0xff191e20:0xfff1ede2;
                    g.fill(x,y,x+width,y+height,hot?GOLD:0xd5122029);
                    g.fill(x,y,x+2,y+height,hot?0xffffe6ae:0xff9d7954);
                    g.drawString(font,label,x+10,y+7,ink,false);
                    if(!detail.isEmpty())g.drawString(font,detail,x+10,y+21,hot?0xff43342a:0xffbbc8ce,false);
                    g.drawString(font,">",x+width-13,y+7,hot?ink:GOLD,false);
                }
            });
        }
        void start(Difficulty difficulty){
            minecraft.setScreen(new Expedition(difficulty,false));
        }
        protected void init(){
            minecraft.getWindow().setTitle("Северная-12");
            if(loading==null && film==null && !failed)loading=CompletableFuture.supplyAsync(()->{
                try{return new MenuFilm();}catch(Exception e){throw new CompletionException(e);}
            },Engine.ASSET_LOADER);
            left=Math.max(12,width/13);
            panel=Math.min(width-left*2,route==VAN?248:178);
            top=Math.max(8,(height-(route==HOME?153:222))/2);
            if(moving)return;
            if(route==HOME){
                row(0,"Новая игра",()->travel(VAN));
                row(1,"Продолжить",()->travel(CONTINUE));
                ((Button)children().get(1)).active=Expedition.hasSave();
                row(2,"Настройки",()->travel(WORKSHOP));
                row(3,"Выйти",minecraft::stop);
            }else if(route==VAN){
                row(0,"Лёгкая","Подсказки у дверей с трёх метров.",()->start(Difficulty.EASY));
                row(1,"Обычная","Подсказки у дверей с двух метров.",()->start(Difficulty.NORMAL));
                row(2,"Сложная","Открывайте двери вблизи, без подсказок.",()->start(Difficulty.HARD));
                row(3,"Назад",this::onClose);
            }else{
                if(audioPage){audio.controls(left,top+51,panel,w->addRenderableWidget(w),this::onClose);return;}
                if(captionPage){
                    row(0,"Субтитры   /   "+(Subtitles.enabled?"Вкл":"Выкл"),()->{
                        Subtitles.enabled=!Subtitles.enabled;captionSave();
                    });
                    row(1,"Подложка   /   "+(Subtitles.background?"Вкл":"Выкл"),()->{
                        Subtitles.background=!Subtitles.background;captionSave();
                    });
                    row(2,"Размер   /   "+Subtitles.sizes[Subtitles.size],()->{
                        Subtitles.size=(Subtitles.size+1)%3;captionSave();
                    });
                    row(3,"Назад",this::onClose);
                    return;
                }
                var o=minecraft.options;
                row(0,"Поле зрения   /   "+o.fov().get()+"°",()->{
                    o.fov().set(o.fov().get()>=100?60:o.fov().get()+5);save();
                });
                row(1,"Яркость   /   "+Math.round(o.gamma().get()*100)+"%",()->{
                    o.gamma().set(((Math.round(o.gamma().get()*10)+1)%11)/10.0);save();
                });
                row(2,"Чувствительность   /   "+Math.round(o.sensitivity().get()*100)+"%",()->{
                    o.sensitivity().set((Math.round(o.sensitivity().get()*10)%10+1)/10.0);save();
                });
                row(3,"Лимит FPS   /   "+o.framerateLimit().get(),()->{
                    int f=o.framerateLimit().get();
                    o.framerateLimit().set(f>=140?30:f>=120?140:f+30);save();
                });
                row(4,"Субтитры",()->{captionPage=true;rebuildWidgets();});
                row(5,"Звук",()->{audioPage=true;rebuildWidgets();});
                row(6,"Все настройки игры",()->minecraft.setScreen(new OptionsScreen(this,o)));
                row(7,"Назад",this::onClose);
            }
        }
        void captionSave(){Subtitles.save();rebuildWidgets();}
        void save(){minecraft.options.save();rebuildWidgets();}
        @Override public void removed(){
            if(audioPage)audio.close();
            if(film!=null)film.close();
            film=null;loading=null;last=0;fade=0;
        }
        @Override public boolean keyPressed(int key,int scan,int mods){
            if(moving&&(key==32||key==257)){
                if(film!=null)position=back?0:film.length(route);
                return true;
            }
            return super.keyPressed(key,scan,mods);
        }
        public void render(GuiGraphics g,int mx,int my,float partial){
            long now=System.nanoTime();
            double dt=last==0?0:Math.min(.075,(now-last)*1e-9);
            last=now;
            g.fill(0,0,width,height,0xff08121b);
            if(loading!=null&&loading.isDone()&&minecraft.getOverlay()==null){
                try{film=loading.join();film.prepare();}
                catch(RuntimeException e){
                    e.printStackTrace();if(film!=null)film.close();film=null;failed=true;
                }
                loading=null;
            }
            if(film!=null){
                double length=film.length(route);
                if(moving)position=Math.max(0,Math.min(length,position+dt*(back?-1.35:1)));
                film.draw(g,width,height,route,position,dt,minecraft.options.gamma().get());
                fade=Math.min(1,fade+dt*2);
                if(fade<1)g.fill(0,0,width,height,((int)(255*(1-fade))<<24)|0x08121b);
                if(moving && (back?position==0:position==length)){
                    arrived();if(minecraft.screen!=this)return;
                }
            }else if(failed&&moving){arrived();if(minecraft.screen!=this)return;}
            if(moving){
                if(route==CONTINUE&&film!=null){
                    int alpha=(int)(255*MenuFilm.smooth((position/film.length(route)-.72)/.28));
                    g.fill(0,0,width,height,alpha<<24);
                }
                return;
            }
            int edge=Math.min(width,left+panel+width/4);
            for(int i=0;i<64;i++){
                int a=(int)(198*(1-MenuFilm.smooth(i/64.)));
                g.fill(i*edge/64,0,(i+1)*edge/64,height,a<<24|0x030911);
            }
            String caption=route==VAN?"Н О В А Я   И Г Р А":route==WORKSHOP?"М А С Т Е Р С К А Я":"П О Л Я Р Н А Я   С Т А Н Ц И Я";
            g.drawString(font,caption,left,top,GOLD,false);
            g.pose().pushPose();g.pose().translate(left,top+15,0);
            float scale=route==HOME?2.65f:2.2f;
            g.pose().scale(scale,scale,1);
            g.drawString(font,route==VAN?"Сложность":audioPage?"Звук":captionPage?"Субтитры":route==WORKSHOP?"Настройки":"СЕВЕРНАЯ-12",0,0,0xfffff1df,false);
            g.pose().popPose();
            g.fill(left,top+41,left+32,top+43,GOLD);
            if(height>242)g.drawString(font,failed?"Не удалось загрузить сцену меню":film==null?"Загрузка станции…":"BD ENGINE   /   2.8.2",left,height-19,0xffa5b4bb,false);
            super.render(g,mx,my,partial);
            if(captionPage)Subtitles.draw(g,"Андрей  ·  Я внутри.",width,top+182);
        }
    }
}
