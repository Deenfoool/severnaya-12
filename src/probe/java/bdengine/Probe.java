package bdengine;

import net.minecraft.client.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.client.event.ScreenEvent;
import org.joml.Matrix4f;
import java.io.*;
import static org.lwjgl.opengl.GL11C.*;

@Mod.EventBusSubscriber(modid="bdengine",value=Dist.CLIENT)
public class Probe {
    static boolean done;
    @SubscribeEvent public static void played(net.minecraftforge.client.event.sound.PlaySoundSourceEvent e){
        System.out.println("Playing "+e.getSound().getLocation());
    }
    @SubscribeEvent public static void run(ScreenEvent.Render.Post e){
        Minecraft mc=Minecraft.getInstance();
        if(done||!(e.getScreen() instanceof Engine.Home)||mc.getOverlay()!=null)return;
        var home=(Engine.Home)e.getScreen();
        if(home.loading!=null)return;
        done=true;
        var gui=e.getGuiGraphics();
        gui.flush();
        try{
            if(home.film==null)throw new IOException("Menu failed");
            var viewport=mc.getMainRenderTarget();
            viewport.resize(1200,700,false);viewport.bindWrite(true);
            home.init(mc,600,350);home.fade=1;
            var savedProjection=new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrix());
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,600,350,0,1000,21000),com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
            for(var route:MenuFilm.Route.values()){
                home.travel(route);
                var cam=MenuFilm.class.getDeclaredMethod("sample",MenuFilm.Route.class,double.class);
                cam.setAccessible(true);
                var position=MenuFilm.class.getDeclaredField("pose");position.setAccessible(true);
                for(double s=0;s<home.film.length(route);s+=.01){
                    cam.invoke(home.film,route,s);
                    var p=(double[])position.get(home.film);
                    var hits=0;
                    for(var block:home.film.clip.road.building.parts){
                        var b=block.box();
                        if(b.contains(p[0],p[1],p[2]))hits++;
                    }
                    if(hits>0){System.out.println("CAMERA HIT "+route+" "+s+" "+java.util.Arrays.toString(p));break;}
                }
                double end=home.film.length(route);
                for(double u:new double[]{0,.25,.5,.65,.8,.94,1}){
                    if(route==MenuFilm.Route.HOME&&u!=1 || route==MenuFilm.Route.CONTINUE&&u==1)continue;
                    home.position=u*end;home.last=0;home.render(gui,-1,-1,0);gui.flush();
                    try(var img=Screenshot.takeScreenshot(mc.getMainRenderTarget())){img.writeToFile(new File("menu-"+route+"-"+Math.round(u*100)+".png"));}
                }
                home.onClose();home.position=0;home.render(gui,-1,-1,0);gui.flush();
                if(home.route!=MenuFilm.Route.HOME||home.children().size()!=4)throw new IOException("menu return");
            }
            System.out.println("MENU OK GL "+glGetError());
            com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(savedProjection,com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
            home.removed();
        }catch(Exception ex){ex.printStackTrace();mc.stop();return;}

        var game=new Expedition(net.minecraft.world.Difficulty.NORMAL,false);
        var path=LevelData.path();
        if(!path.toAbsolutePath().getParent().getParent().endsWith("probe"))return;
        try{
            game.init(mc,mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight());
            game.paused=true;game.keyPressed(77,0,0);
            if(!game.audioPage||game.children().size()!=7)throw new IOException("Pause mixer");
            var slider=(net.minecraft.client.gui.components.AbstractSliderButton)game.children().get(1);
            var volume=mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.VOICE);
            double previous=volume.get();
            game.mouseClicked(slider.getX()+slider.getWidth()/2.,slider.getY()+9,0);
            game.mouseReleased(slider.getX()+slider.getWidth()/2.,slider.getY()+9,0);
            if(Math.abs(volume.get()-.5)>.03)throw new IOException("Voice slider");
            volume.set(previous);game.keyPressed(256,0,0);game.paused=false;
            var clip=game.opening.join();
            for(String name:java.util.List.of("van_outside","van_inside","snow_step_a","snow_step_b","radio_static","radio_off")){
                var key=Expedition.click(name).getLocation();
                if(mc.getSoundManager().getSoundEvent(key)==null)throw new IOException("Missing recording "+name);
            }
            for(int frame:new int[]{0,160,470,910,1160,1280,1325,1375}){
                clip.frame=frame;
                double outside=clip.exteriorMix();
                if((frame==0||frame==1375)&&outside<.9||frame==470&&outside>.1)throw new IOException("Van perspective "+frame);
                game.windAudio.ride(.04,outside,false);
                clip.play(game,e.getGuiGraphics());e.getGuiGraphics().flush();
                String expected=switch(frame){case 470->"INTRO_A_001";case 910->"INTRO_A_002";case 1325->"INTRO_A_003";default->"";};
                if(!expected.isEmpty()&&(!expected.equals(game.voice.current)||!mc.getSoundManager().isActive(game.voice.sound)))
                    throw new IOException("Intro voice at frame "+frame);
                try(var img=Screenshot.takeScreenshot(mc.getMainRenderTarget())){img.writeToFile(new File("intro"+frame+".png"));}
            }
            clip.frame=1388;clip.play(game,e.getGuiGraphics());e.getGuiGraphics().flush();
            var scene=game.scene=game.loading.join();game.active=true;game.spawn();
            if(scene.paint.models.containsKey("custom:s12_42_ground0")){
                int[] vertices={0};
                scene.snow.emit((point,n,u,v)->{
                    if(!Double.isFinite(point.y)||!(n.y>0))throw new AssertionError("Snow vertex");
                    vertices[0]++;
                });
                if(vertices[0]==0)throw new IOException("Missing relief");
                for(int x=-236;x<=264;x+=2)for(int z=-240;z<=260;z+=2)
                    if(!Double.isFinite(scene.snow.height(x,z)))throw new IOException("Missing snow "+x+" "+z);
            }
            PlantTest.main(new String[0]);
            HeatingTest.main(new String[0]);
            ConditionTest.main(new String[0]);
            for(var wheel:scene.heating.wheels)if(wheel==null||wheel.parts.size()<2)
                throw new IOException("Missing heating control");
            DispatchTest.main(new String[0]);
            RadioTest.main(new String[0]);
            var voices=mc.getSoundManager();
            for(String cue:AndreyVoice.lines.keySet()){
                var key=Expedition.click("andrey."+cue.toLowerCase(java.util.Locale.ROOT)).getLocation();
                if(voices.getSoundEvent(key)==null)throw new IOException("Missing voice "+cue);
            }
            for(String cue:java.util.List.of("INTRO_A_001","D01_01_A_002","D02_01_A_001","D03_01_A_001")){
                game.voice.play(cue);
                if(!voices.isActive(game.voice.sound))throw new IOException("Inactive voice "+cue);
            }
            game.voice.play("");
            System.out.println("Andrey voice OK "+AndreyVoice.lines.size());
            DayOneTest.main(new String[0]);
            DutyTest.main(new String[0]);
            WeatherTest.main(new String[0]);
            RecorderTest.main(new String[0]);
            if(scene.machinery.drives.stream().filter(Machinery.Drive::recorder).count()!=6)throw new IOException("Recorder drives");
            if(!scene.library.containsKey(Radio.ID))throw new IOException("Missing VHF on observation desk");
            if(scene.machinery.drives.stream().filter(d->d.glass).count()!=2)throw new IOException("Recorder panes");
            if(scene.machinery.drives.stream().filter(d->!d.recorder()&&d.interactive()).count()!=25)
                throw new IOException("Generator controls");
            if(scene.groups.stream().noneMatch(g->g instanceof Machinery.Pump))throw new IOException("Fuel transfer");
            var weather=scene.weather;
            var config=new java.util.Properties();
            config.setProperty("weather","0 0 -31 1 0 0 0 0 0");weather.restore(config);
            weather.update(scene.field,0,0,1);
            scene.machinery.update(0,0,weather);scene.prepare();scene.off.clear();
            int plantMeters=0;
            for(var drive:scene.machinery.drives){
                if(drive.recorder())continue;
                if(drive.parts.isEmpty())throw new IOException("Empty generator mesh "+drive.channel);
                double expected=scene.machinery.diesel.reading(drive.number);
                if(!Double.isFinite(expected))continue;
                var sample=scene.field.reading(drive.channel);
                if(sample==null||Math.abs(sample.value()-expected)>1e-5)
                    throw new IOException("Generator reading "+drive.channel);
                plantMeters++;
            }
            if(plantMeters!=18)throw new IOException("Generator meters "+plantMeters);
            if(!game.inventory.containsKey(Radio.ID)||scene.items.values().stream().anyMatch(i->i.id().equals(Radio.ID)))throw new IOException("arrival radio");
            var torch=scene.library.values().stream().filter(Carry.Model::flashlight).findFirst().orElseThrow();
            scene.hand.equip(torch.item.id());scene.hand.update(1,0,0,0);scene.torch=true;scene.radioLift=1;
            eye=2.49f;shot(scene,"radio-call",10.05,3.12,Math.PI/2,-.08);
            if(!scene.torch||scene.hand.held!=torch)throw new IOException("radio interrupted torch");
            scene.radioLift=0;scene.hand.equip("");
            scene.time(36630);
            eye=3.057f;shot(scene,"radio-clock",20.64,2.25,0,0);
            eye=3.428f;shot(scene,"shift-clock",9.665,8.15,Math.PI,0);
            eye=2.882f;shot(scene,"hall-clock",18.333,8.65,0,0);
            eye=1.647f;shot(scene,"bed-clock",24.775,17,Math.PI,0);
            eye=2.49f;
            clip.frame=1430;clip.play(game,e.getGuiGraphics());e.getGuiGraphics().flush();
            clip.frame=1450;if(clip.play(game,e.getGuiGraphics()))throw new Exception("intro handoff");
            game.windAudio.endRide();
            System.out.println("Intro OK");
            String oldLang=mc.getLanguageManager().getSelected();
            mc.getLanguageManager().setSelected("en_us");
            eye=2.49f;shot(scene,"panel-en",10.05,3.12,Math.PI/2,-.08);
            mc.getLanguageManager().setSelected(oldLang);
            System.out.println("TEST screen "+scene.pc.center+" "+scene.pc.normal+" seat "+scene.pc.seat);
            eye=2.49f;
            shot(scene,"panel-hall",10.05,3.12,Math.PI/2,-.08);
            double first=scene.field.reading("obs_039").value();
            for(int i=1;i<=5400;i++){
                game.seconds=i/30.;weather.update(scene.field,game.seconds,1./30,1);
                scene.machinery.update(game.seconds,1./30,weather);
                if(i==3000){
                    System.out.println("SNOW "+weather.snow+" pos "+game.x+" "+game.z+" yaw "+game.yaw);
                    shot(scene,"storm",game.x,game.z,game.yaw,0);
                }
            }
            for(var g:scene.groups)if(g.motion!=null){
                if(!g.motion.isFinite()||g.mesh==null)throw new Exception("drive mesh");
                for(var part:g.parts){
                    var center=part.box().getCenter().toVector3f();
                    if(g.model().transformPosition(new org.joml.Vector3f(center)).distance(center)>4)throw new Exception("drive pivot "+center);
                }
            }
            double second=scene.field.reading("obs_039").value();
            if(Math.abs(first-second)<1 || scene.field.reading("obs_032").value()!=scene.field.reading("wind_needle").value())throw new Exception("weather");
            System.out.println("WEATHER "+first+" -> "+second+" drives="+scene.groups.stream().filter(g->g.motion!=null).count());
            shot(scene,"panel-weather",10.05,3.12,Math.PI/2,-.08);
            shot(scene,"synoptic",8.62,6.382,-Math.PI/2,.055);
            var board=scene.library.get(scene.boardId);
            System.out.println("TEST board "+board.bounds);
            shot(scene,"bedroom",25.85,16.58,Math.PI,-.7);
            var from=new net.minecraft.world.phys.Vec3(25.85,2.50,16.58);
            scene.aim(from,board.bounds.getCenter().subtract(from).normalize(),2);
            if(scene.aimed==null||!scene.aimed.id().equals(scene.boardId))throw new Exception("No board target");
            game.use();game.keyPressed(66,0,0);game.keyReleased(66,0,0);
            if(!scene.tablet.visible())throw new Exception("B");
            var t=scene.tablet;
            t.update(.5,0,0,0);
            var at=new net.minecraft.world.phys.Vec3(10.2,2.49,3.53);
            var ray=scene.field.reading("obs_039").position().subtract(at).normalize();
            scene.aim(at,ray,2.25);
            var m=game.measurement=scene.field.aim(at,ray,scene.distance,scene::opened);
            System.out.println("RAY "+m+" obstruction "+scene.distance);
            if(m==null)throw new Exception("pressure inaccessible");
            game.mouseClicked(0,0,0);
            if(!scene.field.lines().toString().contains(m.number()))throw new Exception("snapshot "+scene.field.lines());
            System.out.println("TEST reading "+m);
            game.writeReading();
            for(int i=0;i<84;i++){
                t.update(.02,0,0,0);
                if(i==10||i==31||i==53)shot(scene,"hand-"+i,10.2,3.53,Math.PI/2,-.12);
            }
            shot(scene,"writing",10.2,3.53,Math.PI/2,-.12);
            for(int i=0;i<200;i++){
                t.update(.02,0,0,0);
                if(i==52)shot(scene,"hand-last",10.2,3.53,Math.PI/2,-.12);
            }
            if(t.writing())throw new Exception("writing did not finish");
            game.writeReading();
            if(scene.field.count()!=1)throw new Exception("duplicate");
            shot(scene,"written",10.2,3.53,Math.PI/2,-.12);
            game.board(false);t.update(.5,0,0,0);
            game.x=8.7;game.z=2.47;game.yaw=0;game.heightEye=2.49;
            var pc=scene.pc;
            pc.proximity(new net.minecraft.world.phys.Vec3(game.x,eye,game.z),new net.minecraft.world.phys.Vec3(0,0,-1),scene);
            System.out.println("TEST near "+pc.near);pc.enter(game);
            if(!pc.seated)throw new Exception("seat unavailable");
            for(int i=0;i<60;i++)pc.tick(game,.02);
            for(int i=0;i<40;i++){Thread.sleep(200);shot(scene,"os",game.x,game.z,0,0);if(pc.ready&&i>8)break;}
            System.out.println("web ready "+pc.ready+" "+pc.tw+"x"+pc.th+" "+pc.failed+" matrix "+pc.panel);
            if(pc.ready){
                var buf=java.nio.ByteBuffer.allocateDirect(4000000);Thread.sleep(500);int len=Polus.frame(buf,30);
                if(len>0){byte[] data=new byte[len];buf.get(data);java.nio.file.Files.write(java.nio.file.Path.of("actual.png"),data);}
            }
            pc.pointer(.5,.5);System.out.println("TEST pointer "+pc.mx+" "+pc.my);
            var loc=pc.panel.transformProject(new org.joml.Vector3f(150f/800-.5f,.5f-582f/600,0));
            pc.pointer((loc.x+1)*.5,(1-loc.y)*.5);pc.click(0,true);pc.click(0,false);
            System.out.println("web click "+pc.mx+" "+pc.my);
            Thread.sleep(800);shot(scene,"osclick",game.x,game.z,0,0);
            Polus.send("","window.s12Open('board')");
            Thread.sleep(700);shot(scene,"osreport",game.x,game.z,0,0);
            var input=pc.panel.transformProject(new org.joml.Vector3f(.09f,.5f-173f/600,0));
            pc.pointer((input.x+1)*.5,(1-input.y)*.5);pc.click(0,true);pc.click(0,false);
            pc.character('7');pc.character('8');pc.key(259,true,0);pc.key(259,false,0);
            Thread.sleep(700);shot(scene,"osinput",game.x,game.z,0,0);
            pc.leave(game);
            for(int i=0;i<60;i++)pc.tick(game,.02);
            game.capture(false);
            System.out.println("TEST return "+pc.active()+" "+game.x+" "+game.z);
            game.board(true);
            for(String code:new String[]{"obs_025","obs_032","obs_046","wind","radio_a_read","radio_v_read","obs_079"}){
                var value=scene.field.reading(code);
                if(value!=null)scene.field.record(value,game.gameTime());
            }
            game.seconds+=86400;weather.update(scene.field,game.seconds,1,game.day());scene.field.record(m,game.gameTime());
            game.board(true);
            t.update(.5,0,0,0);
            if(scene.field.pageCount()<2)throw new Exception("pages");
            game.turnPage(-1);t.update(.15,0,0,0);
            shot(scene,"flipping",10.2,3.53,Math.PI/2,-.12);
            t.update(.4,0,0,0);shot(scene,"records",10.2,3.53,Math.PI/2,-.12);
            game.save();
            var resumed=new Expedition(null,true);
            resumed.init(mc,game.width,game.height);
            resumed.scene=resumed.loading.join();resumed.restore();
            resumed.scene.weather.update(resumed.scene.field,resumed.seconds,0,resumed.day());
            if(!resumed.scene.field.lines().toString().contains(m.number()))throw new Exception("historic value");
            if(!resumed.scene.field.reading("obs_032").equals(scene.field.reading("obs_032")))throw new Exception("weather restore");
            System.out.println("RESTORE "+resumed.scene.field.lines()+" inventory "+resumed.inventory.containsKey(scene.boardId));
            if(resumed.scene.field.count()!=scene.field.count()||!resumed.scene.tablet.visible())throw new Exception("book restore");
            resumed.scene.close();
            var oldDrawer=scene.groups.stream().filter(g->g.fixture!=null&&g.fixture.action.equals("slide")).reduce((a,b)->b).orElseThrow();
            oldDrawer.open=true;oldDrawer.progress=1;
            game.reload=Expedition.read();game.reload.join();game.refresh();
            if(game.scene.field.count()!=scene.field.count()||!game.scene.tablet.visible()||game.scene==scene)throw new Exception("reload");
            if(!game.scene.field.reading("obs_032").equals(scene.field.reading("obs_032")))throw new Exception("weather reload");
            if(game.scene.groups.stream().noneMatch(g->g.id.equals(oldDrawer.id)&&g.progress==1))throw new IOException("drawer reload");
            System.out.println("F5 journal OK");
            living(game,gui);
            System.out.println("CHECK GL "+glGetError());
            game.scene.close();
        }catch(Exception ex){ex.printStackTrace();}
        mc.stop();
    }
    static void living(Expedition game,net.minecraft.client.gui.GuiGraphics gui)throws Exception{
        var scene=game.scene;
        game.board(false);scene.tablet.update(1,0,0,0);scene.hand.equip("");
        var counts=new java.util.TreeMap<String,Integer>();
        for(var g:scene.groups)if(g.fixture!=null&&g.fixture.action.equals("tap")){
            var center=g.fixture.anchor.pos();
            var eyeAt=center.add(0,.35,center.z>10?-1:1);
            var active=scene.aim(eyeAt,center.subtract(eyeAt).normalize(),2.25);
            if(active!=g)throw new IOException("aim tap "+g.id);
            System.out.println("TAP "+g.id+" from "+eyeAt+" hit="+(active==null?"none":active.id));
        }
        var chair=new net.minecraft.world.phys.Vec3(25.03,2.48,16.01);
        var aim=scene.aim(chair,new net.minecraft.world.phys.Vec3(26.05,1.43,16.56).subtract(chair).normalize(),2.25);
        if(aim==null||aim.fixture==null||!aim.fixture.action.equals("seat"))throw new IOException("aim chair");
        var keys=new java.util.HashSet<String>();
        System.out.println("CHAIR "+(aim==null?"none":aim.id));
        for(var g:scene.groups)if(g.fixture!=null){
            if(!keys.add(g.stateKey()))throw new IOException("duplicate "+g.id);
            counts.merge(g.fixture.action,1,Integer::sum);
            if(g.parts.isEmpty())System.out.println("EMPTY "+g.id);
            if(!g.fixture.stationary){
                var test=new org.joml.Vector3f(1,2,3);
                var p=g.fixture.model(1).transformPosition(test);
                var q=g.local(new net.minecraft.world.phys.Vec3(p.x,p.y,p.z),1);
                if(q.distanceTo(new net.minecraft.world.phys.Vec3(1,2,3))>.002)throw new IOException("inverse "+g.id);
            }
        }
        System.out.println("LIVING "+counts+" papers "+new java.util.HashSet<>(scene.papers.values()).size());
        var drawer=scene.groups.stream().filter(g->g.fixture!=null&&g.fixture.action.equals("slide")).findFirst().orElseThrow();
        drawer.fixture.use(game);game.advanceWorld(1);if(drawer.progress!=1)throw new IOException("drawer");
        var seat=scene.groups.stream().filter(g->g.fixture!=null&&g.fixture.action.equals("seat")).findFirst().orElseThrow();
        game.flight=false;seat.fixture.use(game);game.rest.update(game,.8,0,0);
        if(!game.rest.active())throw new IOException("seat");
        var bed=scene.groups.stream().filter(g->g.fixture!=null&&g.fixture.action.equals("bed")).findFirst().orElseThrow();
        game.seconds=18*3600+53*60;
        game.rest.leave();game.rest.update(game,1,0,0);
        bed.fixture.use(game);if(game.rest.active())throw new IOException("early sleep");
        seat.fixture.use(game);game.rest.update(game,1,0,0);
        game.keyPressed(84,0,0);game.rest.update(game,.5,0,0);game.keyReleased(84,0,0);
        if(game.gameTime().getMinute()!=9)throw new IOException("cancel wait");
        game.keyPressed(84,0,0);game.rest.update(game,1.3,0,0);game.keyReleased(84,0,0);
        if(!game.gameTime().toLocalTime().equals(java.time.LocalTime.of(22,10)))throw new IOException("wait");
        game.rest.leave();game.rest.update(game,1,0,0);
        bed.fixture.use(game);game.rest.update(game,1.52,0,0);
        var v=new Matrix4f();game.rest.camera(game,v);
        scene.draw(v,new Matrix4f().perspective(1.22f,12f/7,.025f,500),.5);
        snapshot("sleep");
        game.rest.update(game,1.4,0,0);game.rest.update(game,2.1,0,0);
        if(game.day()!=2||game.gameTime().getHour()!=7||game.rest.active())throw new IOException("sleep "+game.gameTime());
        System.out.println("SLEEP "+game.gameTime());
        var tap=scene.groups.stream().filter(g->g.fixture!=null&&g.fixture.link.equals("water_shower")).findFirst().orElseThrow();
        tap.fixture.use(game);game.advanceWorld(.61);game.advanceWorld(.1);
        eye=2.24f;shot(scene,"shower",4.25,2.75,0,-.17);
        var flush=scene.groups.stream().filter(g->g.fixture!=null&&g.fixture.action.equals("flush")).findFirst().orElseThrow();
        flush.fixture.use(game);game.advanceWorld(.25);
        if(!scene.water.flushes.containsKey(flush.fixture.link)||!scene.water.startFlush("second")||scene.water.startFlush("second"))throw new IOException("flush");
        eye=2.33f;shot(scene,"bath",2.6,1.86,0,-.53);
        game.advanceWorld(3.2);if(!scene.water.flushes.isEmpty()||flush.open)throw new IOException("reset");
        eye=2.08f;shot(scene,"letter",25.53,17.05,Math.PI,-1.1);
        game.document="letter";game.keyPressed(69,0,0);game.keyReleased(69,0,0);game.advanceWorld(.4);
        if(!scene.paper.active())throw new IOException("paper");
        shot(scene,"held-paper",25.53,16.28,Math.PI,-.4);
        game.keyPressed(256,0,0);game.advanceWorld(.4);
        for(var item:scene.library.values())if(game.inventory.size()<6)game.inventory.put(item.item.id(),item.item.name());
        game.slot(1);game.slot(2);if(game.selected!=2)throw new IOException("swap");
        game.init(Minecraft.getInstance(),600,350);game.paused=false;
        com.mojang.blaze3d.systems.RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0,600,350,0,1000,21000),com.mojang.blaze3d.vertex.VertexSorting.ORTHOGRAPHIC_Z);
        game.hotbar.draw(game,gui);gui.flush();snapshot("slots");
        if(game.inventory.size()!=6)throw new IOException("slots");
        game.keyPressed(49,0,0);game.keyReleased(49,0,0);
        if(game.selected!=0)throw new IOException("selection");
        game.hotbar.close();
        System.out.println("LIVING OK "+game.inventory.size());
    }
    static void snapshot(String name)throws IOException{
        try(var img=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){img.writeToFile(new File(name+".png"));}
    }
    static float eye;
    static void shot(Scene scene,String name,double x,double z,double yaw,double pitch)throws Exception{
        var mc=Minecraft.getInstance();
        var target=mc.getMainRenderTarget();
        if(target.width!=1200||target.height!=700)target.resize(1200,700,false);
        target.bindWrite(true);
        glClearColor(.87f,.94f,1,1);glClear(GL_COLOR_BUFFER_BIT);
        var view=new Matrix4f().rotateX((float)-pitch).rotateY((float)yaw).translate((float)-x,-eye,(float)-z);
        var proj=new Matrix4f().perspective(scene.pc.camera(view,1.222f,(float)target.width/target.height),(float)target.width/target.height,.025f,500);
        scene.draw(view,proj,.5);
        if(name.endsWith("hall")){
            glFinish();long start=System.nanoTime();
            for(int k=0;k<12;k++)scene.draw(view,proj,.5);
            glFinish();System.out.println("Hall ms "+(System.nanoTime()-start)/12000000.);
        }
        try(var img=Screenshot.takeScreenshot(target)){img.writeToFile(new File(name+".png"));}
    }
}

