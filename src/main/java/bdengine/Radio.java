package bdengine;

import java.util.List;
import java.util.Locale;
import java.util.Properties;
import static bdengine.Machinery.box;

final class Radio {
    static final String ID="station.portable.vhf";
    boolean on;
    int channel;
    void save(Properties p){
        p.setProperty("vhf.on",Boolean.toString(on));
        p.setProperty("vhf.channel",Integer.toString(channel));
    }
    void load(Properties p){
        on=Boolean.parseBoolean(p.getProperty("vhf.on"));
        channel=Math.floorMod(Integer.parseInt(p.getProperty("vhf.channel","0")),16);
    }
    String status(){
        return on?String.format(Locale.ROOT,"Канал %02d   %.3f МГц",channel+1,151.0+.025*channel):"Рация выключена";
    }
    static void install(Scene scene,double[] desk){
        var group=scene.building;
        int first=group.parts.size();
        double[] m=desk.clone();
        var origin=LevelData.transform(desk,.206,.864,-.775);
        m[3]=origin.x;m[7]=origin.y;m[11]=origin.z;
        box(group,m,"black_concrete",0,.086,0,.082,.171,.048);
        box(group,m,"gray_concrete",0,.105,-.023,.074,.118,.008);
        box(group,m,"green_terracotta",0,.029,0,.084,.056,.05);
        box(group,m,"black_concrete",0,.057,0,.086,.005,.052);
        box(group,m,"iron_block",-.025,.178,0,.017,.015,.017);
        box(group,m,"black_concrete",-.025,.241,0,.009,.122,.009);
        box(group,m,"black_concrete",-.025,.332,0,.005,.067,.005);
        for(double x:new double[]{.003,.027})box(group,m,"black_concrete",x,.181,0,.019,.023,.019);
        box(group,m,"orange_concrete",.027,.193,0,.004,.002,.013);
        for(int i=0;i<8;i++)box(group,m,"black_concrete",0,.087+.008*i,-.028,.058,.004,.004);
        box(group,m,"orange_terracotta",-.042,.109,0,.008,.045,.022);
        box(group,m,"red_concrete",-.024,.155,-.028,.007,.006,.003);
        box(group,m,"smooth_sandstone",.01,.155,-.028,.035,.006,.003);
        box(group,m,"gray_concrete",0,.114,.029,.023,.095,.013);
        var item=new Scene.Item(ID,"Переносная рация",0,0,List.of());
        for(int i=first;i<group.parts.size();i++)scene.items.put(group.parts.get(i),item);
    }
}
