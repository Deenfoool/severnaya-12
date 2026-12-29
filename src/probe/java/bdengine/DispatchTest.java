package bdengine;

import java.util.Properties;

final class DispatchTest {
    private static void check(boolean ok,String step){if(!ok)throw new AssertionError(step);}
    private static Dispatch restored(Dispatch d){
        Properties p=new Properties();d.save(p);
        var copy=new Dispatch();copy.load(p);return copy;
    }
    private static Dispatch.Sheet sheet(int slot,int time,double pressure){
        return new Dispatch.Sheet(slot,time,time,new double[]{-25,pressure,8,Double.NaN,Double.NaN});
    }
    public static void main(String[] args){
        var d=new Dispatch();
        var a=sheet(0,300,1010);
        d.tick(300,1,false);
        var invalid=a.data().clone();
        invalid[0]=-24;
        d.submit(a,invalid,false,300);d.submit(a,invalid,false,300);
        check(d.reputation==49&&d.pending<0,"one error penalty");
        invalid[0]=Double.NaN;
        check(d.submit(a,invalid,false,300).contains("Заполните"),"missing input");
        d.tick(300,1,true);
        d.submit(a,a.data(),false,300);
        d.tick(300,15,true);check(!d.accepted(0)&&d.pending==0,"queued");
        d=restored(d);
        d.tick(301,12,false);d.tick(301,3,false);
        check(d.accepted(0)&&d.reputation==51,"delivery");
        d.submit(a,a.data(),true,301);check(d.pending<0&&d.reputation==51,"duplicate");
        d.tick(730,1,false);
        var b=sheet(1,730,995);
        d.submit(b,b.data(),true,730);d.tick(730,3,false);
        check(!d.accepted(1)&&d.status(1).contains("повторный"),"pressure alert");
        d=restored(d);
        d.submit(b,b.data(),true,731);check(d.pending<0,"old sample");
        b=sheet(1,731,994);
        d.submit(b,b.data(),true,731);d.tick(731,3,false);
        check(d.accepted(1)&&d.reputation==53,"verified radio");
        d.tick(1331,1,false);d.tick(1332,1,false);
        check(d.reputation==51,"missed deadline");
        var c=sheet(2,1332,993);
        d.submit(c,c.data(),false,1332);d.tick(1332,4,false);
        check(restored(d).status(2).contains("опоздание")&&d.reputation==51,"late receipt");
        d.tick(1800,1,false);
        check(!d.accepted(3)&&d.reputation==51,"new day");
        System.out.println("Dispatch OK");
    }
}
