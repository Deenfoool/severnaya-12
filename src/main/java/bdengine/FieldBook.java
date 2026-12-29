package bdengine;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.world.phys.Vec3;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Predicate;

import static bdengine.LevelData.Marker;

final class FieldBook {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String PREFIX = "fieldBook.";
    private static final int PAGE_LINES = 10;
    private static final int LINE_WIDTH = 32;

    record Reading(String id, String channel, String label, String unit, int precision,
                   double value, Vec3 position) {
        String number() {
            return BigDecimal.valueOf(value).setScale(precision, RoundingMode.HALF_UP).toPlainString();
        }

        String text() {
            String abbreviation = displayUnit(unit);
            return number().replace('.', ',') + (abbreviation.equals("°") ? "" : " ") + abbreviation;
        }

        private boolean valid() {
            return !id.isBlank() && !channel.isBlank() && !label.isBlank() && !unit.isBlank()
                && precision >= 0 && precision <= 6 && Double.isFinite(value)
                && Double.isFinite(position.x) && Double.isFinite(position.y) && Double.isFinite(position.z);
        }
    }

    record Entry(Reading reading, LocalDateTime time) {
        String key() {
            return time + "/" + reading.id();
        }
    }

    private record Point(Marker marker, String id, String target, String channel, String unit,
                         int precision, double range, String requiresOpen) {}

    private final Map<String, Marker> actuators = new LinkedHashMap<>();
    private final Map<String, Point> points = new LinkedHashMap<>();
    private final Map<String, Double> live = new LinkedHashMap<>();
    private final List<Entry> entries = new ArrayList<>();
    private final List<List<String>> pages = new ArrayList<>();
    private final Set<String> recorded = new HashSet<>();
    private final Set<LocalDate> dated = new HashSet<>();
    private List<Point> candidates;
    private int page;

    void register(Marker mark) {
        String id = mark.get("id", "");
        if (id.isEmpty()) return;
        if ("actuator".equals(mark.type())) {
            actuators.put(id, mark);
            candidates = null;
            return;
        }
        String action = mark.get("action", "");
        String channel = mark.get("journal", "");
        String unit = mark.get("unit", "");
        if ((!action.equals("read") && !action.equals("operate")) || channel.isEmpty() || unit.isEmpty()) return;
        points.put(id, new Point(mark, id, mark.get("target", ""), channel, unit,
            Math.max(0, Math.min(6, (int) mark.number("precision", 1))),
            mark.number("interactionRange", 1.8f), mark.get("requiresOpen", "")));
        candidates = null;
    }

    void value(String channel, double value) {
        if (Double.isFinite(value)) live.put(channel, value);
        else live.remove(channel);
    }

    private Point dial(Marker mark) {
        String id = mark.get("id", "");
        String unit = mark.get("unit", "");
        String channel = mark.get("channel", "");
        if(id.equals("gen36_075"))unit="л";
        if (channel.isEmpty() || unit.isEmpty() || "fraction".equals(unit) || "spin".equals(mark.get("mode", ""))) return null;
        String signal = mark.get("signal", "");
        int precision = switch (signal) {
            case "wind_direction_deg", "pressure_hpa", "humidity_pct" -> 0;
            default -> 1;
        };
        return new Point(mark, id, id, channel, unit, precision, 1.8, "");
    }

    Reading aim(Vec3 eye, Vec3 dir, double obstructionDistance, Predicate<String> open) {
        if (dir.lengthSqr() < 1e-8) return null;
        Vec3 ray = dir.normalize();
        Reading best = null;
        double score = Double.POSITIVE_INFINITY;
        for (Point point : candidates()) {
            Vec3 delta = point.marker.world().subtract(eye);
            if(point.channel.equals("gen36_075")){
                // The exported pivot sits at the bottom of the 54 cm sight tube.
                double along=delta.dot(ray);
                delta=delta.add(0,Math.max(0,Math.min(.54,ray.y*along-delta.y)),0);
            }
            double distance = delta.dot(ray);
            if (distance <= 0 || delta.lengthSqr() > point.range * point.range) continue;
            // The mast's lower bearing interaction lies inside its housing.
            double faceDepth = Math.max(0,point.marker.number("faceDepth",.09f));
            if (Double.isFinite(obstructionDistance) && distance > obstructionDistance + faceDepth) continue;
            double offset = delta.subtract(ray.scale(distance)).lengthSqr();
            if (offset > .12 * .12 || (!point.requiresOpen.isEmpty() && !open.test(point.requiresOpen))) continue;
            double rank = offset + distance * distance * .0004;
            if (rank >= score) continue;
            Reading reading = measurement(point);
            if (reading == null) continue;
            best = reading;
            score = rank;
        }
        return best;
    }

    private List<Point> candidates() {
        if (candidates != null) return candidates;
        Set<String> targets = new HashSet<>();
        List<Point> result = new ArrayList<>(points.values());
        for (Point point : points.values()) targets.add(point.target);
        for (Marker mark : actuators.values()) {
            if (targets.contains(mark.get("id", ""))) continue;
            Point dial = dial(mark);
            if (dial != null) result.add(dial);
        }
        candidates = List.copyOf(result);
        return candidates;
    }

    Reading reading(String id) {
        Point point = points.get(id);
        if (point == null && actuators.containsKey(id)) point = dial(actuators.get(id));
        return point == null ? null : measurement(point);
    }

    private Reading measurement(Point point) {
        Marker actuator = actuators.get(point.target);
        Double value = live.get(point.channel);
        if (value == null && actuator != null && point.channel.equals(actuator.get("channel", ""))) {
            value = "textDigit".equals(actuator.get("mode", "")) ? digits(point.channel) : initial(actuator);
        }
        if (value == null || !Double.isFinite(value)) return null;
        if (actuator != null && !point.channel.startsWith("gen36_") && actuator.enabled("clamp", false)) {
            value = Math.max(actuator.number("valueMin", -Float.MAX_VALUE),
                             Math.min(actuator.number("valueMax", Float.MAX_VALUE), value));
        }
        if (actuator != null && actuator.get("wrap", "").equals("360")) {
            value = ((value % 360) + 360) % 360;
        }
        return new Reading(point.id, point.channel, label(point), point.unit, point.precision, value, point.marker.world());
    }

    private static Double initial(Marker actuator) {
        try {
            return Double.valueOf(actuator.get("initial", ""));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Double digits(String channel) {
        BigDecimal value = BigDecimal.ZERO;
        Set<Integer> powers = new HashSet<>();
        for (Marker mark : actuators.values()) {
            if (!channel.equals(mark.get("channel", "")) || !"textDigit".equals(mark.get("mode", ""))) continue;
            Double digit = initial(mark);
            int power = (int) mark.number("power", 0);
            if (digit == null || digit < 0 || digit > 9 || digit % 1 != 0 || !powers.add(power)) return null;
            value = value.add(BigDecimal.valueOf(digit.intValue()).scaleByPowerOfTen(power));
        }
        return powers.isEmpty() ? null : value.doubleValue();
    }

    boolean record(Reading reading, LocalDateTime now) {
        if (reading == null || !reading.valid()) return false;
        Entry entry = new Entry(reading, now.truncatedTo(ChronoUnit.MINUTES));
        if (!append(entry)) return false;
        page = pages.size() - 1;
        return true;
    }

    private boolean append(Entry entry) {
        if (!recorded.add(entry.key())) return false;
        entries.add(entry);
        Reading reading = entry.reading();
        List<String> rows = new ArrayList<>(3);
        if (dated.add(entry.time().toLocalDate())) rows.add(DATE.format(entry.time()));
        wrap(TIME.format(entry.time()) + "  " + reading.label() + "  " + reading.text(), rows);
        if (pages.isEmpty() || pages.get(pages.size() - 1).size() + rows.size() > PAGE_LINES)
            pages.add(new ArrayList<>());
        pages.get(pages.size() - 1).addAll(rows);
        return true;
    }

    private static void wrap(String line, List<String> rows) {
        while (line.length() > LINE_WIDTH) {
            int end = line.lastIndexOf(' ', LINE_WIDTH);
            if (end <= 0) end = LINE_WIDTH;
            rows.add(line.substring(0, end).stripTrailing());
            line = line.substring(end).stripLeading();
        }
        rows.add(line);
    }

    List<String> lines() {
        return pages.isEmpty() ? List.of() : List.copyOf(pages.get(page));
    }

    void selectPage(int index){page=Math.max(0,Math.min(index,pageCount()-1));}

    int pageNumber() {
        return page + 1;
    }

    int pageCount() {
        return Math.max(1, pages.size());
    }

    boolean turn(int direction) {
        int next = page + Integer.signum(direction);
        if (next == page || next < 0 || next >= pageCount()) return false;
        page = next;
        return true;
    }

    List<Entry> readings() {
        return List.copyOf(entries);
    }

    int count() {
        return entries.size();
    }

    void save(Properties properties) {
        properties.stringPropertyNames().stream()
            .filter(key -> key.startsWith(PREFIX)).toList().forEach(properties::remove);
        properties.setProperty(PREFIX + "count", Integer.toString(entries.size()));
        properties.setProperty(PREFIX + "page", Integer.toString(page));
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            Reading reading = entry.reading();
            String key = PREFIX + i + ".";
            properties.setProperty(key + "time", entry.time().toString());
            properties.setProperty(key + "id", reading.id());
            properties.setProperty(key + "channel", reading.channel());
            properties.setProperty(key + "label", reading.label());
            properties.setProperty(key + "unit", reading.unit());
            properties.setProperty(key + "precision", Integer.toString(reading.precision()));
            properties.setProperty(key + "value", Double.toString(reading.value()));
            properties.setProperty(key + "x", Double.toString(reading.position().x));
            properties.setProperty(key + "y", Double.toString(reading.position().y));
            properties.setProperty(key + "z", Double.toString(reading.position().z));
        }
    }

    void load(Properties properties) {
        entries.clear();
        pages.clear();
        recorded.clear();
        dated.clear();
        int count = Math.min(parseInt(properties.getProperty(PREFIX + "count")), properties.size());
        for (int i = 0; i < count; i++) {
            String key = PREFIX + i + ".";
            try {
                Reading reading = new Reading(properties.getProperty(key + "id", ""),
                    properties.getProperty(key + "channel", ""), properties.getProperty(key + "label", ""),
                    properties.getProperty(key + "unit", ""), parseInt(properties.getProperty(key + "precision")),
                    coordinate(properties, key + "value"),
                    new Vec3(coordinate(properties, key + "x"), coordinate(properties, key + "y"), coordinate(properties, key + "z")));
                LocalDateTime time = LocalDateTime.parse(properties.getProperty(key + "time", "")).truncatedTo(ChronoUnit.MINUTES);
                if (reading.valid()) append(new Entry(reading, time));
            } catch (IllegalArgumentException | java.time.DateTimeException ignored) {
                // A damaged record must not prevent recovering the rest of the journal.
            }
        }
        page = Math.max(0, Math.min(pageCount() - 1, parseInt(properties.getProperty(PREFIX + "page"))));
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static double coordinate(Properties properties, String key) {
        return Double.parseDouble(properties.getProperty(key, ""));
    }

    JsonArray export() {
        JsonArray result = new JsonArray();
        for (Entry entry : entries) {
            Reading reading = entry.reading();
            JsonObject row = new JsonObject();
            row.addProperty("key", entry.key());
            row.addProperty("id", reading.id());
            row.addProperty("channel", reading.channel());
            row.addProperty("label", reading.label());
            row.addProperty("unit", displayUnit(reading.unit()));
            row.addProperty("value", reading.value());
            row.addProperty("number", reading.number());
            row.addProperty("text", reading.text());
            row.addProperty("date", DATE.format(entry.time()));
            row.addProperty("time", TIME.format(entry.time()));
            row.addProperty("timestamp", entry.time().toString());
            row.addProperty("field", field(reading.channel()));
            row.addProperty("x", reading.position().x);
            row.addProperty("y", reading.position().y);
            row.addProperty("z", reading.position().z);
            result.add(row);
        }
        return result;
    }

    // Column indices in the V44 paper form.
    private static int field(String channel) {
        return switch (channel) {
            case "airC", "obs_079" -> 2;
            case "obs_039" -> 3;
            case "obs_046" -> 4;
            case "windSpeed", "obs_032" -> 5;
            case "windFrom", "obs_025" -> 6;
            case "snowDepth1" -> 7;
            case "snowDepth2" -> 8;
            case "snowDepth3" -> 9;
            case "precipMm" -> 12;
            default -> -1;
        };
    }

    private static String displayUnit(String unit) {
        return switch (unit) {
            case "C" -> "°C";
            case "deg" -> "°";
            case "m/s" -> "м/с";
            case "cm" -> "см";
            case "mm" -> "мм";
            case "m" -> "м";
            case "V" -> "В";
            case "A" -> "А";
            case "Hz" -> "Гц";
            case "L" -> "л";
            case "MPa" -> "МПа";
            case "W/m²" -> "Вт/м²";
            case "min" -> "мин";
            default -> unit;
        };
    }

    private static String label(Point point) {
        return switch (point.channel) {
            case "airC" -> "Воздух";
            case "wetBulbC" -> "Смоченный термометр";
            case "minimumC" -> "Минимум температуры";
            case "windSpeed" -> "Скорость ветра";
            case "windFrom" -> "Направление ветра";
            case "snowDepth1" -> "Рейка 1";
            case "snowDepth2" -> "Рейка 2";
            case "snowDepth3" -> "Рейка 3";
            case "radioVoltage" -> "Радио · напряжение";
            case "radioCurrent" -> "Радио · ток";
            case "generatorVoltage" -> "Генератор · напряжение";
            case "generatorCurrent" -> "Генератор · ток";
            case "fuelPressure" -> "Давление топлива";
            case "fuelLitres" -> "Отпущено топлива";
            case "depthM" -> "Глубина · скважина 3";
            case "solarFlux" -> "Солнечная радиация";
            case "soilC20" -> "Почва · 20 см";
            case "soilC80" -> "Почва · 80 см";
            case "sunMinutes" -> "Солнечное сияние";
            case "iceThickness" -> "Толщина льда";
            case "precipMm" -> "Осадки";
            case "obs_025" -> "Флюгер · пульт";
            case "obs_032" -> "Скорость ветра · пульт";
            case "obs_039" -> "Атмосферное давление";
            case "obs_046" -> "Относительная влажность";
            case "obs_079" -> "Температура · пульт";
            case "gen36_075" -> "Расходный бак";
            case "gen36_010" -> "ДГ-1 · давление масла";
            case "gen36_011" -> "ДГ-1 · обороты";
            case "gen36_012" -> "ДГ-1 · температура";
            case "gen36_016" -> "ДГ-2 · давление масла";
            case "gen36_017" -> "ДГ-2 · обороты";
            case "gen36_018" -> "ДГ-2 · температура";
            case "gen36_022" -> "Коллектор · манометр 1";
            case "gen36_024" -> "Коллектор · манометр 2";
            case "gen36_025" -> "ДГ-1 · напряжение";
            case "gen36_027" -> "ДГ-1 · частота";
            case "gen36_029" -> "ДГ-1 · ток";
            case "gen36_037" -> "Сеть · напряжение";
            case "gen36_039" -> "Сеть · частота";
            case "gen36_041" -> "Сеть · ток";
            case "gen36_049" -> "ДГ-2 · напряжение";
            case "gen36_051" -> "ДГ-2 · частота";
            case "gen36_053" -> "ДГ-2 · ток";
            default -> point.marker.name();
        };
    }
}
