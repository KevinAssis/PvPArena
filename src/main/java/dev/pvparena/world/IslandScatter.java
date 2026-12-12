package dev.pvparena.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;

/** Stateless seeded placement, using square buckets only to index and cache the scattered candidates. */
final class IslandScatter {
    private static final int CANDIDATES_PER_BUCKET = 5;
    private static final int CACHE_LIMIT = 8192;
    private static final Comparator<Spot> BY_PRIORITY = Comparator.comparingLong(Spot::priority)
        .thenComparingInt(Spot::layer).thenComparingInt(Spot::x).thenComparingInt(Spot::z);

    record Spot(int x, int y, int z, int layer, int radius, long priority) {}
    record Link(Spot from, Spot to) {}
    private record Bucket(int seed, int x, int z, int layer) {}
    private record LinkKey(int seed, Spot from, boolean connectIslands) {}

    private final int spacing;
    private final int width;
    private final double frequency;
    private final int minRadius;
    private final int maxRadius;
    private final int minY;
    private final int maxY;
    private final int layers;
    private final int overhead;
    private final int minGap;
    private final int bridgeRange;
    private final boolean connectLayers;
    private final double shape;
    private final ConcurrentHashMap<Bucket, List<Spot>> candidates = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Bucket, List<Spot>> accepted = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<LinkKey, List<Spot>> routes = new ConcurrentHashMap<>();

    IslandScatter(int spacing, double frequency, int minRadius, int maxRadius, int minY, int maxY,
                  int layers, int overhead, int minGap, int bridgeRange, boolean connectLayers, double shape) {
        this.spacing = spacing;
        this.width = spacing * 2;
        this.frequency = frequency;
        this.minRadius = minRadius;
        this.maxRadius = maxRadius;
        this.minY = minY;
        this.maxY = maxY;
        this.layers = layers;
        this.overhead = overhead;
        this.minGap = minGap;
        this.bridgeRange = bridgeRange == 0 ? spacing * 3 : bridgeRange;
        this.connectLayers = connectLayers;
        this.shape = shape;
    }

    Spot origin(int seed) {
        return new Spot(0, height(seed, 0, 0, 0), 0, 0, minRadius + (maxRadius - minRadius) / 2, Long.MAX_VALUE);
    }

    int extent(int radius) {
        return radius + (int) Math.ceil(radius * .5 * shape);
    }

    int outline(int seed, int x, int z, int radius, int dx, int dz) {
        double angle = Math.atan2(dz, dx);
        long hash = mix(seed, x, z, 0);
        double turn = (hash >>> 11) * 0x1.0p-53 * 2 * Math.PI;
        int lobes = 3 + Math.floorMod(hash, 4);
        double swell = .46 + .29 * Math.cos(2 * (angle - turn)) + .16 * Math.sin(lobes * angle + turn)
            + .09 * Math.cos(7 * angle - turn);
        return radius + (int) Math.round((extent(radius) - radius) * swell);
    }

    int maxExtent() {
        return extent(maxRadius);
    }

    int bridgeRange() {
        return bridgeRange;
    }

    List<Spot> intersecting(int seed, int minX, int minZ, int maxX, int maxZ, int margin) {
        int reach = maxExtent() + margin;
        List<Spot> result = new ArrayList<>();
        for (int layer = 0; layer < layers; layer++) {
            for (int x = Math.floorDiv(minX - reach, width); x <= Math.floorDiv(maxX + reach, width); x++) {
                for (int z = Math.floorDiv(minZ - reach, width); z <= Math.floorDiv(maxZ + reach, width); z++) {
                    Bucket bucket = new Bucket(seed, x, z, layer);
                    for (Spot spot : accepted(bucket)) {
                        int radius = extent(spot.radius()) + margin;
                        if (spot.x() + radius >= minX && spot.x() - radius <= maxX
                            && spot.z() + radius >= minZ && spot.z() - radius <= maxZ) result.add(spot);
                    }
                }
            }
        }
        return result;
    }

    private List<Spot> accepted(Bucket bucket) {
        if (accepted.size() >= CACHE_LIMIT) accepted.clear();
        return accepted.computeIfAbsent(bucket, key -> raw(key).stream().filter(spot -> accepts(key.seed(), spot)).toList());
    }

    private List<Spot> raw(Bucket bucket) {
        if (candidates.size() >= CACHE_LIMIT) candidates.clear();
        return candidates.computeIfAbsent(bucket, key -> {
            List<Spot> list = new ArrayList<>(CANDIDATES_PER_BUCKET + 1);
            if (key.x() == 0 && key.z() == 0 && key.layer() == 0) list.add(origin(key.seed()));
            var random = new SplittableRandom(mix(key.seed(), key.x(), key.z(), key.layer()));
            for (int i = 0; i < CANDIDATES_PER_BUCKET; i++) {
                int x = key.x() * width + random.nextInt(width);
                int z = key.z() * width + random.nextInt(width);
                int radius = random.nextInt(minRadius, maxRadius + 1);
                long priority = random.nextLong();
                if (random.nextDouble() < frequency && (x != 0 || z != 0)) {
                    list.add(new Spot(x, height(key.seed(), x, z, key.layer()), z, key.layer(), radius, priority));
                }
            }
            return List.copyOf(list);
        });
    }

    private boolean accepts(int seed, Spot spot) {
        if (spot.priority() == Long.MAX_VALUE) return true;
        // Buckets cover the search radius. Spacing itself never caps the size of an island.
        int reach = extent(spot.radius()) + maxExtent() + minGap;
        for (int x = Math.floorDiv(spot.x() - reach, width); x <= Math.floorDiv(spot.x() + reach, width); x++) {
            for (int z = Math.floorDiv(spot.z() - reach, width); z <= Math.floorDiv(spot.z() + reach, width); z++) {
                for (Spot other : raw(new Bucket(seed, x, z, spot.layer()))) {
                    if (BY_PRIORITY.compare(other, spot) <= 0) continue;
                    double gap = gap(seed, spot, other);
                    if (gap > 0 && gap < minGap) return false;
                    // Keep the world's initial landing column open.
                    if (other.priority() == Long.MAX_VALUE && distance(spot, other) < extent(spot.radius()) + 3) return false;
                }
            }
        }
        return true;
    }

    double gap(int seed, Spot a, Spot b) {
        int dx = b.x() - a.x(), dz = b.z() - a.z();
        return Math.hypot(dx, dz) - outline(seed, a.x(), a.z(), a.radius(), dx, dz)
            - outline(seed, b.x(), b.z(), b.radius(), -dx, -dz);
    }

    boolean merged(int seed, Spot a, Spot b) {
        if (a.layer() != b.layer()) return false;
        double distance = distance(a, b);
        double penetration = (double) a.radius() + b.radius() - distance;
        return penetration >= Math.max(2, Math.abs(a.y() - b.y()));
    }

    List<Link> links(int seed, Spot from, boolean connectIslands) {
        return neighbours(seed, from, connectIslands).stream()
            .filter(to -> BY_PRIORITY.compare(from, to) < 0 && !merged(seed, from, to))
            .map(to -> new Link(from, to)).toList();
    }

    List<Spot> neighbours(int seed, Spot from, boolean connectIslands) {
        if (routes.size() >= CACHE_LIMIT) routes.clear();
        return routes.computeIfAbsent(new LinkKey(seed, from, connectIslands), key ->
            calculateRoutes(key.seed(), key.from(), key.connectIslands()));
    }

    private List<Spot> calculateRoutes(int seed, Spot from, boolean connectIslands) {
        List<Spot> vicinity = intersecting(seed, from.x() - bridgeRange, from.z() - bridgeRange,
            from.x() + bridgeRange, from.z() + bridgeRange, 0);
        List<Spot> links = new ArrayList<>();
        for (Spot to : vicinity) {
            if (to.equals(from)) continue;
            if (merged(seed, from, to)) {
                links.add(to);
                continue;
            }
            if ((!connectIslands && from.layer() == to.layer()) || !canLink(seed, from, to)) continue;
            double distance = distance(from, to);
            // Relative-neighbourhood edges omit a crossing whenever a shorter traversable route exists.
            boolean detour = vicinity.stream().anyMatch(other -> !other.equals(from) && !other.equals(to)
                && (other.layer() == from.layer() || other.layer() == to.layer())
                && distance(from, other) < distance && distance(to, other) < distance
                && canTraverse(seed, from, other, connectIslands) && canTraverse(seed, other, to, connectIslands));
            if (!detour) links.add(to);
        }
        return List.copyOf(links);
    }

    private boolean canTraverse(int seed, Spot a, Spot b, boolean connectIslands) {
        return merged(seed, a, b)
            || ((a.layer() != b.layer() || connectIslands) && canLink(seed, a, b));
    }

    private boolean canLink(int seed, Spot a, Spot b) {
        if (a.equals(b) || Math.abs(a.layer() - b.layer()) > 1
            || (a.layer() != b.layer() && !connectLayers)) return false;
        double distance = distance(a, b);
        if (distance < 1 || distance > bridgeRange) return false;
        if (merged(seed, a, b)) return true;
        double walk = distance - a.radius() - b.radius() + 8;
        return walk > 0 && Math.abs(a.y() - b.y()) <= walk * .62;
    }

    private static double distance(Spot a, Spot b) {
        return Math.hypot((double) a.x() - b.x(), (double) a.z() - b.z());
    }

    private int height(int seed, int x, int z, int layer) {
        int heights = maxY - minY + 1;
        int low = minY + layer * heights / layers + (layer > 0 ? overhead : 0);
        int high = minY + (layer + 1) * heights / layers - 1;
        double scale = Math.max(48, spacing * 2.5);
        double phase = new SplittableRandom((long) seed ^ layer * 0x7AD5L).nextDouble(2 * Math.PI);
        double field = .5 + .27 * Math.sin(x / scale + z / (scale * 3) + phase)
            + .23 * Math.cos(z / scale - x / (scale * 3) - phase);
        return low + (int) Math.round((high - low) * field);
    }

    static long mix(int seed, int x, int z, int layer) {
        long value = seed ^ x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ layer * 0x165667B19E3779F9L;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
