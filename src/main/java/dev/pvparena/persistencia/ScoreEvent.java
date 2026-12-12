package dev.pvparena.persistencia;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

public record ScoreEvent(String description, double points) {
    // Codec setters populate the persisted form, then Pontuacao exposes immutable snapshots.
    static final class Saved {
        static final BuilderCodec<Saved> CODEC = BuilderCodec.builder(Saved.class, Saved::new)
            .append(new KeyedCodec<>("Description", Codec.STRING), (event, text) -> event.description = text, event -> event.description).add()
            .append(new KeyedCodec<>("Points", Codec.DOUBLE), (event, points) -> event.points = points, event -> event.points).add()
            .build();
        String description = "";
        double points;

        Saved() {}

        Saved(ScoreEvent event) {
            description = event.description();
            points = event.points();
        }
    }
}
