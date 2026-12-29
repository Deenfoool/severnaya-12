package bdengine;

import java.util.Properties;

final class PlantTest {
    private static void check(boolean ok,String step){
        if(!ok)throw new AssertionError(step);
    }
    public static void main(String[] args){
        var plant=new Diesel();
        check(plant.power(),"initial supply");
        plant.tick(3600);
        check(Math.abs(plant.litres-237.3)<1e-6,"fuel per hour");
        plant.use(14);check(!plant.power(),"stop");
        plant.use(19);check(!plant.power(),"isolated standby");
        plant.use(56);check(plant.power(),"connect standby");
        plant.use(45);check(!plant.power(),"breaker");
        plant.use(45);
        check(plant.hint(23,"").endsWith("→ закрыта"),"next feed");
        plant.use(23);
        check(plant.hint(23,"").contains("закрыта   E → эконом"),"closed feed");
        check(!plant.power(),"feed closed");
        plant.use(23);plant.use(19);check(plant.power(),"economy restart");
        var save=new Properties();
        plant.save(save);
        var copy=new Diesel();copy.load(save);
        check(copy.power()&&copy.litres==plant.litres&&copy.position(23)==.375,"restore");
        copy.tick(3600);
        check(Math.abs(copy.litres-234.95)<1e-6,"economy");
        copy.tick(3600*200);
        check(copy.litres==0&&!copy.power(),"empty tank");
        copy.use(75);copy.tick(140);
        check(copy.litres==240&&copy.reserve==1920&&!copy.transfer,"refill");
        copy.use(13);copy.use(76);check(!copy.power(),"tank valve");
        copy.use(76);check(!copy.power(),"no automatic restart");
        copy.use(13);check(copy.power(),"restart");
        System.out.println("Diesel OK");
    }
}
