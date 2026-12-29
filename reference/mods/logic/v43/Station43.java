import java.nio.file.*;
import java.util.*;

public final class Station43 {
    public enum Detail { OFF, FAR, NEAR }
    public record Bounds(UUID id, double x0,double z0,double x1,double z1) {
        double distance(double x,double z) {
            return Math.hypot(Math.max(0, Math.max(x0-x,x-x1)), Math.max(0, Math.max(z0-z,z-z1)));
        }
    }
    public record Change(UUID id, Detail before, Detail after) {}
    public static final class Sectors {
        private final List<Bounds> bounds = new ArrayList<>();
        private final Map<UUID,Detail> state = new HashMap<>();
        public Sectors(Path path) throws java.io.IOException {
            for (String line : Files.readAllLines(path).stream().skip(1).toList()) {
                String[] a=line.split("\t");
                var id=UUID.fromString(a[1]);
                if(state.put(id,Detail.OFF)!=null) throw new IllegalArgumentException("duplicate sector");
                bounds.add(new Bounds(id,Double.parseDouble(a[2]),Double.parseDouble(a[3]),Double.parseDouble(a[4]),Double.parseDouble(a[5])));
            }
            if(bounds.size()!=25) throw new IllegalArgumentException("V43 expects 25 sectors");
        }
        public List<Change> move(double x,double z) {
            if(!Double.isFinite(x)||!Double.isFinite(z)) throw new IllegalArgumentException();
            var updates=new ArrayList<Change>();
            for(var b:bounds) {
                var old=state.get(b.id());
                double d=b.distance(x,z);
                Detail next= d<=(old==Detail.NEAR?85:65)?Detail.NEAR:
                    d<=(old==Detail.OFF?145:175)?Detail.FAR:Detail.OFF;
                if(old!=next){ state.put(b.id(),next);updates.add(new Change(b.id(),old,next)); }
            }
            return List.copyOf(updates);
        }
    }
    public enum Stage { APPROACH, INSIDE, UTILITIES, WEATHER, DONE }
    public record Entry(String id, int minute, double value) {}
    public record Report(int slot, int minute, List<Entry> readings) {}
    public static final class Day {
        private Stage stage=Stage.APPROACH;
        private final Map<String,Entry> readings=new LinkedHashMap<>();
        private final List<Report> reports=new ArrayList<>();
        private static final Set<String> plant=Set.of("gen_v_read","anim_4b4c2f1299094b","fuel_volume_read");
        private static final Set<String> weather=Set.of("therm_0","obs_039","wind","wind_direction");
        private boolean knock,knockReported,shadow;
        private int last=-1;
        public Stage stage(){return stage;}
        public List<Report> reports(){return List.copyOf(reports);}
        private static int slot(int minute){return minute<720?0:minute<1080?1:2;}
        private void clock(int minute) {
            if(minute<0||!canAdvanceTo(minute)) throw new IllegalArgumentException("day 1 time");
            last=minute;
        }
        public boolean entered(boolean inside) {
            if(!inside||stage!=Stage.APPROACH)return false;
            stage=Stage.INSIDE;return true;
        }
        public boolean read(String id,int minute,double value) {
            clock(minute);
            if(!Double.isFinite(value))return false;
            if(stage==Stage.UTILITIES&&plant.contains(id)) {
                if(value<=0)return false;
            } else if(stage==Stage.WEATHER&&weather.contains(id)&&reports.size()==slot(minute)) {
                if(id.equals("wind")&&value<0 || id.equals("obs_039")&&value<=0 ||
                    id.equals("wind_direction")&&(value<0||value>360))return false;
            } else return false;
            readings.put(id,new Entry(id,minute,value));return true;
        }
        public String radio(int minute) {
            clock(minute);
            return switch(stage) {
                case APPROACH -> "D01_01_V_001";
                case INSIDE -> {stage=Stage.UTILITIES;yield "D01_02_V_005";}
                case UTILITIES -> {
                    if(!readings.containsKey("gen_v_read"))yield "D01_03_V_003";
                    if(!readings.containsKey("anim_4b4c2f1299094b"))yield "D01_03_V_005";
                    if(!readings.keySet().containsAll(plant))yield "D01_03_V_001";
                    readings.clear();stage=Stage.WEATHER;yield "D01_04_V_001";
                }
                case WEATHER -> {
                    if(slot(minute)!=reports.size()||!readings.keySet().containsAll(weather))
                        yield minute>=1080?"D01_07_V_001":"D01_04_V_001";
                    reports.add(new Report(slot(minute),minute,List.copyOf(readings.values())));
                    readings.clear();
                    if(reports.size()==3){stage=Stage.DONE;yield "D01_07_V_002";}
                    yield "D01_04_V_005";
                }
                case DONE -> "D01_07_V_003";
            };
        }
        public boolean canAdvanceTo(int minute){
            return minute>=last&&minute<1440&&slot(minute)<=reports.size();
        }
        public boolean knock(boolean indoors) {
            if(knock||!indoors||stage!=Stage.WEATHER||reports.isEmpty())return false;
            knock=true;return true;
        }
        public Optional<String> mentionKnock(){
            if(!knock||knockReported||stage!=Stage.WEATHER)return Optional.empty();
            knockReported=true;return Optional.of("D01_06_V_001");
        }
        public Optional<String> silhouette(boolean outdoors, double distance){
            if(!shadow&&reports.size()==2&&outdoors&&distance>=14&&distance<=55){
                shadow=true;return Optional.of("watch_0");
            }
            return Optional.empty();
        }
    }
}
