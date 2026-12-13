package dev.pvparena.state;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;

import com.hypixel.hytale.codec.ExtraInfo;
import org.junit.jupiter.api.Test;

import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.ScoreEvent;

class MatchHistoryTest {
    @Test void longMatchSurvivesDepartureSerializationAndPaging() {
        var match = UUID.randomUUID();
        var score = new Pontuacao();
        score.reset(match);
        for (int i = 0; i < 1001; i++) score.record("Evento " + i, i % 2 == 0 ? -1 : 2);
        var archive = new MatchHistory();
        archive.remember(UUID.randomUUID(), "Ana", score);
        score.reset(UUID.randomUUID());
        var data = MatchHistory.CODEC.encode(archive.clone(), new ExtraInfo());
        var loaded = MatchHistory.CODEC.decode(data, new ExtraInfo());
        var saved = loaded.combine(match, List.of()).getFirst().score();
        assertEquals(1001, saved.eventCount());
        assertEquals(new ScoreEvent("Evento 1000", -1), saved.recentEvents(0, 9).getFirst());
        assertEquals("Evento 991", saved.recentEvents(9, 9).getFirst().description());
        assertEquals(2, saved.recentEvents(999, 9).size());
        assertEquals("Evento 0", saved.recentEvents(999, 9).getLast().description());
        assertTrue(saved.recentEvents(1001, 9).isEmpty());
        assertTrue(loaded.combine(UUID.randomUUID(), List.of()).isEmpty());
        loaded.clear();
        assertTrue(loaded.combine(match, List.of()).isEmpty());
    }

    @Test void combineHumansAndBotsWithoutDuplicatingReturningPlayers() {
        var match = UUID.randomUUID();
        var score = new Pontuacao();
        score.reset(match);
        var archive = new MatchHistory();
        var id = UUID.randomUUID();
        archive.remember(id, "Ana", score);
        archive.remember(UUID.randomUUID(), "Caio", score);
        score.record("Abate", 1);
        var bot = new Pontuacao();
        bot.reset(match);
        bot.record("Morte", -1);
        var result = archive.combine(match, List.of(new MatchHistory.Participant(id, "Ana", score),
            new MatchHistory.Participant(UUID.randomUUID(), "Bot 1", bot)));
        assertEquals(List.of("Ana", "Bot 1", "Caio"), result.stream().map(MatchHistory.Participant::name).toList());
        assertEquals(1, result.getFirst().score().eventCount());
        assertEquals(-1, result.get(1).score().events().getFirst().points());
        assertEquals(0, result.getLast().score().eventCount());
    }
}
