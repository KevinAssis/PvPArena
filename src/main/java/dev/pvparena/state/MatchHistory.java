package dev.pvparena.state;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;

/** Only disconnected humans need a copy. The bot roster survives death and the end of the match. */
public final class MatchHistory implements Resource<EntityStore> {
    public static final BuilderCodec<MatchHistory> CODEC = BuilderCodec.builder(MatchHistory.class, MatchHistory::new)
        .append(new KeyedCodec<>("Players", ArrayCodec.ofBuilderCodec(Saved.CODEC, Saved[]::new)),
            (h, rows) -> {
                for (var row : rows) if (row.id != null && row.score != null) {
                    h.departed.put(row.id, new Participant(row.id, row.name, row.score));
                }
            }, h -> h.departed.values().stream().map(Saved::new).toArray(Saved[]::new)).add().build();

    private static final class Saved {
        static final BuilderCodec<Saved> CODEC = BuilderCodec.builder(Saved.class, Saved::new)
            .append(new KeyedCodec<>("Id", Codec.UUID_STRING), (p, v) -> p.id = v, p -> p.id).add()
            .append(new KeyedCodec<>("Name", Codec.STRING), (p, v) -> p.name = v, p -> p.name).add()
            .append(new KeyedCodec<>("Score", Pontuacao.CODEC), (p, v) -> p.score = v, p -> p.score).add().build();

        UUID id;
        String name = "";
        Pontuacao score;

        Saved() {}
        Saved(Participant p) { id = p.id; name = p.name; score = p.score; }
    }

    public record Participant(UUID id, String name, Pontuacao score) {}

    private final Map<UUID, Participant> departed = new HashMap<>();

    public static MatchHistory get(Store<EntityStore> store) {
        return store.getResource(PvPArenaPlugin.instance.historyType);
    }

    void clear() { departed.clear(); }

    void remember(UUID id, String name, Pontuacao score) {
        departed.put(id, new Participant(id, name, (Pontuacao) score.clone()));
    }

    public List<Participant> participants(Store<EntityStore> store, PvPConfig config) {
        var live = new ArrayList<Participant>();
        for (var competitor : Competitor.list(store)) {
            live.add(new Participant(competitor.id(), competitor.name(), competitor.score(store, config, false)));
        }
        return combine(config.matchId(), live);
    }

    List<Participant> combine(UUID match, List<Participant> live) {
        var all = new HashMap<UUID, Participant>();
        if (match != null) {
            for (var p : departed.values()) if (match.equals(p.score.matchId())) all.put(p.id, p);
        }
        for (var p : live) {
            if (p.score != null && match != null && match.equals(p.score.matchId())) all.put(p.id, p);
            else all.putIfAbsent(p.id, new Participant(p.id, p.name, null));
        }
        return all.values().stream().sorted(Comparator.comparing(Participant::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Participant::id)).toList();
    }

    @Override public MatchHistory clone() {
        var copy = new MatchHistory();
        for (var p : departed.values()) copy.remember(p.id, p.name, p.score);
        return copy;
    }

    public static final class Capture extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() {
            return Query.and(PlayerRef.getComponentType(), Pontuacao.getComponentType());
        }

        @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason reason, Store<EntityStore> store,
                                            CommandBuffer<EntityStore> buffer) {}

        @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason reason, Store<EntityStore> store,
                                             CommandBuffer<EntityStore> buffer) {
            var player = store.getComponent(ref, PlayerRef.getComponentType());
            var score = GameManager.getScore(ref, store, GameManager.getConfig(store));
            if (score != null && score.matchId() != null) get(store).remember(player.getUuid(), player.getUsername(), score);
        }
    }
}
