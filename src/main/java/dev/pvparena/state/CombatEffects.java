package dev.pvparena.state;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier.ModifierTarget;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier.CalculationType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;

public record CombatEffects(float healthPercent, float damagePercent) {
    private static final String HEALTH_MODIFIER = "killnerdado:match_health";
    private static final CombatEffects NONE = new CombatEffects(0, 0);

    public record Contribution(double health, double damage) {}

    public record Breakdown(int killEvents, int deathEvents, double points,
                            Contribution kills, Contribution deaths, Contribution score) {
        public CombatEffects applied() {
            return new CombatEffects(
                effectivePercent(kills.health() + deaths.health() + score.health()),
                effectivePercent(kills.damage() + deaths.damage() + score.damage())
            );
        }
    }

    public static CombatEffects of(Pontuacao score, PvPConfig config) {
        if (score == null || !config.iniciado()) {
            return NONE;
        }
        return breakdown(score, config).applied();
    }

    public static Breakdown breakdown(Pontuacao score, PvPConfig config) {
        boolean active = score != null && config.iniciado();
        boolean byScore = config.effectsByScore();
        int killEvents = active && !byScore ? score.effectKills() : 0;
        int deathEvents = active && !byScore ? score.effectDeaths() : 0;
        double points = active && byScore ? GameManager.totalScore(score, config) : 0;
        return new Breakdown(killEvents, deathEvents, points,
            contribution(killEvents, config.killHealthPercent(), config.killDamagePercent()),
            contribution(deathEvents, config.deathHealthPercent(), config.deathDamagePercent()),
            contribution(points, config.scoreHealthPercent(), config.scoreDamagePercent())
        );
    }

    private static Contribution contribution(double quantity, double healthRate, double damageRate) {
        return new Contribution(percentAtRate(quantity, healthRate), percentAtRate(quantity, damageRate));
    }

    private static double percentAtRate(double quantity, double rate) {
        return Double.isFinite(rate) && Double.isFinite(quantity) ? quantity * rate : 0;
    }

    public double creaturePoints(double hp, int hpPerPoint) {
        double healthMultiplier = 1 + healthPercent / 100.0;
        double damageMultiplier = 1 + damagePercent / 100.0;
        return hp / Math.max(1, hpPerPoint) / (healthMultiplier * damageMultiplier);
    }

    private static float effectivePercent(double percent) {
        // Mantém o multiplicador positivo e representável para qualquer configuração salva.
        return Double.isFinite(percent) ? (float) Math.clamp(percent, -90, 1000) : 0;
    }

    public void applyHealth(Ref<EntityStore> player, Store<EntityStore> store) {
        EntityStatMap stats = store.getComponent(player, EntityStatMap.getComponentType());
        if (stats == null) {
            return;
        }

        int health = DefaultEntityStatTypes.getHealth();
        if (healthPercent == 0) {
            if (stats.getModifier(health, HEALTH_MODIFIER) != null) {
                stats.removeModifier(health, HEALTH_MODIFIER);
            }
        } else {
            stats.putModifier(health, HEALTH_MODIFIER,
                new StaticModifier(ModifierTarget.MAX, CalculationType.MULTIPLICATIVE, 1 + healthPercent / 100));
        }
    }
}
