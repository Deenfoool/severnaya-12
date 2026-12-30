package bdengine;

import java.util.List;
import java.util.Locale;
import java.util.Properties;
import static bdengine.Machinery.box;

final class Radio {
    static final String ID="station.portable.vhf";
    boolean on=true;
    // Local animation state is deliberately never restored from a save.
    private double held=-1;
    double press,dial;
    int keyIndex,dialIndex;
    boolean tuned(){return on&&channel==0;}
    boolean sending(){return held>=0;}
    boolean ready(){return held>=.32;}
    void push(){if(tuned()&&!sending())held=0;}
    void cancel(){held=-1;}
    boolean release(){
        boolean send=tuned()&&ready();
        cancel();
        return send;
    }
    void step(double dt,boolean speaking){
        if(sending())held+=dt;
        double target=on&&(sending()||speaking)?1:0;
        press+=Math.copySign(Math.min(Math.abs(target-press),dt*8),target-press);
        double delta=channel-dial;
        delta-=16*Math.rint(delta/16);
        dial+=delta*(1-Math.exp(-dt*22));
    }
    int channel;
    void save(Properties p){
        p.setProperty("vhf.on",Boolean.toString(on));
        p.setProperty("vhf.channel",Integer.toString(channel));
    }
    void load(Properties p){
        on=Boolean.parseBoolean(p.getProperty("vhf.on","true"));
        channel=Math.floorMod(Integer.parseInt(p.getProperty("vhf.channel","0")),16);
        dial=channel;cancel();press=0;
    }
    String status(){
        return on?String.format(Locale.ROOT,"Канал %02d   %.3f МГц",channel+1,151.0+.025*channel):"Рация выключена";
    }
    static void install(Scene scene){
        var group=new Scene.Group();
        double[] m=BdeReader.IDENTITY;
        box(group,m,"black_concrete",0,.086,0,.082,.171,.048);
        box(group,m,"gray_concrete",0,.105,-.023,.074,.118,.008);
        box(group,m,"green_terracotta",0,.029,0,.084,.056,.05);
        box(group,m,"black_concrete",0,.057,0,.086,.005,.052);
        box(group,m,"iron_block",-.025,.178,0,.017,.015,.017);
        box(group,m,"black_concrete",-.025,.241,0,.009,.122,.009);
        box(group,m,"black_concrete",-.025,.332,0,.005,.067,.005);
        for(double x:new double[]{.003,.027})box(group,m,"black_concrete",x,.181,0,.019,.023,.019);
        box(group,m,"gray_concrete",-.041,.109,0,.006,.052,.026);
        for(int i=0;i<5;i++)box(group,m,"black_concrete",0,.011+i*.008,-.025,.07,.002,.002);
        for(int i=0;i<3;i++)box(group,m,"black_concrete",.016+i*.006,.072,-.028,.003,.006,.003);
        for(double x:new double[]{-.032,.032})for(double y:new double[]{.066,.158})
            box(group,m,"iron_block",x,y,-.028,.004,.004,.002);
        for(int i=0;i<8;i++)box(group,m,"black_concrete",0,.087+.008*i,-.028,.058,.004,.004);

        box(group,m,"red_concrete",-.024,.155,-.028,.007,.006,.003);
        box(group,m,"iron_block",.01,.155,-.028,.035,.006,.003);
        box(group,m,"gray_concrete",0,.114,.029,.023,.095,.013);
        scene.radio.keyIndex=group.parts.size();
        box(group,m,"orange_terracotta",-.045,.109,0,.007,.044,.021);
        scene.radio.dialIndex=group.parts.size();
        box(group,m,"orange_concrete",.027,.193,-.005,.003,.002,.009);
        var item=new Scene.Item(ID,"Переносная рация",0,0,List.of());
        var model=new Carry.Model(item);
        group.parts.forEach(model::add);
        scene.library.put(ID,model);
    }
}
