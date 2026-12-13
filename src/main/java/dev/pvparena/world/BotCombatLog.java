package dev.pvparena.world;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.state.GameManager;

/** Opt-in server diagnostics. Never used as an input to combat decisions. */
public final class BotCombatLog {
    private BotCombatLog() {}

    static final class Decisions {
        private Ref<EntityStore> lastTarget;
        private String lastAction;
        private double nextSample;

        void record(Ref<EntityStore> actor, Ref<EntityStore> target, String action, double now) {
            if (target == null && lastTarget == null) return;
            if (target == lastTarget && action.equals(lastAction) && now < nextSample) return;
            lastTarget = target;
            lastAction = action;
            nextSample = now + 1;
            write(actor.getStore(), actor, target, "decision", "action=" + action);
        }
    }

    static void hunterDecision(Ref<EntityStore> actor, Ref<EntityStore> target, String action) {
        write(actor.getStore(), actor, target, "decision", "action=" + action);
    }

    static void gear(Ref<EntityStore> actor, String action, String item) {
        if (GameManager.getConfig(actor.getStore()).extras().botCombatLog()) {
            write(actor.getStore(), actor, null, "gear", "action=" + action + " item=" + item);
        }
    }

    static void attack(Ref<EntityStore> actor, Ref<EntityStore> target, String action) {
        if (GameManager.getConfig(actor.getStore()).extras().botCombatLog()) {
            write(actor.getStore(), actor, target, "attack", "action=" + action);
        }
    }

    public static void death(Store<EntityStore> store, Ref<EntityStore> victim, Damage damage) {
        var source = damage != null && damage.getSource() instanceof Damage.EntitySource entity ? entity.getRef() : null;
        if (isBot(store, victim) || isBot(store, source)) write(store, source, victim, "death", "");
    }

    public static final class Hits extends DamageEventSystem {
        @Override public Query<EntityStore> getQuery() { return EntityStatMap.getComponentType(); }
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getInspectDamageGroup(); }

        @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, Damage damage) {
            if (damage.isCancelled() || !(damage.getSource() instanceof Damage.EntitySource source)
                || !GameManager.getConfig(store).extras().botCombatLog()) return;
            var victim = chunk.getReferenceTo(index);
            var attacker = source.getRef();
            if (!isBot(store, attacker) && !isBot(store, victim)) return;
            if (Boolean.TRUE.equals(damage.getIfPresentMetaObject(Damage.BLOCKED))) {
                write(store, victim, attacker, "block", "remaining=" + damage.getAmount());
            }
            if (damage.getAmount() <= 0) return;
            boolean projectile = source instanceof Damage.ProjectileSource || damage.getCause().isOrInherits(DamageCause.PROJECTILE);
            write(store, attacker, victim, "hit", "projectile=" + projectile + " damage=" + damage.getAmount());
        }
    }

    private static boolean valid(Store<EntityStore> store, Ref<EntityStore> ref) {
        return ref != null && ref.isValid() && ref.getStore() == store;
    }

    private static boolean hunter(Store<EntityStore> store, Ref<EntityStore> ref) {
        return store.getComponent(ref, PvPArenaPlugin.instance.hunterSearchType) != null;
    }

    private static boolean isBot(Store<EntityStore> store, Ref<EntityStore> ref) {
        return valid(store, ref) && (MatchBots.body(ref, store) != null || hunter(store, ref));
    }

    private static String label(Store<EntityStore> store, Ref<EntityStore> ref) {
        if (!valid(store, ref)) return "-";
        var bot = MatchBots.body(ref, store);
        if (bot != null) return "B" + bot.number();
        String type = hunter(store, ref) ? "H" : store.getComponent(ref, PlayerRef.getComponentType()) != null ? "P" : "N";
        return type + ref.getIndex();
    }

    private static float health(Store<EntityStore> store, Ref<EntityStore> ref) {
        var stats = valid(store, ref) ? store.getComponent(ref, EntityStatMap.getComponentType()) : null;
        var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        return hp == null ? -1 : hp.get();
    }

    static void rune(Ref<EntityStore> actor, String effect, float before, float after, float corrected) {
        if (GameManager.getConfig(actor.getStore()).extras().botCombatLog()) {
            write(actor.getStore(), actor, null, "rune", "effect=" + effect + " manaBefore=" + before
                + " manaAfter=" + after + " corrected=" + corrected);
        }
    }

    static void teamwork(Ref<EntityStore> actor, Ref<EntityStore> ally, String action) {
        write(actor.getStore(), actor, ally, "team", "action=" + action);
    }

    private static void write(Store<EntityStore> store, Ref<EntityStore> actor, Ref<EntityStore> target,
                              String event, String details) {
        var from = valid(store, actor) ? store.getComponent(actor, TransformComponent.getComponentType()) : null;
        var to = valid(store, target) ? store.getComponent(target, TransformComponent.getComponentType()) : null;
        double distance = from == null || to == null ? -1 : Math.round(100 * from.getPosition().distance(to.getPosition())) / 100.;
        var hand = from == null ? null : InventoryComponent.getItemInHand(store, actor);
        var world = store.getExternalData().getWorld();
        PvPArenaPlugin.instance.getLogger().atInfo().log("PvPCombat %s",
            "match=" + GameManager.getConfig(store).matchId() + " tick=" + world.getTick() + " event=" + event
            + " actor=" + label(store, actor) + " target=" + label(store, target) + " distance=" + distance
            + " hp=" + health(store, actor) + " targetHp=" + health(store, target)
            + " hand=" + (ItemStack.isEmpty(hand) ? "-" : hand.getItemId()) + " " + details);
    }
}
