package dev.pvparena.world;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.asset.builder.BuilderSupport;
import com.hypixel.hytale.server.npc.corecomponents.movement.BodyMotionMaintainDistance;
import com.hypixel.hytale.server.npc.corecomponents.movement.builders.BuilderBodyMotionMaintainDistance;
import com.hypixel.hytale.server.npc.instructions.ExecutionSupport;
import com.hypixel.hytale.server.npc.movement.Steering;
import com.hypixel.hytale.server.npc.sensorinfo.InfoProvider;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.state.GameManager;

public final class CombatStrafing extends BodyMotionMaintainDistance {
    private double cadence = 1;

    private CombatStrafing(Builder builder, BuilderSupport support) {
        super(builder, support);
    }

    @Override
    public boolean computeSteering(Ref<EntityStore> actor, ExecutionSupport support, InfoProvider target, double dt,
                                   Steering steering, ComponentAccessor<EntityStore> accessor) {
        var plugin = PvPArenaPlugin.instance;
        var hunter = accessor.getComponent(actor, plugin.hunterStatsType);
        int percent = IslandHunters.combatSpeed(hunter);
        if (hunter == null && accessor.getComponent(actor, plugin.botBodyType) != null) {
            percent = GameManager.getConfig(actor.getStore()).extras().botCombatSpeedPercent();
        }
        cadence = CombatCadence.rate(percent);
        return super.computeSteering(actor, support, target, dt, steering, accessor);
    }

    @Override
    protected boolean tickStrafingDelay(double dt) {
        return super.tickStrafingDelay(pauseStrafing ? dt * cadence : dt);
    }

    public static final class Builder extends BuilderBodyMotionMaintainDistance {
        @Override
        public BodyMotionMaintainDistance build(BuilderSupport support) {
            return new CombatStrafing(this, support);
        }
    }
}
