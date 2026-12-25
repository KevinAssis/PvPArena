package dev.pvparena.persistencia;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import dev.pvparena.util.L10n;

public record ScoreEvent(String description, double points) {
    public String displayDescription(PlayerRef viewer) {
        if ("Morte".equals(description)) return L10n.text(viewer, "pvp.history.death");
        if (description.startsWith("Abate · ")) {
            return L10n.text(viewer, "pvp.history.kill", description.substring("Abate · ".length()));
        }
        if (description.startsWith("Contrato concluído · ")) {
            return L10n.text(viewer, "pvp.history.contract", description.substring("Contrato concluído · ".length()));
        }
        if (description.startsWith("Corrida · posição ")) {
            return L10n.text(viewer, "pvp.history.race", describeArenaResult(viewer, description.substring("Corrida · posição ".length())));
        }
        if (description.startsWith("Objetivo de arena · ")) {
            String[] parts = description.substring("Objetivo de arena · ".length()).split(" · ", 2);
            String objective = switch (parts[0]) {
                case "Domínio" -> L10n.text(viewer, "pvp.arena.hold");
                case "Artefato" -> L10n.text(viewer, "pvp.arena.artifact");
                default -> parts[0];
            };
            if (parts.length == 2) objective = describeArenaResult(viewer, objective + " · " + parts[1]);
            return L10n.text(viewer, "pvp.history.objective", objective);
        }
        return description;
    }

    // Old saves keep human-readable descriptions. Only translate a team suffix on arena events.
    private static String describeArenaResult(PlayerRef viewer, String detail) {
        int suffix = detail.indexOf(" · Time ");
        if (suffix < 0) return detail;
        return detail.substring(0, suffix) + " · " + L10n.text(viewer, "pvp.team.title", detail.substring(suffix + " · Time ".length()));
    }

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
