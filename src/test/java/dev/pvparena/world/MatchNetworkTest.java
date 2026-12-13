package dev.pvparena.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MatchNetworkTest {
    private final MatchNetwork.Budget budget = new MatchNetwork.Budget();

    private int run(int current, boolean pressure, int seconds) {
        for (int i = 0; i < seconds; i++) current = budget.sample(current, pressure);
        return current;
    }

    @Test void toleratesSpikesAndRecoversGradually() {
        assertEquals(360, run(360, true, 2));
        assertEquals(360, run(360, false, 1));
        assertEquals(120, run(360, true, 3));
        assertEquals(60, run(120, true, 20));
        assertEquals(60, run(60, false, 4));
        assertEquals(120, run(60, false, 1));
        assertEquals(240, run(120, false, 5));
        assertEquals(360, run(240, false, 5));
    }

    @Test void disablingRestoresOnlyOurLimit() {
        assertEquals(1280, budget.restore(run(1280, true, 8)));
        assertEquals(120, run(360, true, 3));
        assertEquals(80, budget.restore(80));
        assertEquals(30, run(30, true, 60));
        assertEquals(30, run(30, false, 60));
    }

    @Test void independentGuestsAndExternalChanges() {
        assertEquals(120, run(360, true, 3));
        assertEquals(360, new MatchNetwork.Budget().sample(360, false));
        assertEquals(90, run(90, false, 10));
        assertEquals(60, run(90, true, 3));
        assertEquals(90, run(60, false, 5));
    }

    @Test void persistsBothSwitches(@TempDir Path folder) throws IOException {
        var file = folder.resolve("network.properties");
        for (boolean enabled : new boolean[]{true, false}) {
            var settings = new MatchNetwork.Settings(enabled, !enabled);
            settings.save(file);
            assertEquals(settings, MatchNetwork.Settings.read(file));
        }
    }

    @Test void separatesEntityTrafficFromBlocksAndUnavailableMetrics() {
        var baseline = MatchNetwork.Traffic.capture(id -> 0);
        var sample = MatchNetwork.Traffic.capture(id -> switch (id) {
            case com.hypixel.hytale.protocol.packets.entities.EntityUpdates.PACKET_ID -> 400;
            case com.hypixel.hytale.protocol.packets.world.ServerSetBlock.PACKET_ID -> 30;
            default -> 0;
        });
        var rates = sample.rates(baseline, 2_000_000_000L);
        assertTrue(rates.contains("entitiesBps=200 "));
        assertTrue(rates.contains("blockBps=15 "));
        assertTrue(rates.contains("hudBps=0 "));
        var missing = MatchNetwork.Traffic.read(null);
        assertTrue(missing.rates(sample, 1_000_000_000L).contains("hudBps=-1 "));
    }
}
