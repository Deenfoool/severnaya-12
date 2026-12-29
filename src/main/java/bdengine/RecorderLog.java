package bdengine;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Properties;

/** Paired one-minute samples, in tenths of hPa and degrees Celsius. */
final class RecorderLog {
    static final int DAY=1440, LIMIT=30*DAY;
    static final int[] LOW={985,-40},HIGH={1030,-10};
    static final String[] TITLE={"Барограф","Термограф"},UNIT={"гПа","°C"};
    private final short[][] data=new short[2][LIMIT];
    private static final short GAP=Short.MIN_VALUE;
    final boolean[] open=new boolean[2],lifted=new boolean[2];
    int first=-1,last=-1,revision;
    double minute;
    final double[] live=new double[2];
    double get(int channel,int t){
        if(t<first||t>last||t<0)return Double.NaN;
        short value=data[channel][t%LIMIT];
        return value==GAP?Double.NaN:value*.1;
    }
    static double scale(int i,double value){
        return Math.max(0,Math.min(1,(value-LOW[i])/(HIGH[i]-LOW[i])));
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
            data[i][t%LIMIT]=lifted[i]?GAP:(short)Math.round(10*live[i]);
        }
        last=t;revision++;
    }
    void save(Properties p){
        if(first<0)return;
        ByteBuffer b=ByteBuffer.allocate(9+4*(last-first+1));
        b.putInt(first).putInt(last);
        b.put((byte)((open[0]?1:0)|(open[1]?2:0)|(lifted[0]?4:0)|(lifted[1]?8:0)));
        for(int t=first;t<=last;t++)for(short[] row:data)b.putShort(row[t%LIMIT]);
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
                lifted[i]=(flags&(4<<i))!=0;
            }
            for(int t=first;t<=last;t++)for(short[] row:data)row[t%LIMIT]=b.getShort();
            revision++;
        }catch(IllegalArgumentException ignored){ /* Keep a damaged tape from blocking a save. */ }
    }
}
