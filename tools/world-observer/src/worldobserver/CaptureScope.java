package worldobserver;

/** Area and cadence for a detailed recording. The flight recorder samples independently. */
final class CaptureScope{
    static final int DEFAULT_INTERVAL_MS = 1000;
    static final CaptureScope ALL = new CaptureScope(0, 0, Double.POSITIVE_INFINITY, DEFAULT_INTERVAL_MS);

    private final int x, y, interval;
    private final double radius;

    private CaptureScope(int x, int y, double radius, int interval){
        this.x = x;
        this.y = y;
        this.radius = radius;
        this.interval = interval;
    }

    static CaptureScope parse(String text){
        if(text == null || text.isEmpty() || text.equals("all")) return ALL;
        Integer x = null, y = null;
        Double radius = null;
        int interval = DEFAULT_INTERVAL_MS;
        for(String option : text.split(";", -1)){
            String[] pair = option.split("=", 2);
            if(pair.length != 2) throw new IllegalArgumentException("Invalid capture scope option: " + option);
            switch(pair[0]){
                case "at":
                    String[] point = pair[1].split(",", -1);
                    if(point.length != 2) throw new IllegalArgumentException("Capture center must be X,Y in tiles");
                    x = Integer.parseInt(point[0]);
                    y = Integer.parseInt(point[1]);
                    break;
                case "radius":
                    radius = Double.parseDouble(pair[1]);
                    break;
                case "interval_ms":
                    interval = Integer.parseInt(pair[1]);
                    break;
                default: throw new IllegalArgumentException("Unknown capture scope option: " + pair[0]);
            }
        }
        if(x == null || y == null || radius == null || !Double.isFinite(radius) || radius < 0){
            throw new IllegalArgumentException("A scoped capture requires at=X,Y and a finite nonnegative radius");
        }
        if(interval < 100 || interval > DEFAULT_INTERVAL_MS){
            throw new IllegalArgumentException("Scoped capture interval must be 100–1000 milliseconds");
        }
        return new CaptureScope(x, y, radius, interval);
    }

    boolean targeted(){ return this != ALL; }
    int intervalMillis(){ return interval; }

    boolean contains(double tileX, double tileY){
        double dx = tileX - x, dy = tileY - y;
        return !targeted() || dx * dx + dy * dy <= radius * radius;
    }

    String description(){
        return targeted() ? "at=" + x + "," + y + ";radius=" + radius + ";interval_ms=" + interval : "all";
    }
}
