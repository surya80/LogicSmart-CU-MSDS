import java.nio.file.*;
import java.util.*;

public class Tests {
    static int count = 0;

    static void check(String id, boolean condition) {
        if (!condition)
            throw new AssertionError(id);
        System.out.println(id + ",PASS");
        count++;
    }

    static Main.Order order(String id, double kg, int type) {
        return new Main.Order(id, "North Hub", "Zone A", 10, kg, 0, "Flexible", type, 10, 20, 30, 0, "On Time");
    }

    static Main.Data fixture(List<Main.Order> os, List<Main.Vehicle> vs) {
        return new Main.Data(os, vs, Map.of("North Hub|Zone A", 10.0, "Zone A|North Hub", 10.0, "Zone A|Zone A", 0.0));
    }

    public static void main(String[] args) throws Exception {
        var v = new Main.Vehicle("V1", "North Hub", 0, 18, 5.5, true, 480);
        var a = order("A", 8, 0);
        var b = order("B", 8, 0);
        var d = fixture(List.of(a, b), List.of(v));
        var r = Main.plan(d, 1, 30);
        check("T01 compatible allocation", r.remaining().isEmpty() && r.trips().size() == 1);
        check("T02 known route 20 km and 16 kg",
                Math.abs(r.trips().get(0).km() - 20) < 1e-8 && r.trips().get(0).load() == 16);
        check("T03 unavailable vehicle", Main
                .plan(fixture(List.of(a), List.of(new Main.Vehicle("V2", "North Hub", 0, 18, 5.5, false, 480))), 1, 30)
                .remaining().size() == 1);
        check("T04 overweight",
                Main.plan(fixture(List.of(order("C", 19, 0)), List.of(v)), 1, 30).remaining().size() == 1);
        check("T05 minimum vehicle class",
                Main.plan(fixture(List.of(order("C", 8, 1)), List.of(v)), 1, 30).remaining().size() == 1);
        check("T06 insufficient shift", Main
                .plan(fixture(List.of(a), List.of(new Main.Vehicle("V2", "North Hub", 0, 18, 5.5, true, 20))), 1, 30)
                .remaining().size() == 1);
        boolean bad = false;
        try {
            Main.num("NaN");
        } catch (IllegalArgumentException e) {
            bad = true;
        }
        check("T07 invalid numeric", bad);
        bad = false;
        try {
            Main.plan(d, 0, 30);
        } catch (IllegalArgumentException e) {
            bad = true;
        }
        check("T08 invalid controls", bad);
        bad = false;
        try {
            d.dist("Unknown", "Zone A");
        } catch (IllegalArgumentException e) {
            bad = true;
        }
        check("T09 missing matrix edge", bad);
        var actual = Main.load(Path.of("data"));
        var result = Main.plan(actual, 30, 35);
        var seen = new HashSet<String>();
        boolean valid = true;
        var last = new HashMap<String, Double>();
        for (var t : result.trips()) {
            String key = t.day() + "/" + t.vehicle().id();
            valid &= t.start() >= last.getOrDefault(key, 480.0) - 1e-7 && t.end() <= 480 + t.vehicle().max() + 1e-7
                    && t.load() <= t.vehicle().cap() + 1e-7;
            last.put(key, t.end());
            double load = 0, km = 0, clock = t.start();
            String loc = t.vehicle().hub();
            for (var s : t.stops()) {
                var o = s.order();
                valid &= seen.add(o.id()) && Main.compatible(o, t.vehicle());
                load += o.kg();
                double leg = actual.dist(loc, o.zone());
                km += leg;
                valid &= s.arrival() + 1e-7 >= clock + leg * 60 / 35
                        && Math.abs(s.finish() - s.arrival() - o.service()) < 1e-7;
                clock = s.finish();
                loc = o.zone();
            }
            km += actual.dist(loc, t.vehicle().hub());
            valid &= Math.abs(km - t.km()) < 1e-7 && Math.abs(load - t.load()) < 1e-7
                    && Math.abs(clock + actual.dist(loc, t.vehicle().hub()) * 60 / 35 - t.end()) < 1e-7;
        }
        check("T10 all routes independently recomputed and constraints satisfied", valid);
        check("T11 full data conservation",
                seen.size() + result.remaining().size() == actual.orders().size() && result.remaining().isEmpty());
        var tmp = Files.createTempDirectory("logi-test");
        try {
            for (String file : List.of("orders.csv", "vehicles.csv", "matrix.csv"))
                Files.copy(Path.of("data", file), tmp.resolve(file));
            check("T15 XLSX and CSV input parity", Main.load(tmp).equals(actual));
            var path = tmp.resolve("orders.csv");
            var lines = Files.readAllLines(path);
            Files.writeString(path, "\n" + lines.get(1) + "\n", StandardOpenOption.APPEND);
            bad = false;
            try {
                Main.load(tmp);
            } catch (IllegalArgumentException e) {
                bad = true;
            }
            check("T12 malformed CSV rejected", bad);
            Files.write(path, List.of(lines.get(0), lines.get(1), lines.get(1)));
            bad = false;
            try {
                Main.load(tmp);
            } catch (IllegalArgumentException e) {
                bad = true;
            }
            check("T13 duplicate ID rejected", bad);
        } finally {
            try (var fs = Files.list(tmp)) {
                for (var file : fs.toList())
                    Files.delete(file);
            }
            Files.delete(tmp);
        }
        check("T14 deterministic repeated run",
                Main.metrics(actual, result).equals(Main.metrics(actual, Main.plan(actual, 30, 35))));
        System.out.println("Total: " + count + " passed");
    }
}
