import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.net.*;
import com.sun.net.httpserver.HttpServer;

/**
 * Dependency-free Java 17 prototype. Distances are zone-level, not
 * street-level.
 */
public class Main {
  record Order(String id, String hub, String zone, double direct, double kg, int priority, String window, int type,
      double service, double baseline, double baseTime, double delay, String status) {
  }

  record Vehicle(String id, String hub, int type, double cap, double cost, boolean available, double max) {
  }

  record Stop(Order order, double arrival, double finish, double late, boolean onTime) {
  }

  record Trip(int day, Vehicle vehicle, double start, double end, double km, double load, List<Stop> stops) {
  }

  record Data(List<Order> orders, List<Vehicle> vehicles, Map<String, Double> matrix) {
    double dist(String a, String b) {
      Double d = matrix.get(a + "|" + b);
      if (d == null)
        throw new IllegalArgumentException("Missing distance: " + a + " / " + b);
      return d;
    }
  }

  record Result(List<Trip> trips, List<Order> remaining) {
  }

  static final String[] TYPES = { "Bike", "Van", "Mini Truck" };

  static int type(String s) {
    int i = Arrays.asList(TYPES).indexOf(s);
    if (i < 0)
      throw new IllegalArgumentException("Unknown vehicle class: " + s);
    return i;
  }

  static double num(String s) {
    double x = Double.parseDouble(s);
    if (!Double.isFinite(x) || x < 0)
      throw new IllegalArgumentException("Invalid number: " + s);
    return x;
  }

  static void require(boolean ok, String msg) {
    if (!ok)
      throw new IllegalArgumentException(msg);
  }

  static String[] split(String s) {
    var a = new ArrayList<String>();
    var b = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '"') {
        if (quoted && i + 1 < s.length() && s.charAt(i + 1) == '"') {
          b.append('"');
          i++;
        } else
          quoted = !quoted;
      } else if (c == ',' && !quoted) {
        a.add(b.toString());
        b.setLength(0);
      } else
        b.append(c);
    }
    require(!quoted, "Unclosed CSV quote");
    a.add(b.toString());
    return a.toArray(String[]::new);
  }

  static List<String[]> input(Path p, String name, int width) throws IOException {
    Path x = p.resolve(name + ".xlsx");
    return Files.exists(x) ? Xlsx.read(x, width) : rows(p.resolve(name + ".csv"), width);
  }

  static void header(String[] actual, String expected) {
    require(Arrays.equals(actual, expected.split(",")), "Unexpected column headers: " + String.join(",", actual));
  }

  static List<String[]> rows(Path p, int width) throws IOException {
    var lines = Files.readAllLines(p);
    require(lines.size() <= 10001, "Maximum 10,000 records");
    require(!lines.isEmpty(), "Empty file " + p);
    var out = new ArrayList<String[]>();
    for (String l : lines) {
      var r = split(l);
      require(r.length == width, "Wrong column count in " + p);
      out.add(r);
    }
    return out;
  }

  static Data load(Path p) throws IOException {
    var m = input(p, "matrix", 13);
    var map = new HashMap<String, Double>();
    var zones = new HashSet<String>(Arrays.asList(m.get(0)).subList(1, 13));
    require(zones.size() == 12 && m.size() == 13, "Matrix must have 12 unique locations");
    for (var r : m.subList(1, m.size())) {
      require(zones.contains(r[0]), "Unknown matrix row");
      for (int i = 1; i < 13; i++) {
        double d = num(r[i]);
        require((r[0].equals(m.get(0)[i])) == (d == 0), "Invalid matrix diagonal/off-diagonal");
        require(map.put(r[0] + "|" + m.get(0)[i], d) == null, "Duplicate matrix row");
      }
    }
    var vs = new ArrayList<Vehicle>();
    var ids = new HashSet<String>();
    var vr = input(p, "vehicles", 7);
    header(vr.get(0), "Vehicle_ID,Hub,Vehicle_Type,Capacity_Kg,Cost_per_Km_INR,Availability,Max_Working_Minutes");
    for (var r : vr.subList(1, vr.size())) {
      require(!r[0].isBlank() && ids.add(r[0]), "Duplicate/blank vehicle ID");
      require(zones.contains(r[1]) && r[1].endsWith(" Hub"), "Invalid hub");
      require(Set.of("Available", "Maintenance").contains(r[5]), "Invalid availability");
      var v = new Vehicle(r[0], r[1], type(r[2]), num(r[3]), num(r[4]), r[5].equals("Available"), num(r[6]));
      require(v.cap > 0 && v.max > 0 && v.cost > 0, "Invalid vehicle capacity/cost/shift");
      vs.add(v);
    }
    ids.clear();
    var os = new ArrayList<Order>();
    var or = input(p, "orders", 13);
    header(or.get(0),
        "Order_ID,Origin_Hub,Destination_Zone,Distance_Km,Package_Weight_Kg,Priority,Delivery_Window,Required_Vehicle_Type,Service_Time_Min,Existing_Planned_Distance_Km,Existing_Estimated_Time_Min,Delay_Min,Delivery_Status");
    for (var r : or.subList(1, or.size())) {
      require(!r[0].isBlank() && ids.add(r[0]), "Duplicate/blank order ID");
      require(zones.contains(r[1]) && r[1].endsWith(" Hub") && zones.contains(r[2]) && r[2].startsWith("Zone "),
          "Unknown order location");
      int pri = List.of("High", "Medium", "Low").indexOf(r[5]);
      require(pri >= 0, "Invalid priority");
      require(Set.of("Flexible", "08:00-11:00", "11:00-14:00", "14:00-17:00").contains(r[6]), "Invalid window");
      require(Set.of("On Time", "At Risk", "Delayed").contains(r[12]), "Invalid status");
      var o = new Order(r[0], r[1], r[2], num(r[3]), num(r[4]), pri, r[6], type(r[7]), num(r[8]), num(r[9]), num(r[10]),
          num(r[11]), r[12]);
      require(o.kg > 0 && o.service > 0, "Invalid weight/service");
      os.add(o);
    }
    return new Data(os, vs, map);
  }

  static int lower(Order o) {
    return o.window.equals("Flexible") ? 480 : Integer.parseInt(o.window.substring(0, 2)) * 60;
  }

  static int upper(Order o) {
    return o.window.equals("Flexible") ? 1440 : Integer.parseInt(o.window.substring(6, 8)) * 60;
  }

  static boolean compatible(Order o, Vehicle v) {
    return v.available && v.hub.equals(o.hub) && v.type >= o.type && v.cap >= o.kg;
  }

  /**
   * Greedy priority-first allocation; nearest feasible stop within priority, with
   * soft preferred windows.
   */
  static Result plan(Data d, int days, double speed) {
    require(days >= 1 && days <= 60 && speed >= 10 && speed <= 80, "Days 1–60, speed 10–80");
    var pending = new ArrayList<>(d.orders);
    var trips = new ArrayList<Trip>();
    var fleet = d.vehicles.stream().filter(Vehicle::available)
        .sorted(Comparator.comparingInt(Vehicle::type).thenComparing(Vehicle::id)).toList();
    for (int day = 1; day <= days && !pending.isEmpty(); day++) {
      int before = pending.size();
      for (var v : fleet) {
        double clock = 480, limit = 480 + v.max;
        while (clock < limit) {
          double now = clock, km = 0, load = 0;
          String loc = v.hub;
          var stops = new ArrayList<Stop>();
          while (true) {
            Order best = null;
            double bestScore = Double.POSITIVE_INFINITY, ba = 0, bf = 0, bd = 0;
            for (var o : pending) {
              if (!compatible(o, v) || load + o.kg > v.cap + 1e-8)
                continue;
              double leg = d.dist(loc, o.zone), arrival = now + leg * 60 / speed;
              double serviceStart = Math.max(arrival, lower(o));
              if (serviceStart + o.service + d.dist(o.zone, v.hub) * 60 / speed > limit)
                serviceStart = arrival;
              double finish = serviceStart + o.service;
              if (finish + d.dist(o.zone, v.hub) * 60 / speed > limit + 1e-8)
                continue;
              double penalty = Math.max(0, finish - upper(o)) + Math.max(0, lower(o) - serviceStart);
              double score = o.priority * 10000 + leg + 0.15 * (finish - now) + 2 * penalty + (v.type - o.type) * 100;
              if (score < bestScore) {
                best = o;
                bestScore = score;
                ba = serviceStart;
                bf = finish;
                bd = leg;
              }
            }
            if (best == null)
              break;
            pending.remove(best);
            km += bd;
            load += best.kg;
            loc = best.zone;
            now = bf;
            stops.add(new Stop(best, ba, bf, Math.max(0, bf - upper(best)), ba >= lower(best) && bf <= upper(best)));
          }
          if (stops.isEmpty())
            break;
          km += d.dist(loc, v.hub);
          now += d.dist(loc, v.hub) * 60 / speed;
          trips.add(new Trip(day, v, clock, now, km, load, List.copyOf(stops)));
          clock = now;
        }
      }
      if (pending.size() == before)
        break;
    }
    return new Result(trips, pending);
  }

  static String reason(Order o, Data d) {
    return d.vehicles.stream().noneMatch(v -> compatible(o, v)) ? "No compatible available vehicle at hub"
        : "No feasible slot within planning horizon";
  }

  static double rate(Data d, int t) {
    return d.vehicles.stream().filter(v -> v.type == t).mapToDouble(Vehicle::cost).average()
        .orElse(new double[] { 5.5, 11, 18.5 }[t]);
  }

  static Map<String, Double> metrics(Data d, Result r) {
    var x = new LinkedHashMap<String, Double>();
    var served = r.trips.stream().flatMap(t -> t.stops.stream()).toList();
    var ids = new HashSet<String>();
    served.forEach(s -> ids.add(s.order.id));
    var base = d.orders.stream().filter(o -> ids.contains(o.id)).toList();
    x.put("orders", (double) d.orders.size());
    x.put("allocated", (double) served.size());
    x.put("unallocated", (double) r.remaining.size());
    x.put("baseline_all_km", d.orders.stream().mapToDouble(Order::baseline).sum());
    x.put("baseline_all_ontime_pct",
        100.0 * d.orders.stream().filter(o -> o.status.equals("On Time")).count() / Math.max(1, d.orders.size()));
    x.put("baseline_all_delay_min", d.orders.stream().mapToDouble(Order::delay).average().orElse(0));
    x.put("matched_baseline_km", base.stream().mapToDouble(Order::baseline).sum());
    x.put("matched_baseline_cost", base.stream().mapToDouble(o -> o.baseline * rate(d, o.type)).sum());
    x.put("optimized_km", r.trips.stream().mapToDouble(Trip::km).sum());
    x.put("optimized_cost", r.trips.stream().mapToDouble(t -> t.km * t.vehicle.cost).sum());
    x.put("matched_baseline_ontime_pct",
        100.0 * base.stream().filter(o -> o.status.equals("On Time")).count() / Math.max(1, base.size()));
    x.put("optimized_window_pct", 100.0 * served.stream().filter(Stop::onTime).count() / Math.max(1, served.size()));
    x.put("matched_baseline_delay_min", base.stream().mapToDouble(Order::delay).average().orElse(0));
    x.put("optimized_late_min", served.stream().mapToDouble(Stop::late).average().orElse(0));
    x.put("trip_utilization_pct", 100 * r.trips.stream().mapToDouble(Trip::load).sum()
        / Math.max(1, r.trips.stream().mapToDouble(t -> t.vehicle.cap).sum()));
    x.put("trips", (double) r.trips.size());
    x.put("days_used", (double) r.trips.stream().mapToInt(Trip::day).max().orElse(0));
    x.put("vehicle_count", (double) r.trips.stream().map(t -> t.vehicle.id).distinct().count());
    x.put("allocation_pct", 100.0 * served.size() / Math.max(1, d.orders.size()));
    x.put("matched_individual_roundtrip_km",
        base.stream().mapToDouble(o -> d.dist(o.hub, o.zone) + d.dist(o.zone, o.hub)).sum());
    x.put("matched_individual_roundtrip_cost",
        base.stream().mapToDouble(o -> (d.dist(o.hub, o.zone) + d.dist(o.zone, o.hub)) * rate(d, o.type)).sum());
    x.put("matched_baseline_estimated_min", base.stream().mapToDouble(Order::baseTime).sum());
    x.put("optimized_duty_min", r.trips.stream().mapToDouble(t -> t.end - t.start).sum());
    return x;
  }

  static String f(double n) {
    return String.format(Locale.ROOT, "%.4f", n);
  }

  static void export(Data d, Result r, Path p) throws IOException {
    Files.createDirectories(p);
    try (var w = Files.newBufferedWriter(p.resolve("metrics.csv"))) {
      w.write("metric,value\n");
      for (var e : metrics(d, r).entrySet())
        w.write(e.getKey() + "," + f(e.getValue()) + "\n");
    }
    try (var w = Files.newBufferedWriter(p.resolve("routes.csv"))) {
      w.write("day,vehicle,hub,type,start_min,end_min,km,load_kg,capacity_kg,cost,orders\n");
      for (var t : r.trips)
        w.write(t.day + "," + t.vehicle.id + "," + t.vehicle.hub + "," + TYPES[t.vehicle.type] + "," + f(t.start) + ","
            + f(t.end) + "," + f(t.km) + "," + f(t.load) + "," + f(t.vehicle.cap) + "," + f(t.km * t.vehicle.cost) + ","
            + String.join(";", t.stops.stream().map(s -> s.order.id).toList()) + "\n");
    }
    try (var w = Files.newBufferedWriter(p.resolve("assignments.csv"))) {
      w.write("order,day,vehicle,zone,service_start,finish,late_min,on_time\n");
      for (var t : r.trips)
        for (var s : t.stops)
          w.write(s.order.id + "," + t.day + "," + t.vehicle.id + "," + s.order.zone + "," + f(s.arrival) + ","
              + f(s.finish) + "," + f(s.late) + "," + s.onTime + "\n");
    }
    try (var w = Files.newBufferedWriter(p.resolve("exceptions.csv"))) {
      w.write("order,reason\n");
      for (var o : r.remaining)
        w.write(o.id + "," + reason(o, d) + "\n");
    }
  }

  static String esc(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }

  static String page(Data d, Result r, int days, double speed, boolean uploaded) {
    var b = new StringBuilder(
        "<!doctype html><html><head><meta charset='utf-8'><title>LogiSmart | Planning</title><style>body{font:16px Arial;background:#eff4f8;color:#17324a;margin:0}header{background:#17324a;color:white;padding:24px 5%}main{margin:24px auto;width:90%;max-width:1200px}section{background:white;padding:20px;margin:16px 0;border-radius:10px}table{border-collapse:collapse;width:100%;font-size:14px}td,th{padding:8px;border-bottom:1px solid #ddd;text-align:left}th{background:#dcebf2}button{background:#087e83;color:white;padding:10px;border:0;border-radius:5px}input{width:80px;padding:8px}.cards{display:flex;gap:12px;flex-wrap:wrap}.card{background:#e6f4f3;padding:15px;flex:1;min-width:140px}small{color:#52677a}</style></head><body><header><h1>LogiSmart India | Delivery planner</h1>MSDS-MINOR-OPT-001 · Java prototype</header><main><section><h2>Data & planning controls</h2><p>Validated "
            + d.orders.size() + " orders · " + d.vehicles.size() + " vehicles · "
            + d.vehicles.stream().filter(Vehicle::available).count()
            + " available</p><form action='/'>Planning days <input name='days' type='number' min='1' max='60' value='"
            + days + "'> Speed (km/h) <input name='speed' type='number' min='10' max='80' value='" + speed
            + "'> <button>Run bundled optimization</button></form><small>Undated backlog; 08:00 shift start; preferred windows are soft. Zone-level round trips.</small><p><a href='/upload'>Load your own XLSX or CSV files</a></p></section>");
    var m = metrics(d, r);
    b.append("<section><h2>Results</h2><div class='cards'>");
    for (String k : List.of("allocated", "unallocated", "optimized_km", "optimized_cost", "days_used"))
      b.append("<div class='card'>" + k.replace('_', ' ') + "<h2>" + f(m.get(k)) + "</h2></div>");
    b.append(
        "</div><h3>Matched-order comparison</h3><table><tr><th>Metric</th><th>Baseline</th><th>Optimized</th></tr>");
    String[][] pairs = { { "Distance (km)", "matched_baseline_km", "optimized_km" },
        { "Estimated cost (INR)", "matched_baseline_cost", "optimized_cost" },
        { "Same-matrix individual round trips (km)", "matched_individual_roundtrip_km", "optimized_km" },
        { "Same-matrix individual round-trip cost (INR)", "matched_individual_roundtrip_cost", "optimized_cost" },
        { "On time / modeled window (%)", "matched_baseline_ontime_pct", "optimized_window_pct" },
        { "Mean delay / modeled late (min)", "matched_baseline_delay_min", "optimized_late_min" } };
    for (var a : pairs)
      b.append("<tr><td>" + a[0] + "<td>" + f(m.get(a[1])) + "<td>" + f(m.get(a[2])));
    b.append(
        "</table><p>Baseline mileage accounting is unspecified; modeled round-trip savings are indicative, not measured. Window compliance is not historical on-time status.</p><p>"
            + (uploaded ? "Uploaded data is request-scoped. Rerun by uploading again."
                : "<a href='/routes?days=" + days + "&speed=" + speed + "'>Download routes CSV</a>")
            + "</p></section><section><h2>Vehicle routes (" + r.trips.size()
            + ")</h2><table><tr><th>Day<th>Vehicle<th>Hub<th>km<th>Load kg<th>Orders / zone sequence</tr>");
    for (var t : r.trips)
      b.append("<tr><td>" + t.day + "<td>" + esc(t.vehicle.id) + "<td>" + esc(t.vehicle.hub) + "<td>" + f(t.km) + "<td>"
          + f(t.load) + "<td>"
          + esc(String.join(" → ", t.stops.stream().map(s -> s.order.id + " (" + s.order.zone + ")").toList())));
    b.append("</table></section><section><h2>Exceptions</h2>");
    for (var o : r.remaining)
      b.append("<p>" + esc(o.id) + ": " + reason(o, d) + "</p>");
    return b + "</section></main></body></html>";
  }

  static void server(Data d, int port) throws IOException {
    var s = HttpServer.create(new InetSocketAddress(port), 0);
    s.createContext("/", e -> {
      try {
        var q = new HashMap<String, String>();
        if (e.getRequestURI().getQuery() != null)
          for (var a : e.getRequestURI().getQuery().split("&")) {
            var v = a.split("=", 2);
            if (v.length == 2)
              q.put(v[0], v[1]);
          }
        int days = Integer.parseInt(q.getOrDefault("days", "30"));
        double speed = Double.parseDouble(q.getOrDefault("speed", "35"));
        String path = e.getRequestURI().getPath();
        String body;
        String mime = "text/html; charset=utf-8";
        if (path.equals("/health")) {
          body = "OK";
          mime = "text/plain";
        } else {
          var r = plan(d, days, speed);
          if (path.equals("/routes")) {
            var tmp = Files.createTempDirectory("logi");
            try {
              export(d, r, tmp);
              body = Files.readString(tmp.resolve("routes.csv"));
            } finally {
              try (var fs = Files.list(tmp)) {
                for (var f : fs.toList())
                  Files.delete(f);
              }
              Files.delete(tmp);
            }
            mime = "text/csv";
            e.getResponseHeaders().set("Content-Disposition", "attachment; filename=routes.csv");
          } else if (path.equals("/"))
            body = page(d, r, days, speed, false);
          else {
            e.sendResponseHeaders(404, -1);
            e.close();
            return;
          }
        }
        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type", mime);
        e.sendResponseHeaders(200, bytes.length);
        e.getResponseBody().write(bytes);
      } catch (Exception ex) {
        byte[] bytes = ("Invalid request: " + ex.getMessage()).getBytes();
        e.sendResponseHeaders(400, bytes.length);
        e.getResponseBody().write(bytes);
      } finally {
        e.close();
      }
    });
    s.createContext("/upload", e -> upload(e));
    s.start();
    System.out.println("Listening on http://localhost:" + port);
  }

  static String uploadForm() {
    return """
        <!doctype html><html><head><meta charset="utf-8"><title>Upload datasets</title><style>body{font:17px Arial;max-width:850px;margin:40px auto;background:#eff4f8;color:#17324a}main{background:white;padding:24px;border-radius:10px}label{display:block;margin:16px 0}button{padding:12px;background:#087e83;color:white;border:0;border-radius:5px}</style></head><body><main><h1>Upload datasets</h1><p>Select the supplied workbooks (first sheet) or equivalent CSV files. All three schemas must match the supplied case. Files are held only for this request.</p><form id="u"><label>Delivery orders <input required type="file" name="orders" accept=".xlsx,.csv"></label><label>Vehicle master <input required type="file" name="vehicles" accept=".xlsx,.csv"></label><label>Zone matrix <input required type="file" name="matrix" accept=".xlsx,.csv"></label><label>Planning days <input type="number" name="days" min="1" max="60" value="30" required></label><label>Speed (km/h) <input type="number" name="speed" min="10" max="80" value="35" required></label><button>Validate and optimize</button></form><p id="msg" role="status"></p><a href="/">Return to bundled data</a></main><script>
        document.getElementById('u').onsubmit=async e=>{e.preventDefault();const f=e.target;const msg=document.getElementById('msg');msg.textContent='Validating and planning…';try{const body=new URLSearchParams();for(const name of ['orders','vehicles','matrix']){const file=f.elements[name].files[0];if(file.size>5000000)throw Error('Maximum 5 MB per file');const ext=file.name.toLowerCase().endsWith('.xlsx')?'xlsx':file.name.toLowerCase().endsWith('.csv')?'csv':'';if(!ext)throw Error('Select XLSX or CSV');const bytes=new Uint8Array(await file.arrayBuffer());let binary='';for(let i=0;i<bytes.length;i+=8192)binary+=String.fromCharCode(...bytes.subarray(i,i+8192));body.set(name,btoa(binary));body.set(name+'Ext',ext);}body.set('days',f.elements.days.value);body.set('speed',f.elements.speed.value);const res=await fetch('/upload',{method:'POST',body});const html=await res.text();if(!res.ok)throw Error(html);document.open();document.write(html);document.close();}catch(err){msg.textContent=err.message;}};
        </script></body></html>
        """;
  }

  static void upload(com.sun.net.httpserver.HttpExchange e) throws IOException {
    Path tmp = null;
    try {
      String body;
      if (e.getRequestMethod().equals("GET")) {
        body = uploadForm();
      } else if (e.getRequestMethod().equals("POST")) {
        byte[] raw = e.getRequestBody().readNBytes(24_000_001);
        require(raw.length <= 24_000_000, "Upload too large");
        var q = new HashMap<String, String>();
        for (String item : new String(raw, java.nio.charset.StandardCharsets.UTF_8).split("&")) {
          String[] a = item.split("=", 2);
          if (a.length == 2)
            q.put(URLDecoder.decode(a[0], java.nio.charset.StandardCharsets.UTF_8),
                URLDecoder.decode(a[1], java.nio.charset.StandardCharsets.UTF_8));
        }
        tmp = Files.createTempDirectory("logi-upload");
        for (String name : List.of("orders", "vehicles", "matrix")) {
          String ext = q.get(name + "Ext");
          require("xlsx".equals(ext) || "csv".equals(ext), "Invalid extension for " + name);
          byte[] bytes = Base64.getDecoder().decode(q.getOrDefault(name, ""));
          require(bytes.length > 0 && bytes.length <= 5_000_000, "Invalid file size for " + name);
          Files.write(tmp.resolve(name + "." + ext), bytes);
        }
        Data data = load(tmp);
        int days = Integer.parseInt(q.getOrDefault("days", "30"));
        double speed = Double.parseDouble(q.getOrDefault("speed", "35"));
        Result result = plan(data, days, speed);
        body = page(data, result, days, speed, true);
        export(data, result, tmp.resolve("results"));
        String encoded = Base64.getEncoder().encodeToString(Files.readAllBytes(tmp.resolve("results/routes.csv")));
        body = body.replace("</main>", "<section><a download='routes.csv' href='data:text/csv;base64," + encoded
            + "'>Download uploaded-data routes CSV</a></section></main>");
      } else {
        e.sendResponseHeaders(405, -1);
        return;
      }
      byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      e.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
      e.sendResponseHeaders(200, bytes.length);
      e.getResponseBody().write(bytes);
    } catch (Exception ex) {
      byte[] bytes = ("Invalid data: " + ex.getMessage()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
      e.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
      e.sendResponseHeaders(400, bytes.length);
      e.getResponseBody().write(bytes);
    } finally {
      if (tmp != null)
        try (var files = Files.walk(tmp)) {
          for (var p : files.sorted(Comparator.reverseOrder()).toList())
            Files.deleteIfExists(p);
        }
      e.close();
    }
  }

  public static void main(String[] args) throws Exception {
    var d = load(Path.of(args.length > 1 ? args[1] : "data"));
    if (args.length > 0 && args[0].equals("serve")) {
      server(d, Integer.parseInt(System.getenv().getOrDefault("PORT", "8080")));
    } else {
      int days = args.length > 2 ? Integer.parseInt(args[2]) : 30;
      double speed = args.length > 3 ? Double.parseDouble(args[3]) : 35;
      var r = plan(d, days, speed);
      export(d, r, Path.of(args.length > 4 ? args[4] : "evidence"));
      metrics(d, r).forEach((k, v) -> System.out.println(k + ": " + f(v)));
    }
  }
}
