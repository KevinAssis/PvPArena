package dev.pvparena.state;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.world.MatchBots;

public record Competitor(UUID id, String name, Ref<EntityStore> ref, PlayerRef player, MatchBots.Bot bot) {
    public static boolean belongs(Ref<EntityStore> ref, Store<EntityStore> store) {
        return ref != null && ref.isValid() && ref.getStore() == store
            && (store.getComponent(ref, PlayerRef.getComponentType()) != null || MatchBots.body(ref, store) != null);
    }

    public static UUID idOf(Ref<EntityStore> ref, Store<EntityStore> store) {
        var player = store.getComponent(ref, PlayerRef.getComponentType());
        if (player != null) return player.getUuid();
        var bot = MatchBots.body(ref, store);
        return bot == null ? null : bot.id();
    }

    public static String nameOf(Ref<EntityStore> ref, Store<EntityStore> store) {
        var player = store.getComponent(ref, PlayerRef.getComponentType());
        if (player != null) return player.getUsername();
        return MatchBots.body(ref, store).name();
    }

    public static List<Competitor> list(Store<EntityStore> store) {
        var list = new ArrayList<Competitor>();
        for (var player : store.getExternalData().getWorld().getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) {
                list.add(new Competitor(player.getUuid(), player.getUsername(), ref, player, null));
            }
        }
        for (var bot : MatchBots.get(store).bots()) {
            list.add(new Competitor(bot.id(), bot.name(), bot.ref(), null, bot));
        }
        return list;
    }

    public boolean present() {
        return ref != null && ref.isValid();
    }

    public Pontuacao score(Store<EntityStore> store, PvPConfig config, boolean initialize) {
        if (bot != null) return bot.score();
        if (!initialize) return GameManager.getScore(ref, store, config);
        var score = store.ensureAndGetComponent(ref, Pontuacao.getComponentType());
        if (!java.util.Objects.equals(config.matchId(), score.matchId())) score.reset(config.matchId());
        return score;
    }

    public void tell(String text) {
        if (player != null) player.sendMessage(Message.raw(text));
    }
}
