package dev.pvparena.state;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.util.L10n;
import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.PvPConfig;

public final class MatchTeams implements Resource<EntityStore> {
    public static final BuilderCodec<MatchTeams> CODEC = BuilderCodec.builder(MatchTeams.class, MatchTeams::new)
        .append(new KeyedCodec<>("Match", Codec.UUID_STRING), (t, v) -> t.match = v, t -> t.match).add()
        .append(new KeyedCodec<>("Members", ArrayCodec.ofBuilderCodec(Member.CODEC, Member[]::new)),
            (t, v) -> { for (var m : v) t.members.put(m.id, m); }, t -> t.members.values().toArray(Member[]::new)).add()
        .append(new KeyedCodec<>("Choices", ArrayCodec.ofBuilderCodec(Member.CODEC, Member[]::new)),
            (t, v) -> { for (var m : v) t.choices.put(m.id, m); }, t -> t.choices.values().toArray(Member[]::new)).add()
        .build();

    private static final class Member {
        static final BuilderCodec<Member> CODEC = BuilderCodec.builder(Member.class, Member::new)
            .append(new KeyedCodec<>("ID", Codec.UUID_STRING), (m, v) -> m.id = v, m -> m.id).add()
            .append(new KeyedCodec<>("Team", Codec.INTEGER), (m, v) -> m.team = v, m -> m.team).add()
            .append(new KeyedCodec<>("Total", Codec.DOUBLE), (m, v) -> m.total = v, m -> m.total).add().build();

        UUID id;
        int team;
        double total;
        Member() {}
        Member(UUID id, int team) { this.id = id; this.team = team; }
        Member copy() { var copy = new Member(id, team); copy.total = total; return copy; }
    }

    private final Map<UUID, Member> choices = new HashMap<>();
    private final Map<UUID, Member> members = new HashMap<>();
    private UUID match;

    public record TeamScore(int number, double score, int members) {
        public String name() { return nameOf(number); }
    }

    public enum ArenaPolicy { INDIVIDUAL, BEST, SUM }

    public static MatchTeams get(Store<EntityStore> store) {
        return store.getResource(PvPArenaPlugin.instance.teamsType);
    }

    public static boolean enabled(PvPConfig config) {
        return "AUTO".equals(config.extras().teamMode()) || "CHOICE".equals(config.extras().teamMode());
    }

    static ArenaPolicy arenaPolicy(PvPConfig config) {
        if (!enabled(config)) return ArenaPolicy.INDIVIDUAL;
        return switch (config.extras().teamArena()) {
            case "BEST" -> ArenaPolicy.BEST;
            case "SUM" -> ArenaPolicy.SUM;
            default -> ArenaPolicy.INDIVIDUAL;
        };
    }

    public static boolean allies(Store<EntityStore> store, PvPConfig config, Ref<EntityStore> first, Ref<EntityStore> second) {
        if (!config.iniciado() || !enabled(config)) return false;
        var teams = get(store);
        int a = teams.team(Competitor.idOf(first, store));
        return a != 0 && a == teams.team(Competitor.idOf(second, store));
    }

    public int team(UUID id) {
        var member = members.get(id);
        return member == null ? 0 : member.team;
    }

    public static String nameOf(int number) { return "Time " + number; }

    public void begin(Store<EntityStore> store, PvPConfig config) {
        members.clear();
        match = config.matchId();
        if (!enabled(config)) return;
        var players = new ArrayList<>(store.getExternalData().getWorld().getPlayerRefs());
        java.util.Collections.shuffle(players);
        if ("CHOICE".equals(config.extras().teamMode())) {
            for (var player : players) {
                var choice = choices.get(player.getUuid());
                if (choice != null && choice.team > 0 && choice.team <= config.extras().teamCount()) {
                    members.put(player.getUuid(), new Member(player.getUuid(), choice.team));
                }
            }
        }
        for (var player : players) enroll(player.getUuid(), config);
        for (var player : players) player.sendMessage(L10n.message("pvp.command.team.assigned").param("team", team(player.getUuid())));
    }

    public void enroll(UUID id, PvPConfig config) {
        if (!enabled(config) || members.containsKey(id)) return;
        Map<Integer, Integer> sizes = new HashMap<>();
        for (var member : members.values()) sizes.merge(member.team, 1, Integer::sum);
        int chosen = 1;
        for (int i = 1; i <= config.extras().teamCount(); i++) {
            if (sizes.getOrDefault(i, 0) < sizes.getOrDefault(chosen, 0)) chosen = i;
            if (!sizes.containsKey(i)) break;
        }
        members.put(id, new Member(id, chosen));
    }

    public List<TeamScore> standings(Store<EntityStore> store, PvPConfig config, List<Competitor> competitors) {
        if (!Objects.equals(match, config.matchId())) begin(store, config);
        for (var competitor : competitors) {
            enroll(competitor.id(), config);
            var member = members.get(competitor.id());
            if (member != null) member.total = GameManager.totalScore(competitor.score(store, config, false), config);
        }
        var totals = new HashMap<Integer, double[]>();
        for (var member : members.values()) {
            var team = totals.computeIfAbsent(member.team, i -> new double[2]);
            team[0] += member.total;
            team[1]++;
        }
        return totals.entrySet().stream()
            .map(entry -> new TeamScore(entry.getKey(), entry.getValue()[0] / (config.extras().teamMean() ? entry.getValue()[1] : 1),
                (int) entry.getValue()[1]))
            .sorted(Comparator.comparingDouble(TeamScore::score).reversed().thenComparingInt(TeamScore::number)).toList();
    }

    @Override public MatchTeams clone() {
        var copy = new MatchTeams();
        copy.match = match;
        choices.forEach((id, member) -> copy.choices.put(id, member.copy()));
        members.forEach((id, member) -> copy.members.put(id, member.copy()));
        return copy;
    }

    public static final class Command extends AbstractCommand {
        private final RequiredArg<Integer> number = withRequiredArg("numero", "server.pvp.command.arg.teamNumber", ArgTypes.INTEGER);

        public Command() {
            super("pvptime", "server.pvp.command.pvptime.description");
            addAliases("pvpteam");
            requireNoPermission();
        }

        @Override protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {
            if (!context.isPlayer()) return CompletableFuture.completedFuture(null);
            var ref = context.senderAsPlayerRef();
            if (ref == null || !ref.isValid()) return CompletableFuture.completedFuture(null);
            var store = ref.getStore();
            return CompletableFuture.runAsync(() -> {
                if (!ref.isValid() || ref.getStore() != store) return;
                var config = GameManager.getConfig(store);
                int team = context.get(number);
                var player = store.getComponent(ref, PlayerRef.getComponentType());
                if (player == null) return;
                if (!"CHOICE".equals(config.extras().teamMode()) || config.iniciado()) {
                    context.sendMessage(L10n.message("pvp.command.team.unavailable"));
                } else if (team < 1 || team > config.extras().teamCount()) {
                    context.sendMessage(L10n.message("pvp.command.team.range").param("count", config.extras().teamCount()));
                } else {
                    get(store).choices.put(player.getUuid(), new Member(player.getUuid(), team));
                    context.sendMessage(L10n.message("pvp.command.team.selected").param("team", team));
                }
            }, store.getExternalData().getWorld());
        }
    }
}
