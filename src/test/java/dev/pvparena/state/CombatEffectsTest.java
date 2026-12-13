package dev.pvparena.state;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;

class CombatEffectsTest {
    @Test void historyUsesAsciiHyphenForTotalsAndChanges() {
        assertEquals("-10", GameManager.formatScore(-10));
        assertEquals("-1,25", GameManager.formatScore(-1.25));
        assertEquals("-<0,01", GameManager.formatScore(-.001));
        assertEquals("0", GameManager.formatScore(-0.0));
    }

    @Test void scoreRatesAreAppliedPerPointAndLimited() {
        var config = new PvPConfig();
        config.iniciado(true);
        config.effectsByScore(true);
        config.scoreHealthPercent(-10);
        config.scoreDamagePercent(-10);
        var score = new Pontuacao();
        score.bonusPoints(5);
        assertEquals(new CombatEffects(-50, -50), CombatEffects.of(score, config));
        score.bonusPoints(10);
        assertEquals(new CombatEffects(-90, -90), CombatEffects.of(score, config));
        config.subtractDeaths(true);
        config.allowNegativeScore(true);
        score.deaths(12);
        assertEquals(new CombatEffects(20, 20), CombatEffects.of(score, config));
        config.allowNegativeScore(false);
        assertEquals(new CombatEffects(0, 0), CombatEffects.of(score, config));
    }
}
