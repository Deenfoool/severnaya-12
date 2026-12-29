package bdengine;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Properties;

/** Paired one-minute samples, in tenths of hPa and degrees Celsius. */
final class RecorderLog {
    static final int DAY=1440, LIMIT=30*DAY;
    static final int[] PERIOD={720,1440,2880,10080};
    static final String[] PERIOD_LABEL={"12 ч","24 ч","48 ч","7 сут"};
    static final int[][] MIN={{950,980},{-40,0}},MAX={{1050,1020},{0,40}};
    final int[] dial={-1,-1},range={-1,-1},start={-1,-1},period={1,1};
    final boolean[] taken=new boolean[2];
    int low(int i){return MIN[i][Math.max(0,range[i])];}
    int high(int i){return MAX[i][Math.max(0,range[i])];}
    int duration(int i){return PERIOD[period[i]];}
    int end(int i){return Math.min(last,start[i]+duration(i));}
    boolean running(int i){return start[i]>=0&&minute<start[i]+duration(i);}
    boolean ready(int i){return start[i]>=0&&end(i)>=Math.max(first,start[i]);}
    double phase(int i){
        return start[i]<0?0:Math.min(1,Math.max(0,(minute-start[i])/duration(i)));
    }
    void turn(int i,int delta){
        dial[i]=Math.floorMod((dial[i]<0?(delta>0?-1:0):dial[i])+delta,4);
    }
    boolean begin(int i,int button){
        if(dial[i]<0||last<0||taken[i])return false;
        start[i]=last;period[i]=dial[i];range[i]=button;
        data[i][last%LIMIT]=(short)Math.round(10*live[i]);
        revision++;
        return true;
    }
    double trace(int i,int t){
        if(t<start[i]||t>end(i)||start[i]<0)return Double.NaN;
        return get(i,t);
    }
    boolean within(int i,double value){return value>=low(i)&&value<=high(i);}
    static final String[] TITLE={"Барограф","Термограф"},UNIT={"гПа","°C"};
    private final short[][] data=new short[2][LIMIT];
    private static final short GAP=Short.MIN_VALUE;
    final boolean[] open=new boolean[2];
    int first=-1,last=-1,revision;
    double minute;
    final double[] live=new double[2];
    double get(int channel,int t){
        if(t<first||t>last||t<0)return Double.NaN;
        short value=data[channel][t%LIMIT];
        return value==GAP?Double.NaN:value*.1;
    }
    double scale(int i,double value){
        return Math.max(0,Math.min(1,(value-low(i))/(high(i)-low(i))));
    }
    void update(double seconds,double pressure,double temperature){
        minute=seconds/60.;
        int t=(int)minute;
        live[0]=pressure;live[1]=temperature;
        if(t==last)return;
        if(first<0||t<last){first=t;last=t-1;}
        first=Math.max(first,t-LIMIT+1);
        for(int i=0;i<2;i++){
            for(int j=Math.max(first,last+1);j<t;j++)data[i][j%LIMIT]=GAP;
            data[i][t%LIMIT]=taken[i]||start[i]<0||t>start[i]+duration(i)?GAP:(short)Math.round(10*live[i]);
        }
        last=t;revision++;
    }
    void save(Properties p){
        if(first<0)return;
        ByteBuffer b=ByteBuffer.allocate(9+4*(last-first+1));
        b.putInt(first).putInt(last);
        b.put((byte)((open[0]?1:0)|(open[1]?2:0)));
        for(int t=first;t<=last;t++)for(short[] row:data)b.putShort(row[t%LIMIT]);
        for(int i=0;i<2;i++)p.setProperty("recorder.config."+i,dial[i]+" "+range[i]+" "+start[i]+" "+period[i]);
        p.setProperty("recorders.v1",Base64.getEncoder().encodeToString(b.array()));
    }
    void load(Properties p){
        String s=p.getProperty("recorders.v1","");
        if(s.isEmpty()||s.length()>240000)return;
        try{
            ByteBuffer b=ByteBuffer.wrap(Base64.getDecoder().decode(s));
            if(b.remaining()<9)return;
            int start=b.getInt(),end=b.getInt(),flags=b.get();
            if(start<0||end<start||end>=Integer.MAX_VALUE||end-start>=LIMIT||b.remaining()!=4*(end-start+1))return;
            first=start;last=end;
            for(int i=0;i<2;i++){
                open[i]=(flags&(1<<i))!=0;
                String config=p.getProperty("recorder.config."+i);
                if(config==null){
                    dial[i]=period[i]=1;range[i]=i==0?1:0;
                    this.start[i]=Math.max(first,last-DAY);
                }else{
                    String[] a=config.split(" ");
                    if(a.length!=4)continue;
                    int d=Integer.parseInt(a[0]),r=Integer.parseInt(a[1]),t=Integer.parseInt(a[2]),span=Integer.parseInt(a[3]);
                    if(d>=-1&&d<4&&r>=-1&&r<2&&t>=-1&&t<=last&&span>=0&&span<4){
                        dial[i]=d;range[i]=r;this.start[i]=t;period[i]=span;
                    }
                }
            }
            for(int t=first;t<=last;t++)for(short[] row:data)row[t%LIMIT]=b.getShort();
            revision++;
        }catch(IllegalArgumentException ignored){ /* Keep a damaged tape from blocking a save. */ }
    }
}
