package bdengine;

import java.util.Properties;

final class RadioTest {
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    public static void main(String[] args){
        var r=new Radio();
        check(r.tuned(),"arrival");
        r.push();r.step(.12,false);
        check(!r.release()&&!r.sending(),"short tap");
        r.step(.2,false);check(r.press==0,"spring return");
        r.push();r.step(.2,false);r.push();r.step(.2,false);
        check(r.ready()&&r.press==1&&r.release()&&!r.release(),"one report per hold");
        r.push();r.step(.5,false);r.cancel();
        check(!r.release(),"escape");
        r.on=false;r.push();r.step(.5,true);
        check(!r.sending()&&r.press==0,"power");
        r.on=true;r.channel=15;r.push();r.step(.3,false);
        check(!r.sending()&&Math.abs(r.dial+1)<.01,"channel wrap");
        r.channel=0;r.step(.3,true);
        check(r.press==1&&!r.release(),"scripted reply never submits");
        r.push();r.step(.5,false);
        var p=new Properties();r.save(p);r.load(p);
        check(!r.sending()&&!r.release()&&r.press==0,"load during transmission");
        r.on=false;r.channel=6;r.save(p);
        var copy=new Radio();copy.load(p);
        check(!copy.on&&copy.channel==6&&copy.dial==6,"saved settings");
        System.out.println("Radio OK");
    }
}
