package bdengine;

import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import static org.lwjgl.glfw.GLFW.*;

final class Expedition extends Screen {
    static Path folder(){return Minecraft.getInstance().gameDirectory.toPath().resolve("expeditions");}
    static Path last(){
        if(Files.isDirectory(folder()))try(var files=Files.list(folder())){
            return files.filter(p->p.toString().endsWith(".sav")).max(Comparator.comparingLong(p->p.toFile().lastModified())).orElse(null);
        }catch(IOException ignored){}
        return null;
    }
    static boolean hasSave(){return last()!=null;}
    static CompletableFuture<Scene> read(){return CompletableFuture.supplyAsync(()->{
        try{return new Scene();}catch(IOException e){throw new CompletionException(e);}
    },Engine.ASSET_LOADER);}
    CompletableFuture<Scene> loading=read(),reload;
    String info="";
    long until;
    boolean flight,markers,bag,grounded,bagHeld,torchHeld,jumpHeld;
    double feet,velocity,crouch;

    final Map<String,String> inventory=new LinkedHashMap<>();
    double body(){return 1.78-.61*crouch;}
    boolean settle(double expected){
        var gap=scene.landing(x,z,expected);
        if(gap==null)return false;
        feet=gap.floor();velocity=0;grounded=true;
        crouch=gap.ceiling()-feet<1.78?1:0;
        heightEye=feet+body()-.17;
        return true;
    }
    void recover(double expected){
        if(!settle(expected)&&!settle(scene.spawnY()))spawn();
    }
    void move(double nx,double nz){
        if(x==nx&&z==nz)return;
        var gap=scene.gap(nx,nz,feet+(grounded?.24:0));
        if(!Double.isFinite(gap.floor())||gap.ceiling()<Math.max(feet,gap.floor())+body()-.0001)return;
        x=nx;z=nz;
        if(grounded&&gap.floor()>feet)feet=gap.floor();
    }
    boolean snowUnderfoot;
    void physics(double dt,boolean low){
        var gap=scene.gap(x,z,feet);
        if(!Double.isFinite(gap.floor())||gap.ceiling()<feet+body()-.001){recover(feet);return;}
        double next=Math.max(0,Math.min(1,crouch+(low?1:-1)*dt*6));
        if(low||feet+1.78-.61*next<=gap.ceiling()+.0001)crouch=next;
        velocity-=16*dt;
        feet+=velocity*dt;
        if(feet+body()>gap.ceiling()){feet=gap.ceiling()-body();velocity=Math.min(0,velocity);}
        grounded=feet<=gap.floor();snowUnderfoot=grounded&&gap.snow();
        if(grounded){feet=gap.floor();velocity=0;}
        if(!Double.isFinite(feet)||feet<scene.spawnY()-8)spawn();
        heightEye=feet+body()-.17;
    }
    void jump(){
        if(grounded){velocity=5.25;grounded=false;}
    }
    final Map<String,Carry.Spot> placed=new LinkedHashMap<>();
    int selected;
    boolean actionHeld;
    final Survival survival=new Survival();
    final Rest rest=new Rest();
    final WindAudio windAudio=new WindAudio();
    final Hotbar hotbar=new Hotbar();
    void select(int i){selected=Math.max(0,Math.min(inventory.size()-1,i));}
    void slot(int i){
        var index=hotbar.index(this,i);
        if(index<inventory.size()){select(index);choose();}
        else{board(false);scene.hand.equip("");}
    }
    String heldDocument(){
        if(scene.hand.held!=null)for(var part:scene.hand.held.parts){
            String key=scene.originals.get(part);
            if(key!=null&&!key.equals("desktop")&&!key.equals("board"))return key;
        }
        return null;
    }
    void choose(){
        if(inventory.isEmpty())return;
        String id=new ArrayList<>(inventory.keySet()).get(selected);
        var hand=scene.hand;
        if(id.equals(scene.boardId)){
            bag=false;capture(true);board(!scene.tablet.visible());return;
        }
        board(false);
        select(new ArrayList<>(inventory.keySet()).indexOf(id));
        if(!scene.library.containsKey(id)){bag=false;capture(true);notice("Модель скрыта или удалена в BDE");return;}
        hand.equip(id.equals(hand.id())?"":id);
        if(heldDocument()!=null)scene.paper.open(heldDocument());
        bag=false;capture(true);save();
    }
    public boolean mouseScrolled(double x,double y,double delta){
        if(survival.body.dead()||active&&scene.radio.sending())return true;
        if(active&&!paused&&scene.strip!=null){
            scene.strip.step(-(int)Math.signum(delta)*(key(GLFW_KEY_LEFT_CONTROL)>0?60:key(GLFW_KEY_LEFT_SHIFT)>0?10:1));return true;
        }
        if(active&&scene.paper.active()){scene.paper.scroll(delta);return true;}
        if(active&&scene.pc.active()){scene.pc.wheel(delta);return true;}
        if(bag)select(selected-(int)Math.signum(delta));
        else if(active&&!paused&&!rest.active()&&!scene.hand.placing&&!scene.tablet.visible()
                &&!scene.hand.inspect&&scene.radiator>=0&&delta!=0)
            heatControl((int)Math.signum(delta));
        else if(active&&!paused&&!rest.active()&&!scene.hand.placing&&!scene.tablet.visible()
                &&target instanceof Machinery.Drive d&&Diesel.valve(d.number)&&delta!=0)
            operate(d.number,(int)Math.signum(delta));
        else if(active&&!paused&&!rest.active()&&!scene.hand.placing&&target instanceof RecorderBody.Control c&&c.type==RecorderBody.Type.DIAL)
            instrumentUse(-(int)Math.signum(delta),false);
        else if(active&&!paused&&scene.tablet.visible())turnPage(-(int)Math.signum(delta));
        else if(active&&!paused){
            var hand=scene.hand;
            if(hand.placing){hand.turn=Math.floorMod(hand.turn+(int)Math.signum(delta),4);hand.preview=null;}
            else if(hand.held!=null&&hand.held.radio()){
                if(scene.radio.on&&delta!=0){
                    radioClick(true);scene.radio.channel=Math.floorMod(scene.radio.channel+(int)Math.signum(delta),16);
                    voice.channelChanged((int)day(),scene.radio.channel);
                    notice(scene.radio.status());save();
                }else if(!scene.radio.on)notice("ЛКМ   Включить рацию");
            }else if(hand.inspect)hand.spin+=delta*.27;
        }
        return true;
    }
    void grantRadio(){
        if(!placed.containsKey(Radio.ID))inventory.putIfAbsent(Radio.ID,scene.library.get(Radio.ID).item.name());
    }
    void applyLayout(Scene next,String id,boolean light){
        var removed=new HashSet<>(inventory.keySet());
        removed.addAll(survival.body.eaten);
        removed.addAll(placed.keySet());
        next.removeItems(removed);
        placed.forEach(next::place);
        if(inventory.containsKey(id)&&!id.equals(next.boardId))next.hand.equip(id);
        next.torch=light&&next.hand.held!=null&&next.hand.held.light();
    }
    void action(){
        var hand=scene.hand;
        if(hand.held==null)return;
        if(hand.placing){
            if(!hand.valid||hand.preview==null){notice("Выберите свободную горизонтальную поверхность");return;}
            String id=hand.id();
            var spot=hand.preview;
            scene.place(id,spot);
            placed.put(id,spot);inventory.remove(id);select(selected);hand.equip("");
            target=null;control=null;scene.aimed=null;
            notice("Предмет установлен");save();
        }else if(hand.held.radio()){
            WindAudio.effect(scene.radio.on?"radio_off":"radio_static",scene.radio.on?.48f:.28f);
            scene.radio.on=!scene.radio.on;
            notice(scene.radio.status());save();
        }else if(hand.held.light()){
            scene.torch=!scene.torch;save();
        }else if(hand.held.hammer()){
            if(hand.swing>0)return;
            hand.swing=1;
            if(scene.distance<=1.65)Minecraft.getInstance().getSoundManager().play(
                StationAudio.object(net.minecraft.sounds.SoundEvents.WOOD_HIT,.78f,.8f));
        }else hand.inspect=!hand.inspect;
    }
    void flashlight(){
        var hand=scene.hand;
        if(hand.held==null||!hand.held.light()){
            for(String id:inventory.keySet()){
                var m=scene.library.get(id);
                if(m!=null&&m.flashlight()){select(new ArrayList<>(inventory.keySet()).indexOf(id));hand.equip(id);break;}
            }
        }
        if(hand.held!=null&&hand.held.light()){hand.placing=false;action();}
        else notice("Сначала найдите ручной фонарь");
    }
    double heightEye=1.61,homeX,homeZ,homeYaw,homePitch;
    LevelData.Marker control;
    String zone="";
    final Path file;
    final Dispatch dispatch=new Dispatch();
    private boolean vHeld,waitHeld;
    private Dispatch.Sheet outgoing;
    boolean receiver(){
        return inventory.containsKey(Radio.ID)&&scene.radio.tuned();
    }
    private void radioClick(boolean down){
        minecraft.getSoundManager().play(StationAudio.object(down?CLICK_ON:CLICK_OFF,down?1.26f:1.04f,.32f));
    }
    private void pushRadio(){
        if(vHeld)return;
        vHeld=true;
        if(!receiver()){
            notice(!inventory.containsKey(Radio.ID)?"Сначала возьмите рацию":
                !scene.radio.on?"Возьмите рацию в руку и включите ЛКМ":"Диспетчер на канале 01 • смените канал колесом");
            return;
        }
        boolean reply=day()==1&&shift.choosing();
        if(!reply&&(day()==1?shift.busy():AndreyVoice.call(voice.current))){
            notice("Эфир занят • дождитесь паузы");return;
        }
        outgoing=reply?null:sheet(Dispatch.period(stationMinute()%1440));
        scene.radio.push();radioClick(true);
    }
    private void releaseRadio(){
        vHeld=false;
        if(!active||!scene.radio.sending())return;
        radioClick(false);
        boolean send=scene.radio.release();
        if(paused||bag||!minecraft.isWindowActive()||!receiver()||survival.body.dead())return;
        if(!send){notice("Удерживайте V до подсказки");return;}
        if(outgoing==null){
            if(day()==1&&shift.choosing()){shift.answer();duties.radio=true;save();}
            return;
        }
        boolean free=dispatch.pending<0;
        notice(dispatch.submit(outgoing,outgoing.data(),true,stationMinute()));
        if(free&&dispatch.pending==outgoing.slot())voice.transmission((int)day());
        outgoing=null;save();
    }
    final DutyBook duties=new DutyBook();
    private int shownMinute=-1,shownRevision=-1,shownCount=-1;
    final AndreyVoice voice=new AndreyVoice();
    final DayOne shift=new DayOne();
    Difficulty mode;
    Scene scene;
    double x=14.25,z=9.75,yaw=Math.PI/2,pitch=0;
    double[] mx={0},my={0};
    boolean paused,active,skip,captured;
    String fault="";
    long prev=System.nanoTime(),saved=prev;
    Scene.Group target;
    Expedition(Difficulty mode,boolean resume){
        super(Component.literal("Северная-12"));
        this.mode=mode;skip=resume;
        if(!resume){
            var dir=LevelData.path().getParent().resolveSibling("intro");
            opening=CompletableFuture.supplyAsync(()->{
                try{return new Intro(dir);}catch(IOException e){throw new CompletionException(e);}
            },Engine.ASSET_LOADER);
        }
        file=resume?last():folder().resolve(UUID.randomUUID()+".sav");
    }
    long win(){return minecraft.getWindow().getWindow();}
    final StationAudio audio=new StationAudio();
    boolean audioPage;
    void closeAudio(){audio.close();audioPage=false;clearWidgets();}
    protected void init(){
        minecraft.getWindow().setTitle("Северная-12");
        if(audioPage)audio.controls(width/2-100,height/2-72,200,w->addRenderableWidget(w),this::closeAudio);
    }
    void capture(boolean on){
        if(captured==on)return;
        captured=on;
        glfwSetInputMode(win(),GLFW_CURSOR,on?GLFW_CURSOR_DISABLED:GLFW_CURSOR_NORMAL);
        glfwGetCursorPos(win(),mx,my);
        prev=System.nanoTime();
    }
    private Path safe(){return file.resolveSibling(file.getFileName()+".safe");}
    void save(){
        if(!active||survival.body.dead())return;
        try{
            Files.createDirectories(folder());
            Properties p=new Properties();
            survival.body.save(p);scene.heating.plant.save(p);
            voice.save(p);shift.save(p);dispatch.save(p);duties.save(p);
            p.setProperty("slot",Integer.toString(selected));scene.machinery.diesel.save(p);scene.radio.save(p);scene.weather.save(p);scene.field.save(p);p.setProperty("clockStart",startDate.toString());p.setProperty("elapsed",Double.toString(seconds));
            p.setProperty("tablet",Boolean.toString(scene.tablet.visible()));
            p.setProperty("mode",mode.name());p.setProperty("camera",flight?homeX+" "+homeZ+" "+homeYaw+" "+homePitch:x+" "+z+" "+yaw+" "+pitch);
            for(String id:scene.off)p.setProperty("off."+id,"true");
            for(var g:scene.groups)if(g.open&&g.persistent())p.setProperty(g.stateKey(),"open");
            int i=0;
            for(var entry:inventory.entrySet()){
                p.setProperty("item."+i,entry.getKey());p.setProperty("label."+i++,entry.getValue());
            }
            placed.forEach((id,pos)->p.setProperty("placed."+id,pos.encode()));
            p.setProperty("held",scene.hand.id());
            p.setProperty("anchorY",Double.toString(scene.spawnY()));
            p.setProperty("feet",Double.toString(feet));
            p.setProperty("torch",Boolean.toString(scene.torch));
            Path tmp=file.resolveSibling(file.getFileName()+".tmp");
            try(var out=Files.newOutputStream(tmp)){p.store(out,"S12 v23");}
            if(survival.body.danger()&&Files.exists(file)&&!Files.exists(safe()))Files.copy(file,safe());
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);
            if(!survival.body.danger())Files.deleteIfExists(safe());
            saved=System.nanoTime();
        }catch(IOException e){fault="Не удалось сохранить игру";e.printStackTrace();}
    }
    void restore()throws IOException{
        var p=new Properties();
        try(var in=Files.newInputStream(file)){p.load(in);}
        for(int i=0;p.containsKey("item."+i);i++)inventory.put(p.getProperty("item."+i),p.getProperty("label."+i,"Предмет"));
        survival.body.load(p);voice.load(p);shift.load(p);dispatch.load(p);duties.load(p);
        select(Integer.parseInt(p.getProperty("slot","0")));
        placed.clear();
        for(String key:p.stringPropertyNames())if(key.startsWith("placed."))placed.put(key.substring(7),Carry.Spot.decode(p.getProperty(key)));
        grantRadio();
        boolean light=Boolean.parseBoolean(p.getProperty("torch"));
        String id=p.getProperty("held",light?inventory.entrySet().stream().filter(e->e.getValue().equals("Ручной фонарь")).map(Map.Entry::getKey).findFirst().orElse(""):"");
        applyLayout(scene,id,light);
        startDate=java.time.LocalDate.parse(p.getProperty("clockStart",startDate.toString()));
        seconds=Double.parseDouble(p.getProperty("elapsed","0"));
        scene.heating.plant.load(p);
        scene.machinery.diesel.load(p);scene.radio.load(p);scene.weather.restore(p);scene.field.load(p);
        if(inventory.containsKey(scene.boardId)&&Boolean.parseBoolean(p.getProperty("tablet","false")))board(true);
        mode=Difficulty.valueOf(p.getProperty("mode"));
        String[] c=p.getProperty("camera").split(" ");
        x=Double.parseDouble(c[0]);z=Double.parseDouble(c[1]);yaw=Double.parseDouble(c[2]);pitch=Double.parseDouble(c[3]);
        for(String k:p.stringPropertyNames())if(k.startsWith("off."))scene.off.add(k.substring(4));
        var migrated=new HashSet<String>();
        for(var g:scene.groups)if(g.persistent()&&("open".equals(p.getProperty(g.stateKey()))||
            !g.uuid.isBlank()&&"open".equals(p.getProperty(g.id))&&migrated.add(g.id))){
            g.open=true;g.progress=1;
        }
        double offset=scene.spawnY()-Double.parseDouble(p.getProperty("anchorY",Double.toString(scene.spawnY())));
        recover(Double.parseDouble(p.getProperty("feet","0"))+offset);
    }
    public void removed(){
        windAudio.close();endMovie();hotbar.close();capture(false);save();if(scene!=null)scene.close();
    }
    public boolean shouldCloseOnEsc(){return false;}
    void menu(){minecraft.setScreen(new Engine.Home());}
    void notice(String text){info=text;until=System.nanoTime()+4_000_000_000L;}
    void spawn(){
        grantRadio();
        if(scene.spawn!=null){
            x=scene.spawn.pos().x;z=scene.spawn.pos().z;
            yaw=Math.toRadians(scene.spawn.number("yaw","-X".equals(scene.spawn.get("direction",""))?-90:90));pitch=0;
        }
        double cx=x,cz=z;
        if(settle(scene.spawnY()))return;
        for(int ring=1;ring<=10;ring++)for(int i=0;i<12;i++){
            double angle=i*Math.PI/6;
            x=cx+.35*ring*Math.cos(angle);z=cz+.35*ring*Math.sin(angle);
            if(settle(scene.spawnY()))return;
        }
        x=cx;z=cz;feet=scene.spawnY();heightEye=feet+1.61;velocity=0;
        flight=true;homeX=x;homeZ=z;homeYaw=yaw;homePitch=pitch;
        notice("Нет пола у точки старта. Включён полёт. Проверьте маркер BDE.");
    }
    LevelData.Marker findSwitch(Vec3 eye,Vec3 dir){
        LevelData.Marker best=null;
        double alignment=.985;
        for(var m:scene.markers)if(m.type().equals("switch")){
            Vec3 delta=m.world().subtract(eye);
            double dot=delta.normalize().dot(dir);
            // Workshop markers are embedded in the body of the physical button.
            double inset="toggle_circuit".equals(m.get("action",""))?.095:0;
            if(delta.lengthSqr()<2.1*2.1&&dot>alignment&&scene.visible(eye,m.world().subtract(delta.normalize().scale(inset)))){
                best=m;alignment=dot;
            }
        }
        return best;
    }
    boolean useHeld;
    static final net.minecraft.sounds.SoundEvent CLICK_ON=click("switch_on"),CLICK_OFF=click("switch_off");
    static net.minecraft.sounds.SoundEvent click(String name){
        return net.minecraft.sounds.SoundEvent.createVariableRangeEvent(new net.minecraft.resources.ResourceLocation("bdengine",name));
    }
    private int instrument(){
        if(target instanceof RecorderBody.Control c)return c.index();
        if(target instanceof Machinery.Drive d&&d.recorder())return d.channel();
        return -1;
    }
    private void instrumentUse(int turn,boolean doorOnly){
        int i=instrument();
        if(i<0||reload!=null)return;
        var body=scene.machinery.bodies[i];
        var log=scene.weather.log;
        if(!doorOnly&&target==body.dial){
            log.turn(i,turn);
            notice("Период   "+RecorderLog.PERIOD_LABEL[log.dial[i]]+"   •   Выберите диапазон");
        }else if(!doorOnly&&(target==body.left||target==body.right)){
            int button=target==body.left?0:1;
            if(log.dial[i]<0){notice("Сначала поверните ручку периода");return;}
            if(log.running(i)&&log.range[i]==button&&log.period[i]==log.dial[i]){
                notice("Запись уже идёт");return;
            }
            if(!log.begin(i,button))return;
            notice("Запись начата   •   "+RecorderLog.PERIOD_LABEL[log.period[i]]+"   •   "+log.low(i)+"…"+log.high(i)+" "+RecorderLog.UNIT[i]);
        }else if(doorOnly||target==body.frame||target==body.door){
            log.open[i]=!log.open[i];
        }else{
            if(!log.open[i]||body.door.value<.85){notice("Откройте стеклянную дверцу");return;}
            if(!log.ready(i)){notice("Сначала задайте период и диапазон");return;}
            board(false);scene.strip=new RecorderView(this,i);
            return;
        }
        Minecraft.getInstance().getSoundManager().play(StationAudio.object(CLICK_ON,1f,.42f));
        save();
    }
    private void instrumentHint(GuiGraphics g){
        int i=instrument();
        var body=scene.machinery.bodies[i];var log=scene.weather.log;
        String action;
        if(target==body.dial)action="E / Колесо   Период";
        else if(target==body.left||target==body.right){
            int b=target==body.left?0:1;
            action="E   "+(log.running(i)?"Новая запись":"Запись")+"   "+RecorderLog.MIN[i][b]+"…"+RecorderLog.MAX[i][b]+" "+RecorderLog.UNIT[i];
        }else if(target==body.frame||target==body.door)
            action=log.open[i]?"E   Закрыть дверцу":"E   Открыть дверцу";
        else action=log.open[i]?"E   Достать диаграмму    R   Закрыть":"R   Открыть дверцу";
        String status=log.dial[i]<0?"Установите период":RecorderLog.PERIOD_LABEL[log.dial[i]]+"   "+
            (log.dial[i]!=log.period[i]||log.range[i]<0?"Выберите диапазон":log.running(i)?"Идёт запись":"Запись завершена");
        g.drawCenteredString(font,RecorderLog.TITLE[i]+"   ·   "+status,width/2,height-65,0xffeee6d4);
        g.drawCenteredString(font,action,width/2,height-53,Engine.GOLD);
    }
    private void operate(int channel,int direction){
        var diesel=scene.machinery.diesel;
        String message=direction==0?diesel.use(channel):diesel.adjust(channel,direction);
        minecraft.getSoundManager().play(StationAudio.object(
            diesel.position(channel)>0?CLICK_ON:CLICK_OFF,Diesel.valve(channel)?.65f:.85f,.55f));
        notice(message);
        save();
    }
    private void heatControl(int delta){
        int i=scene.radiator;
        Heating h=scene.heating.plant;
        if(delta==0&&i!=Heating.BOILER){
            h.inspect(i);
            if(h.working(i))h.inspected=true;
        }else{
            if(delta==0)delta=h.mode==4?-4:1;
            h.adjust(i,delta);
            minecraft.getSoundManager().play(StationAudio.object(delta<0?CLICK_OFF:CLICK_ON,.72f,.55f));
        }
        shownMinute=-1;
        notice(h.diagnosis(i,scene.machinery.diesel.power()));
        save();
    }
    void use(){
        if(instrument()>=0){instrumentUse(1,false);return;}
        if(scene.radiator>=0&&!scene.hand.inspect){
            heatControl(0);return;
        }
        if(scene.aimed!=null){
            var item=scene.aimed;
            if(inventory.size()>=6){notice("Все шесть ячеек заняты. Поставьте предмет клавишей R");return;}
            if(item.name().equals("Ручной фонарь"))duties.torch=true;
            placed.remove(item.id());
            inventory.put(item.id(),item.name());select(inventory.size()-1);
            scene.removeItems(Set.of(item.id()));
            control=null;target=null;
            if(item.id().equals(scene.boardId))notice("Полевой планшет    •    B   Достать");
            else notice("В рюкзаке   /   "+item.name()+(item.name().equals("Ручной фонарь")?"    •    F   Свет":""));
            save();
        }else if(control!=null){
            String id=control.get("group","main");
            scene.toggle(id);
            var sound=scene.off.contains(id)?CLICK_OFF:CLICK_ON;
            Minecraft.getInstance().getSoundManager().play(StationAudio.object(sound,1f,.77f));
            notice(control.name()+(scene.off.contains(id)?" — свет выключен":" — свет включён"));
        }else if(target!=null){
            if(target instanceof Machinery.Pump)operate(75,0);
            else if(target instanceof Machinery.Drive d)operate(d.number,0);
            else if(target.fixture!=null)target.fixture.use(this);else target.open=!target.open;
        }
    }
    void toggleFlight(){
        if(!flight){
            save();homeX=x;homeZ=z;homeYaw=yaw;homePitch=pitch;
        }else{
            x=homeX;z=homeZ;yaw=homeYaw;pitch=homePitch;heightEye=1.61;
            flight=false;recover(feet);return;
        }
        flight=true;
    }
    void refresh(){
        if(reload==null||!reload.isDone())return;
        Scene next=null;
        try{
            next=reload.join();
            var previous=new HashMap<String,Scene.Group>();
            for(var g:scene.groups)if(g.persistent())previous.put(g.stateKey(),g);
            for(var g:next.groups)if(g.persistent()){
                var old=previous.get(g.stateKey());
                if(old!=null&&Objects.equals(g.fixture==null?null:g.fixture.action,old.fixture==null?null:old.fixture.action)){
                    g.open=old.open;g.progress=old.progress;
                }
            }
            next.off.clear();next.off.addAll(scene.off);
            next.debug=scene.debug;
            Properties copy=new Properties();scene.field.save(copy);next.field.load(copy);
            scene.heating.plant.save(copy);next.heating.plant.load(copy);
            scene.machinery.diesel.save(copy);next.machinery.diesel.load(copy);
            scene.radio.save(copy);next.radio.load(copy);
            scene.weather.save(copy);next.weather.restore(copy);next.weather.update(next.field,seconds,0,day());next.machinery.update(seconds,0,next.weather);
            boolean shown=scene.tablet.visible();
            applyLayout(next,scene.hand.id(),scene.torch);next.prepare();
            Scene old=scene;scene=next;next=null;
            target=null;control=null;document=null;old.close();
            if(shown)board(true);measurement=null;
            feet+=scene.spawnY()-old.spawnY();
            if(!flight)recover(feet);
            notice("F5   /   Карта обновлена    •    Скрыто групп и объектов: "+scene.hidden);
            System.out.println("S12 F5 OK "+LevelData.path());
        }catch(Exception e){
            if(next!=null)next.close();
            notice("F5   /   Ошибка файла. Предыдущая сцена сохранена");
            e.printStackTrace();
        }finally{reload=null;prev=System.nanoTime();}
    }
    void overlay(GuiGraphics g,Matrix4f proj,Matrix4f view){
        if(markers){
            var vp=new Matrix4f(proj).mul(view);
            for(var m:scene.markers){
                Vec3 p=m.world();
                var clip=vp.transform(new org.joml.Vector4f((float)p.x,(float)p.y,(float)p.z,1));
                if(clip.w<=.1||Math.abs(clip.x)>clip.w||Math.abs(clip.y)>clip.w)continue;
                int a=(int)((clip.x/clip.w+1)*width*.5),b=(int)((1-clip.y/clip.w)*height*.5);
                int color=switch(m.type()){case "light"->0xffffc875;case "spawn"->0xff88ffa0;case "window"->0xff8ad9ff;default->0xffdfc4ff;};
                g.fill(a-2,b-2,a+3,b+3,color);
                if(p.distanceToSqr(new Vec3(x,heightEye,z))<49)g.drawCenteredString(font,m.name(),a,b-13,color);
            }
        }
        if(markers||flight||scene.debug){
            g.fill(4,4,Math.min(width-4,328),32,0xc4121720);
            g.drawString(font,"F5 Карта   F6 Полёт   F7 Метки   F8 Коллизии   F9 Старт",9,9,0xffeee6da);
            g.drawString(font,String.format(Locale.ROOT,"X %.2f   Y %.2f   Z %.2f   %s",x,heightEye,z,flight?"ПОЛЁТ":"ИГРОК"),9,21,Engine.GOLD);
        }
        if(reload!=null||System.nanoTime()<until){
            String text=reload!=null?"Чтение Severnaya-12.bdengine…":info;
            g.fill(width/2-font.width(text)/2-6,36,width/2+font.width(text)/2+6,53,0xe9121720);
            g.drawCenteredString(font,text,width/2,41,Engine.GOLD);
        }
    }
    public boolean keyReleased(int key,int scan,int mods){
        if(key>=GLFW_KEY_1&&key<=GLFW_KEY_6)slotHeld=false;
        if(key==GLFW_KEY_B)bHeld=false;
        if(active&&scene.pc.active())scene.pc.key(key,false,mods);
        if(key==GLFW_KEY_TAB||key==GLFW_KEY_I)bagHeld=false;
        if(key==GLFW_KEY_SPACE)jumpHeld=false;
        if(key==GLFW_KEY_F)torchHeld=false;
        if(key==GLFW_KEY_R||key==GLFW_KEY_Q)actionHeld=false;
        if(key==GLFW_KEY_T){rest.waitKey(false);waitHeld=false;}
        if(key==GLFW_KEY_G||key==GLFW_KEY_C)survival.release();
        if(key==GLFW_KEY_V)releaseRadio();
        if(key==GLFW_KEY_E)useHeld=false;
        return super.keyReleased(key,scan,mods);
    }
    String document;
    FieldBook.Reading measurement;
    boolean bHeld,slotHeld;
    java.time.LocalDate startDate=java.time.LocalDate.now();
    double seconds;
    java.time.LocalDateTime gameTime(){return startDate.atTime(3,16).plusSeconds((long)seconds);}
    long day(){return gameTime().toLocalDate().toEpochDay()-startDate.toEpochDay()+1;}
    com.mojang.blaze3d.platform.Window minecraftWindow(){return minecraft.getWindow();}
    void board(boolean on){
        if(on&&!inventory.containsKey(scene.boardId)){notice("Полевой планшет лежит на столе в спальне");return;}
        if(on){
            scene.hand.inspect=scene.hand.placing=false;
            duties.page=Math.min(duties.page,pages()-1);
            displayPage(0);
        }
        String activeId=on?scene.boardId:scene.hand.id();
        if(inventory.containsKey(activeId))select(new ArrayList<>(inventory.keySet()).indexOf(activeId));
        scene.tablet.visible(on);measurement=null;
    }
    int pages(){return DutyBook.PAGES+scene.field.pageCount();}
    void displayPage(int direction){
        List<String> lines;
        if(duties.page<DutyBook.PAGES){
            int now=stationMinute();
            var data=sheet(Dispatch.period(now%1440)).data();
            boolean tank=scene.field.readings().stream().anyMatch(e->
                e.time().toLocalDate().equals(gameTime().toLocalDate())&&e.reading().channel().equals("gen36_075"));
            lines=duties.lines(shift,dispatch,now,tank,inventory.containsKey(scene.boardId),
                new boolean[]{Double.isFinite(data[0]),Double.isFinite(data[1]),Double.isFinite(data[2])});
            if(duties.page==2){
                lines=new ArrayList<>(lines);
                var h=scene.heating.plant;
                lines.add("Котёл • "+Heating.MODES[h.mode]+" • "+Math.round(h.water)+" °C");
                lines.add("Котёл у бака • норма 65 °C");
            }
            shownMinute=now;shownRevision=dispatch.revision;shownCount=scene.field.count();
        }else{
            scene.field.selectPage(duties.page-DutyBook.PAGES);
            lines=scene.field.lines();
        }
        scene.tablet.page(lines,duties.page+1,direction);
    }
    void turnPage(int direction){
        if(scene.tablet.writing())return;
        int next=duties.page+Integer.signum(direction);
        if(next<0||next>=pages()||direction==0)return;
        duties.page=next;
        displayPage(direction);
    }
    void writeReading(){
        if(measurement==null||scene.tablet.writing())return;
        var field=scene.field;
        int previous=duties.page;
        var snapshot=field.reading(measurement.id());
        if(snapshot==null)return;
        if(!field.record(snapshot,gameTime())){notice("Этот замер уже записан за текущую минуту");return;}
        duties.page=DutyBook.PAGES+field.pageNumber()-1;
        if(previous!=duties.page)scene.tablet.page(List.of(),duties.page+1,0);
        scene.tablet.write(field.lines());save();
    }
    void hint(GuiGraphics g,Matrix4f proj,Matrix4f view){
        if(measurement==null||scene.tablet.writing())return;
        Vec3 point=measurement.position();
        var v=new Matrix4f(proj).mul(view).transform(new org.joml.Vector4f(point.toVector3f(),1));
        if(v.w<=0)return;
        String text=measurement.label()+"   "+measurement.text();
        String action="ЛКМ    Добавить запись?";
        int w=Math.max(font.width(text),font.width(action))/2+9;
        int a=Math.max(w+2,Math.min(width-w-2,(int)((v.x/v.w+1)*width*.5)));
        int b=Math.max(36,Math.min(height-26,(int)((1-v.y/v.w)*height*.5)));
        g.fill(a-w,b-34,a+w,b-6,0xe90e1b23);
        g.fill(a-w,b-34,a-w+2,b-6,Engine.GOLD);
        g.drawCenteredString(font,text,a,b-30,0xffe6eef1);
        g.drawCenteredString(font,action,a,b-18,Engine.GOLD);
    }
    public boolean charTyped(char c,int mods){
        if(active&&scene.pc.active()){scene.pc.character(c);return true;}
        return super.charTyped(c,mods);
    }
    public boolean mouseReleased(double a,double b,int button){
        if(active&&scene.pc.active()){scene.pc.click(button,false);return true;}
        return super.mouseReleased(a,b,button);
    }
    public boolean keyPressed(int key,int scan,int mods){
        if(active&&survival.body.dead()){
            if(key==GLFW_KEY_ENTER)minecraft.setScreen(new Expedition(null,true));
            else if(key==GLFW_KEY_ESCAPE)menu();
            return true;
        }
        if(active&&scene.radio.sending()){
            if(key==GLFW_KEY_ESCAPE){scene.radio.cancel();radioClick(false);notice("Передача отменена");}
            return true;
        }
        if(audioPage){
            if(key==GLFW_KEY_ESCAPE){closeAudio();return true;}
            return super.keyPressed(key,scan,mods);
        }
        if(paused&&key==GLFW_KEY_M){audioPage=true;rebuildWidgets();return true;}
        if(active&&scene.strip!=null&&!paused){
            if(key==GLFW_KEY_ESCAPE||key==GLFW_KEY_Q)scene.strip.back();
            if(key==GLFW_KEY_LEFT||key==GLFW_KEY_RIGHT)scene.strip.step(key==GLFW_KEY_LEFT?-1:1);
            return true;
        }
        if(active&&scene.pc.active()){
            if(key==GLFW_KEY_ESCAPE)scene.pc.leave(this);
            else scene.pc.key(key,true,mods);
            return true;
        }
        if(active&&!paused&&rest.active()){
            if(key==GLFW_KEY_T&&!waitHeld){waitHeld=true;rest.waitKey(true);}
            if(key==GLFW_KEY_ESCAPE||key==GLFW_KEY_SPACE||key==GLFW_KEY_E&&!useHeld)rest.leave();
            return true;
        }
        if(active&&!paused&&scene.paper.active()){
            if(key==GLFW_KEY_ESCAPE||key==GLFW_KEY_Q||key==GLFW_KEY_R||key==GLFW_KEY_E)scene.paper.hide();
            if(key==GLFW_KEY_RIGHT||key==GLFW_KEY_PAGE_DOWN)scene.paper.scroll(-1);
            if(key==GLFW_KEY_LEFT||key==GLFW_KEY_PAGE_UP)scene.paper.scroll(1);
            return true;
        }
        if(active&&!paused&&key>=GLFW_KEY_1&&key<=GLFW_KEY_6){
            if(!slotHeld){slotHeld=true;slot(key-GLFW_KEY_1);}return true;
        }
        if(key==GLFW_KEY_F5){
            if(active&&reload==null)reload=read();
            else if(!active&&!fault.isEmpty()){if(scene!=null)scene.close();scene=null;fault="";loading=read();}
            return true;
        }
        if(active&&!paused&&(key==GLFW_KEY_TAB||key==GLFW_KEY_I)){
            if(!bagHeld){bagHeld=true;bag=!bag;capture(!bag);select(selected);}
            return true;
        }
        if(bag){
            if(key==GLFW_KEY_ESCAPE){bag=false;capture(true);}
            if(key==GLFW_KEY_UP)select(selected-1);
            if(key==GLFW_KEY_DOWN)select(selected+1);
            if(key==GLFW_KEY_ENTER)choose();
            return true;
        }
        if(active&&!paused&&key==GLFW_KEY_ESCAPE&&(scene.hand.placing||scene.hand.inspect)){
            scene.hand.placing=scene.hand.inspect=false;return true;
        }
        if(key==GLFW_KEY_ESCAPE){
            if(!active||!fault.isEmpty()){menu();return true;}
            paused=!paused;capture(!paused);if(paused)save();return true;
        }
        if(!active){if(key==GLFW_KEY_SPACE||key==GLFW_KEY_ENTER)skip=true;return true;}
        if(paused){
            if(key==GLFW_KEY_LEFT||key==GLFW_KEY_RIGHT){
                duties.speed=Math.floorMod(duties.speed+(key==GLFW_KEY_LEFT?-1:1),DutyBook.SPEEDS.length);
                save();
            }
            if(key==GLFW_KEY_ENTER)menu();
            return true;
        }
        if(key==GLFW_KEY_V&&!scene.hand.placing&&!scene.hand.inspect&&!scene.tablet.drawing()&&!flight){
            pushRadio();return true;
        }
        if(day()==1&&receiver()&&shift.choosing()&&!scene.tablet.drawing()){
            if(key==GLFW_KEY_LEFT||key==GLFW_KEY_RIGHT){shift.select(key==GLFW_KEY_LEFT?-1:1);return true;}
            if(key==GLFW_KEY_ENTER){duties.radio=true;shift.answer();save();return true;}
        }
        if(!scene.hand.placing&&instrument()>=0&&(key==GLFW_KEY_E||key==GLFW_KEY_R)){
            if(key==GLFW_KEY_E&&!useHeld){useHeld=true;instrumentUse(1,false);}
            if(key==GLFW_KEY_R&&!actionHeld){actionHeld=true;instrumentUse(1,true);}
            return true;
        }
        if(key==GLFW_KEY_B){
            if(!bHeld){bHeld=true;board(!scene.tablet.visible());}
            return true;
        }
        if(!scene.hand.placing&&(key==GLFW_KEY_E||key==GLFW_KEY_R||key==GLFW_KEY_P)){
            if(document!=null&&!document.equals("board")&&!document.equals("desktop")&&key!=GLFW_KEY_P){
                board(false);scene.paper.open(document,scene.readingPart);return true;
            }
            if(scene.machinery.diesel.power()&&scene.pc.near&&grounded&&!flight&&(key==GLFW_KEY_P||target==null||target.fixture==null)){scene.pc.enter(this);return true;}
        }
        if(scene.tablet.visible()){
            if(key==GLFW_KEY_LEFT||key==GLFW_KEY_PAGE_UP){turnPage(-1);return true;}
            if(key==GLFW_KEY_RIGHT||key==GLFW_KEY_PAGE_DOWN){turnPage(1);return true;}
            if(key==GLFW_KEY_Q){board(false);return true;}
            if(key==GLFW_KEY_R)return true;
            if(key==GLFW_KEY_F)board(false);
        }
        if(key==GLFW_KEY_SPACE&&!flight&&!jumpHeld){jumpHeld=true;jump();}
        if(key==GLFW_KEY_F&&!torchHeld){
            torchHeld=true;
            flashlight();
        }
        var hand=scene.hand;
        if((key==GLFW_KEY_R||key==GLFW_KEY_Q)&&!actionHeld&&hand.held!=null){
            actionHeld=true;
            if(key==GLFW_KEY_Q){hand.equip("");save();}
            else{hand.placing=!hand.placing;hand.inspect=false;hand.preview=null;}
        }
        if(hand.placing&&key==GLFW_KEY_E){
            if(!useHeld){useHeld=true;action();}
            return true;
        }
        if((key==GLFW_KEY_G||key==GLFW_KEY_C)&&!survival.hint(this).isEmpty()){
            survival.consume(this,key==GLFW_KEY_C);return true;
        }
        if(key==GLFW_KEY_F6)toggleFlight();
        if(key==GLFW_KEY_F7)markers=!markers;
        if(key==GLFW_KEY_F8)scene.debug=!scene.debug;
        if(key==GLFW_KEY_F9){if(flight)toggleFlight();spawn();}
        if(key==GLFW_KEY_E&&!useHeld){useHeld=true;use();}
        return true;
    }
    public boolean mouseClicked(double a,double b,int button){
        if(survival.body.dead()||active&&scene.radio.sending())return true;
        if(audioPage)return super.mouseClicked(a,b,button);
        if(active&&scene.strip!=null){
            if(button==1)scene.strip.back();
            if(button==0)scene.strip.click(this);
            return true;
        }
        if(!active||paused||rest.active())return true;
        if(scene.paper.active()){if(button==1)scene.paper.hide();else scene.paper.scroll(-1);return true;}
        if(scene.pc.active()){
            var w=minecraftWindow();glfwGetCursorPos(win(),mx,my);
            scene.pc.pointer(mx[0]/w.getScreenWidth(),my[0]/w.getScreenHeight());
            scene.pc.click(button,true);return true;
        }
        if(button==0&&!bag&&!scene.hand.placing&&!scene.hand.inspect&&!scene.tablet.visible()&&scene.radiator>=0){
            heatControl(0);return true;
        }
        if(button==0&&!bag&&!scene.hand.placing&&!scene.tablet.visible()&&
            (target instanceof Machinery.Pump||target instanceof Machinery.Drive d&&!d.recorder())){
            use();return true;
        }
        if(!bag&&!scene.hand.placing&&instrument()>=0&&button==0&&!scene.tablet.visible()&&scene.hand.held==null){
            instrumentUse(1,false);return true;
        }
        if(!bag&&scene.tablet.visible()&&button==0){writeReading();return true;}
        if(bag){
            int index=hotbar.hit(this,a,b);
            if(button==0&&index>=0){select(index);choose();}
        }else if(button==0){if(!scene.hand.placing&&heldDocument()!=null)scene.paper.open(heldDocument());else action();}
        else if(button==1){
            if(scene.hand.placing||scene.hand.inspect)scene.hand.placing=scene.hand.inspect=false;
            else use();
        }
        return true;
    }
    int key(int k){return glfwGetKey(win(),k)==GLFW_PRESS?1:0;}
    void advanceWorld(double dt){
        scene.advance(dt);
        scene.water.tick(this,dt);
        scene.paper.update(dt);
        for(var g:scene.groups)if(g.fixture!=null&&g.fixture.release>0&&(g.fixture.release-=dt)<=0)g.open=false;
        for(var g:scene.groups)if(g.rocker==null&&g.progress!=(g.open?1:0)){
            double t=Math.min(1,Math.max(0,g.progress+(g.open?1:-1)*dt/.55));
            if(!flight&&(g.fixture==null||g.fixture.action.equals("hinge")||g.fixture.action.equals("slide"))&&g.blocked(x,z,t,feet,feet+body()))g.open=!g.open;else g.progress=t;
        }
    }
    void update(double dt){
        if(!minecraft.isWindowActive()){
            scene.radio.cancel();vHeld=false;
            rest.waitKey(false);
            if(scene.pc.active()){scene.pc.leave(this);scene.pc.progress=0;}
            if(scene.strip!=null){scene.strip.close();scene.strip=null;}
            paused=true;capture(false);return;
        }
        double speed=DutyBook.SPEEDS[duties.speed],elapsed=dt*speed;
        seconds+=elapsed;
        scene.time(gameTime().toLocalTime().toSecondOfDay()+seconds%1);
        scene.weather.update(scene.field,seconds,elapsed,day(),dt);
        scene.machinery.update(seconds,dt,scene.weather,speed);
        survival.advance(this,elapsed,false);
        if(survival.body.dead()){
            try{if(Files.exists(safe()))Files.move(safe(),file,StandardCopyOption.REPLACE_EXISTING);}
            catch(IOException e){e.printStackTrace();}
            return;
        }
        survival.effects(this,dt);
        if(scene.heating.plant.inspected&&!duties.heat){
            duties.heat=true;shownMinute=-1;
            notice("Отопление проверено • батарея горячая");
            save();
        }
        dispatchTick(dt);
        if(scene.machinery.diesel.alarm!=null){
            notice(scene.machinery.diesel.alarm);
            scene.machinery.diesel.alarm=null;
            save();
        }
        if(!scene.machinery.diesel.power()&&scene.pc.active())scene.pc.leave(this);
        if(scene.pc.active()){
            scene.tablet.update(dt,0,0,0);advanceWorld(dt);scene.pc.tick(this,dt);
            if(System.nanoTime()-saved>10_000_000_000L)save();
            return;
        }
        capture(true);
        double ox=mx[0],oy=my[0];glfwGetCursorPos(win(),mx,my);
        if(scene.strip!=null){
            advanceWorld(dt);scene.strip.tick(this,dt);
            if(System.nanoTime()-saved>10_000_000_000L)save();
            return;
        }
        double sensitivity=.0006+.004*minecraft.options.sensitivity().get();
        if(scene.hand.inspect&&scene.hand.held.binocular())sensitivity/=4;
        if(rest.active()){
            advanceWorld(dt);rest.update(this,dt,(mx[0]-ox)*sensitivity,(my[0]-oy)*sensitivity);return;
        }
        double oldYaw=yaw,oldPitch=pitch,oldX=x,oldZ=z;
        yaw+=(mx[0]-ox)*sensitivity;pitch=Math.max(-1.51,Math.min(1.51,pitch-(my[0]-oy)*sensitivity));
        double f=key(GLFW_KEY_W)-key(GLFW_KEY_S),r=key(GLFW_KEY_D)-key(GLFW_KEY_A);
        double step=dt*(flight?1:survival.body.pace())*(!flight&&crouch>.05?1.18:key(GLFW_KEY_LEFT_SHIFT)>0?4.1:2.55)/Math.max(1,Math.hypot(f,r));
        double nx=x+(Math.sin(yaw)*f+Math.cos(yaw)*r)*step,nz=z+(-Math.cos(yaw)*f+Math.sin(yaw)*r)*step;
        if(flight){
            x=nx;z=nz;heightEye+=dt*3*(key(GLFW_KEY_SPACE)-key(GLFW_KEY_LEFT_CONTROL));
        }else{
            move(nx,z);move(x,nz);
            physics(dt,key(GLFW_KEY_LEFT_CONTROL)+key(GLFW_KEY_RIGHT_CONTROL)>0);
        }
        advanceWorld(dt);
        var dir=new Vec3(Math.sin(yaw)*Math.cos(pitch),Math.sin(pitch),-Math.cos(yaw)*Math.cos(pitch));
        Vec3 eye=new Vec3(x,heightEye,z);
        double walked=grounded&&!flight?Math.hypot(x-oldX,z-oldZ):0;
        windAudio.walking(walked,snowUnderfoot,crouch>.5);
        scene.hand.update(dt,yaw-oldYaw,pitch-oldPitch,walked);
        target=scene.aim(eye,dir,scene.hand.placing?3.5:mode==Difficulty.EASY?3:mode==Difficulty.NORMAL?2:1.55);
        if(scene.hand.inspect&&scene.hand.held.ruler()){
            scene.aim(eye,dir,40);
            scene.aimed=null;target=null;
        }
        scene.hand.project(x,feet,z,feet+body());
        document=scene.hand.placing||scene.hand.inspect?null:scene.document(eye,dir);
        scene.pc.proximity(eye,dir,scene);
        if(scene.machinery.diesel.power()&&scene.pc.center!=null&&eye.distanceToSqr(scene.pc.center)<36){scene.pc.boot(file);scene.pc.sync(this);}
        if("board".equals(document)||"desktop".equals(document))document=null;
        scene.tablet.update(dt,yaw-oldYaw,pitch-oldPitch,grounded&&!flight?Math.hypot(x-oldX,z-oldZ):0);
        measurement=scene.tablet.visible()?scene.field.aim(eye,dir,scene.distance,scene::opened):null;
        control=findSwitch(eye,dir);
        String nextZone="";
        for(var m:scene.markers){
            Vec3 delta=m.world().subtract(eye);
            if(!flight&&m.type().equals("trigger")&&delta.horizontalDistance()<m.number("radius",1.5f)){
                nextZone=m.name();
                if(!zone.equals(nextZone))notice(m.get("message",m.name()));
            }
        }
        zone=nextZone;
        if(receiver()&&Radio.ID.equals(scene.hand.id()))duties.radio=true;
        if(scene.tablet.visible()&&!scene.tablet.turning()&&duties.page<DutyBook.PAGES&&
            (shownMinute!=stationMinute()||shownRevision!=dispatch.revision||shownCount!=scene.field.count()))
            displayPage(0);
        if(!scene.tablet.drawing()&&!scene.paper.drawing()){
            if(day()==1){
                if(!scene.radio.sending())firstShift(dt);
                if(shift.busy()&&!receiver())voice.play("");
                else survival.voice(this,dt);
            }
            else voice.laterDay(this,dt);
        }
        if(System.nanoTime()-saved>10_000_000_000L)save();
    }
    int stationMinute(){return 196+(int)(seconds/60);}
    Dispatch.Sheet sheet(int period){
        var date=gameTime().toLocalDate();
        int slot=((int)day()-1)*3+period;
        double[] data=new double[5];Arrays.fill(data,Double.NaN);
        int[] stamps={-1,-1,-1,-1,-1};
        int latest=-1;
        for(var e:scene.field.readings()){
            int time=e.time().toLocalTime().toSecondOfDay()/60;
            if(!e.time().toLocalDate().equals(date)||Dispatch.period(time)!=period)continue;
            int index=switch(e.reading().channel()){
                case "obs_079","airC" -> 0;
                case "obs_039" -> 1;
                case "obs_032","windSpeed" -> 2;
                case "obs_046" -> 3;
                case "obs_025","windFrom" -> 4;
                default -> -1;
            };
            if(index<0||time<stamps[index])continue;
            stamps[index]=time;
            data[index]=Double.parseDouble(e.reading().number());
            latest=Math.max(latest,time);
        }
        return new Dispatch.Sheet(slot,latest,stamps[1],data);
    }
    void dispatchTick(double dt){
        int pending=dispatch.pending;
        String note=dispatch.tick(stationMinute(),dt,scene.weather.blowing>.78f);
        if(note!=null){
            if(pending>=0&&pending<3&&dispatch.accepted(pending))
                shift.receipt(pending,dispatch.get(pending,"summary"),dispatch.transport.equals("Рация"));
            notice(note);
            if(!rest.active())save();
        }
    }
    private void firstShift(double dt){
        if(shift.complete())return;
        boolean inside=x>.17&&x<28.4&&z>.1&&z<19.32&&heightEye<5&&!flight;
        boolean plant=inside&&x<9.5&&z>12.66&&scene.machinery.diesel.power();
        if(plant&&(target instanceof Machinery.Drive||target instanceof Machinery.Pump||
                Math.hypot(x-3.04,z-14.8)<2.4||Math.hypot(x-3.04,z-17.57)<2.4))shift.inspect();
        if(!receiver())return;
        var time=gameTime().toLocalTime();
        int period=Dispatch.period(time.toSecondOfDay()/60);
        boolean waiting=dispatch.pending==2;
        var state=new DayOne.State(inside,scene.machinery.diesel.power(),scene.weather.speed>=8,period,time.getHour()>=22&&!waiting);
        if(shift.tick(dt,state))minecraft.getSoundManager().play(
            StationAudio.object(
                net.minecraft.sounds.SoundEvents.IRON_TRAPDOOR_CLOSE,.69f,.67f));
    }
    CompletableFuture<Intro> opening;
    Intro movie;
    private void endMovie(){
        voice.play("");
        windAudio.endRide();
        if(movie!=null)movie.close();
        movie=null;opening=null;
    }
    private void waitScreen(GuiGraphics g){
        g.fill(0,0,width,height,0xff04070a);
        g.drawCenteredString(font,"С Е В Е Р Н А Я   /   1 2",width/2,height/2,0xff9dacb4);
    }
    public void render(GuiGraphics g,int ax,int ay,float partial){
        long now=System.nanoTime();double dt=Math.min(.04,(now-prev)*1e-9);prev=now;
        if(!fault.isEmpty()){windAudio.close();g.fill(0,0,width,height,0xff111722);g.drawCenteredString(font,fault+"  /  F5 или Esc",width/2,height/2,Engine.GOLD);return;}
        if(!active){
            if(skip&&opening!=null)endMovie();
            if(opening!=null)try{
                if(!opening.isDone()){waitScreen(g);return;}
                if(movie==null)movie=opening.join();
                windAudio.ride(dt,movie.exteriorMix(),!voice.current.isEmpty());
                if(movie.play(this,g)) {
                    if(movie.road!=null||scene!=null||!loading.isDone())return;
                }else endMovie();
            }catch(RuntimeException e){e.printStackTrace();endMovie();}
            if(scene==null&&loading.isDone())try{
                scene=loading.join();if(mode==null){restore();}else spawn();
                scene.weather.update(scene.field,seconds,0,day());scene.machinery.update(seconds,0,scene.weather);scene.time(gameTime().toLocalTime().toSecondOfDay());scene.prepare();
            }catch(Exception e){fault="Ошибка загрузки станции или освещения";e.printStackTrace();return;}
            if(opening!=null)return;
            if(scene==null){waitScreen(g);return;}
            active=true;save();capture(true);
        }
        refresh();
        if(!paused&&!bag&&!survival.body.dead())update(dt);
        if(survival.body.dead()){
            windAudio.close();voice.play("");
            g.fill(0,0,width,height,0xff04070a);
            g.drawCenteredString(font,"Андрей погиб от переохлаждения",width/2,height/2-14,0xffdae4ec);
            g.drawCenteredString(font,"Enter   Загрузить сохранение     Esc   В меню",width/2,height/2+14,Engine.GOLD);
            return;
        }
        if(!paused&&!bag){
            boolean call=receiver()&&(day()==1?shift.busy()&&!shift.cue().equals("D01_06_A_001"):AndreyVoice.call(voice.current));
            boolean speaking=call&&(day()!=1||shift.cue().contains("_A_")||shift.cue().startsWith("="));
            scene.radio.step(dt,speaking);
            boolean raise=call||scene.radio.sending();
            windAudio.radioTraffic(raise);
            scene.radioLift=Math.max(0,Math.min(1,scene.radioLift+(raise?1:-1)*dt*3.6));
        }
        windAudio.station(this,dt);
        g.fill(0,0,width,height,0xff071322);g.flush();
        Matrix4f view=new Matrix4f();
        if(!flight&&!scene.pc.active()&&!rest.active())survival.view(view);
        view.rotateX((float)-pitch).rotateY((float)yaw).translate((float)-x,(float)-heightEye,(float)-z);
        rest.camera(this,view);
        boolean binocular=scene.hand.inspect&&scene.hand.held.binocular();
        float fov=(float)Math.toRadians(minecraft.options.fov().get());
        if(binocular)fov=(float)(2*Math.atan(Math.tan(fov*.5)/4));
        fov=scene.pc.camera(view,fov,(float)width/height);
        boolean outside=x<0||x>28.5||z<0||z>19.5;
        float far=outside?scene.weather.visibility+5:scene.weather.visibility+36;
        Matrix4f proj=new Matrix4f().perspective(fov,(float)width/height,.025f,far);
        scene.draw(view,proj,minecraft.options.gamma().get());
        if(scene.pc.active()){
            g.drawCenteredString(font,"Esc    Встать",width/2,height-15,0xffcee0ea);
            return;
        }
        if(!paused&&scene.strip!=null){scene.strip.draw(this,g);return;}
        if(!paused&&rest.active()){rest.overlay(this,g);return;}
        if(!paused&&scene.paper.drawing()){
            g.drawCenteredString(font,"Колесо   Листать     Esc   Убрать",width/2,height-18,0xffeee6d4);return;
        }
        if(!paused)hotbar.draw(this,g);
        if(bag){
            String name=inventory.isEmpty()?"Инвентарь пуст":new ArrayList<>(inventory.values()).get(selected);
            g.drawCenteredString(font,name,width/2,height-51,Engine.GOLD);
            return;
        }
        if(binocular){
            int r=(int)Math.min(height*.44,width*.31),gap=r/2;
            for(int y=0;y<height;y++){
                int dy=y-height/2;
                int dx=(int)Math.sqrt(Math.max(0,r*r-dy*dy));
                int mid=width/2;
                g.fill(0,y,mid-gap-dx,y+1,0xff04070a);
                g.fill(mid+gap+dx,y,width,y+1,0xff04070a);
                if(dx<gap)g.fill(mid-gap+dx,y,mid+gap-dx,y+1,0xff04070a);
            }
            g.drawCenteredString(font,"4×",width/2,height/2+14,Engine.GOLD);
        }
        if(!paused){
            int a=width/2,b=height/2;
            g.fill(a-1,b-1,a+2,b+2,0x9905090d);
            g.fill(a,b,a+1,b+1,scene.aimed!=null?Engine.GOLD:0xfff0f3f5);
            if(System.nanoTime()>=until&&reload==null)g.drawString(font,"Tab  Инвентарь    B  Планшет"+(crouch>.5?"     •     Присед":"")+(scene.tablet.visible()?"    Колесо   Лист "+(duties.page+1)+" / "+pages():scene.torch?"     •     F   Свет":""),9,40,0xffa9bbc6);
        }
        if(paused){
            g.fill(0,0,width,height,0xbb080f18);
            if(audioPage){
                g.drawCenteredString(font,"Звук",width/2,height/2-90,Engine.GOLD);
                super.render(g,ax,ay,partial);return;
            }
            g.drawCenteredString(font,"M   /   Настройки звука",width/2,height/2+60,0xffdce7ed);
            g.drawCenteredString(font,"С Е В Е Р Н А Я   /   1 2",width/2,height/2-30,Engine.GOLD);
            g.drawCenteredString(font,"Esc   /   Продолжить",width/2,height/2,0xffffffff);
            g.drawCenteredString(font,"Enter   /   Сохранить и выйти в меню",width/2,height/2+20,0xffdce7ed);
            g.drawCenteredString(font,"←   Время ×"+DutyBook.SPEEDS[duties.speed]+"   →",width/2,height/2+40,Engine.GOLD);
            g.drawCenteredString(font,survival.body.state(),width/2,height/2-54,0xffadc8da);
        }else if(!survival.hint(this).isEmpty()){
            g.drawCenteredString(font,survival.hint(this),width/2,height-65,Engine.GOLD);
            if(scene.aimed!=null)g.drawCenteredString(font,"E   Взять",width/2,height-53,0xffeee6d4);
        }else if(scene.radiator>=0&&!scene.hand.inspect&&!scene.hand.placing){
            var h=scene.heating.plant;
            String action=scene.radiator==Heating.BOILER?"Электрокотёл • E / колесо":"E   Проверить   •   Колесо   Вентиль";
            if(scene.radiator==Heating.BOILER)
                g.drawCenteredString(font,"Норма 65 °C   •   "+h.diagnosis(Heating.BOILER,scene.machinery.diesel.power()),width/2,height-77,0xffdce7ed);
            g.drawCenteredString(font,action,width/2,height-65,Engine.GOLD);
            g.drawCenteredString(font,h.reading(scene.radiator),width/2,height-53,0xffe6edf2);
        }else if(scene.hand.placing){
            g.drawCenteredString(font,scene.hand.valid?"ЛКМ   Поставить     Колесо   Поворот     ПКМ   Отмена":"Найдите свободное место     ПКМ   Отмена",width/2,height-54,scene.hand.valid?0xff84e6bb:0xffffb192);
        }else if(instrument()>=0){
            instrumentHint(g);
        }else if(document!=null){
            String hint="E / R    Читать"+(scene.aimed!=null?"     ПКМ   Взять":"");
            int half=font.width(hint)/2+9;
            g.fill(width/2-half,height-61,width/2+half,height-40,0xd0101721);
            g.drawCenteredString(font,hint,width/2,height-54,Engine.GOLD);
        }else if(scene.machinery.diesel.power()&&scene.pc.near&&grounded&&!flight&&(target==null||target.fixture==null)){
            g.drawCenteredString(font,"E    Сесть за Полюс-90",width/2,height-54,Engine.GOLD);
        }else if(scene.aimed!=null){
            String hint="E   /   Взять   ·   "+scene.aimed.name();
            int half=font.width(hint)/2+9;
            g.fill(width/2-half,height-61,width/2+half,height-40,0xd0101721);
            g.drawCenteredString(font,hint,width/2,height-54,Engine.GOLD);
        }else if(control!=null){
            String action=scene.off.contains(control.get("group","main"))?"Включить":"Выключить";
            String hint="E   /   "+action+" свет · "+control.name();
            int half=font.width(hint)/2+9;
            g.fill(width/2-half,height-61,width/2+half,height-40,0xd0101721);
            g.drawCenteredString(font,hint,width/2,height-54,Engine.GOLD);
        }else if(target instanceof Machinery.Pump){
            var diesel=scene.machinery.diesel;
            g.drawCenteredString(font,"E   "+(diesel.transfer?"Остановить насос":"Наполнить бак")+"   Резерв "+(int)diesel.reserve+" л",width/2,height-65,Engine.GOLD);
            g.drawCenteredString(font,diesel.status(),width/2,height-53,0xffe6edf2);
        }else if(target instanceof Machinery.Drive d){
            g.drawCenteredString(font,scene.machinery.diesel.hint(d.number,d.name),width/2,height-65,Engine.GOLD);
            g.drawCenteredString(font,scene.machinery.diesel.status(),width/2,height-53,0xffe6edf2);
        }else if(target!=null&&target.fixture!=null){
            g.drawCenteredString(font,"E   /   "+target.fixture.hint(),width/2,height-54,Engine.GOLD);
        }else if(target!=null&&mode!=Difficulty.HARD){
            g.fill(width/2-60,height-61,width/2+60,height-40,0xca101721);
            g.drawCenteredString(font,target.open?"E   /   Закрыть":"E   /   Открыть",width/2,height-54,Engine.GOLD);
        }
        if(!paused&&scene.tablet.visible())hint(g,proj,view);
        if(!paused&&!scene.tablet.drawing()&&scene.hand.held!=null&&!scene.hand.placing){
            var h=scene.hand;
            String action="ЛКМ   "+(heldDocument()!=null?"Читать":h.held.action());
            if(h.inspect){
                action=h.held.binocular()?"ЛКМ   Назад":"Колесо   Вращать    ЛКМ   Назад";
                if(h.held.ruler()||h.held.clock()){
                    String reading=h.held.clock()?gameTime().toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")):
                        Double.isNaN(scene.distance)?"Вне диапазона":String.format(Locale.ROOT,"%.2f м",scene.distance);
                    g.drawCenteredString(font,reading,width/2,height/2-26,Engine.GOLD);
                }
            }
            String title=h.held.item.name();
            if(h.held.radio()){
                title=scene.radio.status();
                if(scene.radio.tuned())title+=dispatch.connected?"   •   Диспетчер":"   •   Нет связи";
                if(scene.radio.on)action+="   Колесо   Канал    V   Удерживать";
            }
            String line=action+"    R   Поставить    Q   Убрать";
            int w=Math.min(width-12,Math.max(font.width(line),font.width(title))+14);
            g.fill(6,6,w+6,34,0xc4101921);
            g.drawString(font,font.plainSubstrByWidth(title,w-10),12,11,Engine.GOLD);
            g.drawString(font,font.plainSubstrByWidth(line,w-10),12,23,0xffdeeaed);
        }
        overlay(g,proj,view);
        if(!paused&&!bag&&!flight&&!rest.bed())survival.overlay(this,g);
        if(!paused&&!scene.radio.sending()&&day()==1&&!shift.busy()&&!survival.caption().isEmpty())
            Subtitles.draw(g,survival.caption(),width,height-76);
        if(!paused&&!bag&&scene.radio.sending()){
            String tx=scene.radio.ready()?(outgoing==null?"Отпустите V • ответить":"Отпустите V • передать сводку"):"Удерживайте V…";
            g.drawCenteredString(font,tx+"    Esc   Отмена",width/2,height-88,Engine.GOLD);
        }else if(!paused&&!bag&&day()==1&&!receiver()&&!scene.tablet.drawing()&&(!shift.has("arrival")||shift.busy())){
            g.drawCenteredString(font,"Для связи с Виктором включите рацию на канале 01",width/2,height-88,Engine.GOLD);
        }else if(!paused&&day()==1&&receiver()&&!scene.tablet.drawing()&&shift.busy()){
            int bottom=height-(scene.radioLift>0?96:76);
            if(shift.choosing())Subtitles.prompt(g,shift.prompt(),width,bottom);
            else Subtitles.draw(g,shift.text(),width,bottom);
        }else if(!paused&&day()>1&&!voice.current.isEmpty()){
            Subtitles.draw(g,"Андрей  ·  "+AndreyVoice.lines.get(voice.current).text(),width,height-76);
        }
    }
}

