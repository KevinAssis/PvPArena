package dev.pvparena.events;

import java.util.Set;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.CombatEffects;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.Competitor;
import dev.pvparena.state.MatchTeams;
import dev.pvparena.world.MatchBots;

public class DamageModifier extends DamageEventSystem {
    @Override
    public Query<EntityStore> getQuery() {
        return EntityStatMap.getComponentType();
    }

    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getFilterDamageGroup();
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of();
    }

    @Override
    public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                       CommandBuffer<EntityStore> buffer, Damage damage) {
        if (damage.isCancelled() || damage.getAmount() <= 0
            || !(damage.getSource() instanceof Damage.EntitySource source)) {
            return;
        }
        Ref<EntityStore> attacker = source.getRef();
        if (!Competitor.belongs(attacker, store)) {
            return;
        }
        PvPConfig config = GameManager.getConfig(store);
        if (config.iniciado()) {
            var target = chunk.getReferenceTo(index);
            if (Competitor.belongs(target, store) && MatchTeams.allies(store, config, attacker, target)) {
                damage.setCancelled(true);
                return;
            }
            float percent = CombatEffects.of(GameManager.getScore(attacker, store, config), config).damagePercent();
            float permanent = MatchBots.body(attacker, store) == null ? 1
                : 1 + Math.clamp(config.extras().botDamagePercent(), -90, 300) / 100f;
            damage.setAmount(damage.getAmount() * permanent * (1 + percent / 100));
        }
    }
}
