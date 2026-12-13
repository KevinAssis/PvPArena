package dev.pvparena.events;

import java.util.Objects;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.Competitor;
import dev.pvparena.world.BotCombatLog;
import dev.pvparena.world.MatchBots;
import dev.pvparena.state.CombatEffects;
import dev.pvparena.ui.Hud;
import dev.pvparena.world.HuntContracts;

public class DeathListener extends DeathSystems.OnDeathSystem {
    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public void onComponentAdded(@Nonnull Ref<EntityStore> victim, @Nonnull DeathComponent component,
                                 @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        PvPConfig config = GameManager.getConfig(store);
        Damage damage = component.getDeathInfo();
        if (config.extras().botCombatLog()) BotCombatLog.death(store, victim, damage);
        MatchBots.onDeath(victim, store, buffer);
        dev.pvparena.world.IslandEncounters.defeated(store, victim);
        if (!config.iniciado() || damage == null) {
            return;
        }

        Ref<EntityStore> attacker = damage.getSource() instanceof Damage.EntitySource source ? source.getRef() : null;
        boolean hasAttacker = attacker != null && attacker.isValid() && attacker.getStore() == store
            && !attacker.equals(victim);
        boolean playerAttacks = hasAttacker && Competitor.belongs(attacker, store);
        boolean playerDies = Competitor.belongs(victim, store);
        var npc = playerAttacks && !playerDies ? store.getComponent(victim, NPCComponent.getComponentType()) : null;
        boolean contract = npc != null && config.extras().hunts();

        boolean killCounts = playerAttacks && (playerDies || config.countNonPlayerKills());
        boolean deathCounts = playerDies && (playerAttacks || config.countNonPlayerDeaths());
        boolean killAffects = playerAttacks && (playerDies ? config.effectPlayerKills() : config.effectEntityKills());
        boolean deathAffects = playerDies && hasAttacker
            && (playerAttacks ? config.effectPlayerDeaths() : config.effectEntityDeaths());
        if (!(killCounts || deathCounts || killAffects || deathAffects || contract)) {
            return;
        }

        if (killCounts || killAffects || contract) {
            Pontuacao score = currentScore(attacker, store, config, buffer);
            double before = GameManager.totalScore(score, config);
            if (killCounts && score.kills() < Integer.MAX_VALUE) {
                if (npc != null) {
                    var stats = store.getComponent(victim, EntityStatMap.getComponentType());
                    var health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
                    if (health != null && Float.isFinite(health.getMax()) && health.getMax() > 0) {
                        double points = CombatEffects.of(score, config)
                            .creaturePoints(health.getMax(), config.creaturePointsHp());
                        score.creatureAdjustment(score.creatureAdjustment() + points - 1);
                    }
                }
                score.kills(score.kills() + 1);
            }
            if (killAffects) score.effectKills(score.effectKills() + 1);
            if (killCounts || killAffects) {
                String target = npc != null ? npc.getRoleName()
                    : playerDies ? Competitor.nameOf(victim, store) : "criatura";
                score.record("Abate · " + target, GameManager.totalScore(score, config) - before);
            }
            if (contract) HuntContracts.defeated(store, attacker, score, config, npc.getRoleName());
        }
        if (deathCounts || deathAffects) {
            Pontuacao score = currentScore(victim, store, config, buffer);
            double before = GameManager.totalScore(score, config);
            if (deathCounts) score.deaths(score.deaths() + 1);
            if (deathAffects) score.effectDeaths(score.effectDeaths() + 1);
            score.record("Morte", GameManager.totalScore(score, config) - before);
        }

        World world = store.getExternalData().getWorld();
        world.execute(() -> {
            GameManager.checkScoreWin(world, store);
            if (config.iniciado()) {
                if (killCounts || killAffects || contract) GameManager.applyEffects(attacker, store, config);
                if (deathCounts || deathAffects) GameManager.applyEffects(victim, store, config);
                Hud.refresh(world);
            }
        });
    }

    private static Pontuacao currentScore(Ref<EntityStore> ref, Store<EntityStore> store, PvPConfig config, CommandBuffer<EntityStore> buffer) {
        var bot = MatchBots.body(ref, store);
        if (bot != null) return bot.score();
        Pontuacao score = buffer.ensureAndGetComponent(ref, Pontuacao.getComponentType());
        if (!Objects.equals(score.matchId(), config.matchId())) {
            score.reset(config.matchId());
        }
        return score;
    }
}
