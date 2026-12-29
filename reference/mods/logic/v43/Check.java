import java.nio.file.Path;
class Check {
    static void test(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args) throws Exception {
        var zones=new Station43.Sectors(Path.of("terrain.tsv"));
        var first=zones.move(-236,-240);
        test(first.size()>0&&first.size()<25&&zones.move(-236,-240).isEmpty());
        var a=first.getFirst().id();
        test(zones.move(-60,-240).stream().noneMatch(c->c.id().equals(a)));
        test(zones.move(-48,-240).stream().anyMatch(c->c.id().equals(a)&&c.after()==Station43.Detail.FAR));
        test(zones.move(44,-240).stream().anyMatch(c->c.id().equals(a)&&c.after()==Station43.Detail.OFF));
        test(zones.move(20,-240).stream().noneMatch(c->c.id().equals(a)));
        var d=new Station43.Day();
        test(!d.entered(false)&&d.entered(true));d.radio(420);
        test(!d.read("wind",420,2));test(!d.read("gen_v_read",420,0));
        for(String id:new String[]{"gen_v_read","fuel_volume_read","anim_4b4c2f1299094b"})test(d.read(id,430,1));
        d.radio(435);test(!d.canAdvanceTo(720));
        int i=0;
        for(int t:new int[]{480,810,1110}){
            test(!d.read("wind",t,Double.NaN));
            for(String id:new String[]{"wind_direction","wind","therm_0","obs_039"})test(d.read(id,t,10));
            d.radio(t);test(d.reports().size()==++i);
            if(i==1)test(d.knock(true)&&!d.knock(true)&&d.mentionKnock().isPresent()&&d.mentionKnock().isEmpty());
            if(i==2)test(d.silhouette(false,31).isEmpty()&&d.silhouette(true,31).isPresent()&&d.silhouette(true,31).isEmpty());
        }
        test(d.stage()==Station43.Stage.DONE);
        System.out.println("V43 OK");
    }
}
