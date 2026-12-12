package dev.pvparena.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.asset.builder.BuilderSupport;
import com.hypixel.hytale.server.npc.corecomponents.combat.ActionAttack;
import com.hypixel.hytale.server.npc.corecomponents.combat.builders.BuilderActionAttack;
import com.hypixel.hytale.server.npc.instructions.ExecutionSupport;
import com.hypixel.hytale.server.npc.sensorinfo.InfoProvider;

import dev.pvparena.PvPArenaPlugin;

public final class HunterAttack extends ActionAttack {
    private int cadence;

    private HunterAttack(Builder builder, BuilderSupport support) {
        super(builder, support);
    }

    @Override
    public boolean execute(Ref<EntityStore> actor, ExecutionSupport support, InfoProvider target, double dt, Store<EntityStore> store) {
        cadence = IslandHunters.combatSpeed(store.getComponent(actor, PvPArenaPlugin.instance.hunterStatsType));
        return super.execute(actor, support, target, dt, store);
    }

    @Override
    protected double newAimingTime() {
        return CombatCadence.interval(super.newAimingTime(), cadence);
    }

    @Override
    protected double newAttackPause() {
        return CombatCadence.interval(super.newAttackPause(), cadence);
    }

    public static final class Builder extends BuilderActionAttack {
        @Override
        public ActionAttack build(BuilderSupport support) {
            return new HunterAttack(this, support);
        }
    }
}
