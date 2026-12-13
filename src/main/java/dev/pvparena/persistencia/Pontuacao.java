package dev.pvparena.persistencia;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;
import lombok.Data;

@Data
public class Pontuacao implements Component<EntityStore> {

    public static final BuilderCodec<Pontuacao> CODEC = BuilderCodec.builder(
        Pontuacao.class,
        Pontuacao::new
    )
    .append(
        new KeyedCodec<>(
            "Kills", Codec.INTEGER
        ),
        (data, value) -> data.kills = value,
        data -> data.kills
    )
    .add()
    .append(
        new KeyedCodec<>(
            "Deaths", Codec.INTEGER
        ),
        (data, value) -> data.deaths = value,
        data -> data.deaths
    )
    .add()
    .append(new KeyedCodec<>("CreatureAdjustment", Codec.DOUBLE), Pontuacao::creatureAdjustment, Pontuacao::creatureAdjustment).add()
    .append(new KeyedCodec<>("RacePoints", Codec.INTEGER), Pontuacao::racePoints, Pontuacao::racePoints).add()
    .append(new KeyedCodec<>("EffectKills", Codec.INTEGER), Pontuacao::effectKills, Pontuacao::effectKills).add()
    .append(new KeyedCodec<>("EffectDeaths", Codec.INTEGER), Pontuacao::effectDeaths, Pontuacao::effectDeaths).add()
    .append(new KeyedCodec<>("MatchId", Codec.UUID_STRING), Pontuacao::matchId, Pontuacao::matchId).add()
    .append(new KeyedCodec<>("BonusPoints", Codec.DOUBLE), Pontuacao::bonusPoints, Pontuacao::bonusPoints).add()
    .append(new KeyedCodec<>("HuntTarget", Codec.STRING), Pontuacao::huntTarget, Pontuacao::huntTarget).add()
    .append(new KeyedCodec<>("HuntProgress", Codec.INTEGER), Pontuacao::huntProgress, Pontuacao::huntProgress).add()
    .append(new KeyedCodec<>("History", ArrayCodec.ofBuilderCodec(ScoreEvent.Saved.CODEC, ScoreEvent.Saved[]::new)),
        (score, rows) -> {
            for (var row : rows) score.record(row.description, row.points);
        },
        score -> score.history.stream().map(ScoreEvent.Saved::new).toArray(ScoreEvent.Saved[]::new)).add()
    .build();

    private int kills;
    private int deaths;
    private double creatureAdjustment;
    private int racePoints;
    private int effectKills;
    private int effectDeaths;
    private UUID matchId;
    private double bonusPoints;
    private String huntTarget = "";
    private int huntProgress;
    private final List<ScoreEvent> history = new ArrayList<>();

    public void record(String description, double points) {
        history.add(new ScoreEvent(description, points));
    }

    public int eventCount() { return history.size(); }

    public List<ScoreEvent> recentEvents(int offset, int count) {
        int end = Math.max(0, history.size() - offset);
        return List.copyOf(history.subList(Math.max(0, end - count), end).reversed());
    }

    public List<ScoreEvent> events() {
        return List.copyOf(history);
    }

    public void reset(UUID matchId) {
        this.matchId = matchId;
        kills = 0;
        creatureAdjustment = 0;
        deaths = 0;
        racePoints = 0;
        effectKills = 0;
        effectDeaths = 0;
        bonusPoints = 0;
        huntTarget = "";
        huntProgress = 0;
        history.clear();
    }

    @Override
    public Component<EntityStore> clone() {
        Pontuacao clone = new Pontuacao();
        clone.kills = this.kills;
        clone.deaths = this.deaths;
        clone.creatureAdjustment = creatureAdjustment;
        clone.racePoints = racePoints;
        clone.effectKills = effectKills;
        clone.effectDeaths = effectDeaths;
        clone.matchId = matchId;
        clone.bonusPoints = bonusPoints;
        clone.huntTarget = huntTarget;
        clone.huntProgress = huntProgress;
        clone.history.addAll(history);
        return clone;
    }

    public static ComponentType<EntityStore, Pontuacao> getComponentType() {
        return PvPArenaPlugin.instance.pontuacaoComponent;
    }

    interface EqualHashCodeClone extends Component<EntityStore> {
        @Override
        boolean equals(Object obj);

        @Override
        int hashCode();

        Component<EntityStore> clone();
    }
}
