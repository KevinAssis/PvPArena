package dev.pvparena.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3dc;

import dev.pvparena.util.L10n;

public final class Wayfinding {
    private static final String[] DIRECTIONS = {
        "pvp.wayfinding.ahead", "pvp.wayfinding.aheadRight", "pvp.wayfinding.right", "pvp.wayfinding.behindRight",
        "pvp.wayfinding.behind", "pvp.wayfinding.behindLeft", "pvp.wayfinding.left", "pvp.wayfinding.aheadLeft"
    };

    private Wayfinding() {}

    public static float yaw(Store<EntityStore> store, Ref<EntityStore> ref, TransformComponent transform) {
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        return head == null ? transform.getRotation().yaw() : head.getRotation().yaw();
    }

    public static String describe(Vector3dc position, Vector3dc target, float yaw, PlayerRef player, String name, String arrival) {
        double dx = target.x() - position.x(), dy = target.y() - position.y(), dz = target.z() - position.z();
        String height = dy >= 2 ? L10n.text(player, "pvp.wayfinding.above") : dy <= -2 ? L10n.text(player, "pvp.wayfinding.below") : "";
        String distance = L10n.text(player, "pvp.wayfinding.distance", Math.round(target.distance(position)));
        if (dx * dx + dz * dz < 1) return (height.isEmpty() ? arrival : name + " " + height) + " · " + distance;
        if (!Float.isFinite(yaw)) return height.isEmpty() ? distance : height + " · " + distance;

        // Hytale uses -Z as forward and turns toward -X as yaw increases.
        double angle = Math.atan2(dx, -dz) + yaw;
        int sector = Math.floorMod((int) Math.round(angle / (Math.PI / 4)), DIRECTIONS.length);
        return L10n.text(player, DIRECTIONS[sector]) + (height.isEmpty() ? "" : " · " + height) + " · " + distance;
    }
}
