package dev.pvparena;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.builtin.crafting.system.BenchSystems;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.event.events.player.DrainPlayerFromWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.AddWorldEvent;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hypixel.hytale.server.core.universe.world.worldmap.markers.providers.OtherPlayersMarkerProvider;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.event.events.player.RemovedPlayerFromWorldEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.events.ChunkPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;

import dev.pvparena.commands.IslandsCommand;
import dev.pvparena.commands.HistoryCommand;
import dev.pvparena.world.MatchNetwork;
import dev.pvparena.commands.StandingsCommand;
import dev.pvparena.commands.MenuCommand;
import dev.pvparena.commands.VoteCommand;
import dev.pvparena.events.DeathListener;
import dev.pvparena.events.DamageModifier;
import dev.pvparena.persistencia.Pontuacao;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.state.GameManager;
import dev.pvparena.state.MatchHistory;
import dev.pvparena.state.MatchTeams;
import dev.pvparena.world.BotCombatLog;
import dev.pvparena.world.MatchBots;
import dev.pvparena.world.IslandHunters;
import dev.pvparena.world.HunterAttack;
import dev.pvparena.world.CombatStrafing;
import dev.pvparena.state.ArenaRace;
import dev.pvparena.ui.Hud;
import dev.pvparena.world.ArenaCatalog;
import dev.pvparena.world.ArenaProtection;
import dev.pvparena.world.IslandWorldProvider;
import dev.pvparena.world.IslandProcessingBench;
import dev.pvparena.world.IslandRecovery;
import dev.pvparena.world.IslandSpawns;
import dev.pvparena.world.IslandCreatures;
import dev.pvparena.world.IslandFall;
import dev.pvparena.world.IslandHuntGuide;
import dev.pvparena.world.HuntContracts;
import dev.pvparena.world.FieldGuidepost;
import dev.pvparena.world.IslandMobility;
import dev.pvparena.world.IslandTransit;
import dev.pvparena.world.TransitCrystal;
import dev.pvparena.world.IslandRouteMarkers;
import com.hypixel.hytale.server.npc.AllNPCsLoadedEvent;
import com.hypixel.hytale.server.npc.NPCPlugin;
import dev.pvparena.world.IslandTerrainReset;
import com.hypixel.hytale.server.core.asset.type.gameplay.respawn.RespawnController;
import dev.pvparena.world.WorkshopCombat;
import dev.pvparena.world.PotionLoot;

public class PvPArenaPlugin extends JavaPlugin {

    public static PvPArenaPlugin instance;
    public ComponentType<EntityStore, Pontuacao> pontuacaoComponent;
    public ResourceType<EntityStore, PvPConfig> pvpConfigType;
    public ResourceType<EntityStore, ArenaCatalog> arenaCatalogType;
    public ResourceType<EntityStore, ArenaRace> arenaRaceType;
    public ResourceType<EntityStore, MatchBots> botRosterType;
    public ComponentType<EntityStore, MatchBots.Body> botBodyType;
    public ComponentType<EntityStore, IslandHunters.Search> hunterSearchType;
    public ComponentType<EntityStore, IslandHunters.Stats> hunterStatsType;
    public ComponentType<EntityStore, dev.pvparena.world.IslandEncounters.Guardian> guardianType;
    public ResourceType<EntityStore, dev.pvparena.world.IslandEncounters> encountersType;
    public ResourceType<EntityStore, MatchHistory> historyType;
    public ResourceType<EntityStore, MatchTeams> teamsType;
    public ComponentType<EntityStore, IslandFall.Resistance> islandFallResistance;
    public ComponentType<EntityStore, IslandMobility.State> mobilityState;
    private ComponentType<EntityStore, WorkshopCombat.ProtectedLaunch> protectedLaunch;
    private final IslandRecovery islandRecovery = new IslandRecovery();
    private boolean replacedBenchTick;

    public PvPArenaPlugin(@Nonnull JavaPluginInit init) {
        super(init);
        instance = this;
    }

    @Override
    public void start() {
        if (ChunkStore.REGISTRY.hasSystemClass(BenchSystems.ProcessingBenchTick.class)) {
            this.getChunkStoreRegistry().registerSystem(new IslandProcessingBench());
            ChunkStore.REGISTRY.unregisterSystem(BenchSystems.ProcessingBenchTick.class);
            replacedBenchTick = true;
        }
        this.getEntityStoreRegistry().registerSystem(new DeathListener());
        this.getEntityStoreRegistry().registerSystem(new DamageModifier());
        this.getEntityStoreRegistry().registerSystem(new ArenaRace.Clock());
        this.getEntityStoreRegistry().registerSystem(new MatchNetwork());
        this.getEntityStoreRegistry().registerSystem(new MatchBots.Clock());
        this.getEntityStoreRegistry().registerSystem(new MatchBots.Retaliation());
        this.getEntityStoreRegistry().registerSystem(new BotCombatLog.Hits());
        this.getEntityStoreRegistry().registerSystem(new MatchBots.PreserveOnUnload());
        getEntityStoreRegistry().registerSystem(new IslandHunters.Brain());
        getEntityStoreRegistry().registerSystem(new IslandHunters.FilterDamage());
        this.getEntityStoreRegistry().registerSystem(new dev.pvparena.world.IslandEncounters.Clock());
        this.getEntityStoreRegistry().registerSystem(new dev.pvparena.world.IslandEncounters.Contribution());
        this.getEntityStoreRegistry().registerSystem(new IslandCreatures.Spawn());
        this.getEntityStoreRegistry().registerSystem(new IslandCreatures.Filter());
        this.getEntityStoreRegistry().registerSystem(new IslandFall.Wrap(islandFallResistance));
        this.getEntityStoreRegistry().registerSystem(new IslandFall.Filter(islandFallResistance));
        this.getEntityStoreRegistry().registerSystem(new IslandTransit.Combat());
        this.getEntityStoreRegistry().registerSystem(new ArenaProtection.Break());
        this.getEntityStoreRegistry().registerSystem(new PotionLoot.Drop());
        this.getEntityStoreRegistry().registerSystem(new PotionLoot.Resistance());
        this.getEntityStoreRegistry().registerSystem(new ArenaProtection.Damage());
        this.getEntityStoreRegistry().registerSystem(new ArenaProtection.Place());
        this.getEntityStoreRegistry().registerSystem(new WorkshopCombat.CaptureLaunch(protectedLaunch));
        this.getEntityStoreRegistry().registerSystem(new WorkshopCombat.Filter(protectedLaunch));
    }

    @Override
    protected void shutdown() {
        MatchNetwork.stop();
        if (replacedBenchTick && HytaleServer.get().getShutdownReason() == null && !ChunkStore.REGISTRY.isShutdown()) {
            ChunkStore.REGISTRY.unregisterSystem(IslandProcessingBench.class);
            ChunkStore.REGISTRY.registerSystem(new BenchSystems.ProcessingBenchTick(
                ProcessingBenchBlock.getComponentType(), BenchBlock.getComponentType()));
            replacedBenchTick = false;
        }
    }

    @Override
    protected void setup() {
        NPCPlugin.get().registerCoreComponentType("PvPHunterAttack", HunterAttack.Builder::new);
        NPCPlugin.get().registerCoreComponentType("PvPCombatStrafing", CombatStrafing.Builder::new);
        getCodecRegistry(Interaction.CODEC).register("PvPMerchantTrade", dev.pvparena.world.IslandMerchantTrade.class, dev.pvparena.world.IslandMerchantTrade.CODEC);
        getCodecRegistry(Interaction.CODEC).register("PvPBotHookImpact", dev.pvparena.world.BotHookshot.class, dev.pvparena.world.BotHookshot.CODEC);
        getCodecRegistry(Interaction.CODEC).register("PvPTransitCrystal", TransitCrystal.class, TransitCrystal.CODEC);
        getCodecRegistry(Interaction.CODEC).register("PvPFieldGuidepost", FieldGuidepost.class, FieldGuidepost.CODEC);
        getCodecRegistry(RespawnController.CODEC).register("PvPIslandRespawn", IslandSpawns.Respawn.class, IslandSpawns.Respawn.CODEC);
        getCodecRegistry(IWorldGenProvider.CODEC).register(
            IslandWorldProvider.ID, IslandWorldProvider.class, IslandWorldProvider.CODEC);

        pontuacaoComponent = this.getEntityStoreRegistry().registerComponent(
            Pontuacao.class,
            "dev.pvparena.persistencia.Pontuacao",
            Pontuacao.CODEC
        );

        pvpConfigType = this.getEntityStoreRegistry().registerResource(
            PvPConfig.class,
            "PvPConfig",
            PvPConfig.CODEC
        );

        islandFallResistance = this.getEntityStoreRegistry().registerComponent(IslandFall.Resistance.class, IslandFall.Resistance::new);
        mobilityState = this.getEntityStoreRegistry().registerComponent(IslandMobility.State.class, IslandMobility.State::new);
        protectedLaunch = this.getEntityStoreRegistry().registerComponent(
            WorkshopCombat.ProtectedLaunch.class, WorkshopCombat.ProtectedLaunch::new);
        arenaRaceType = this.getEntityStoreRegistry().registerResource(ArenaRace.class, "PvPArenaRace", ArenaRace.CODEC);
        botRosterType = getEntityStoreRegistry().registerResource(MatchBots.class, "PvPBots", MatchBots.CODEC);
        encountersType = getEntityStoreRegistry().registerResource(dev.pvparena.world.IslandEncounters.class, "PvPEncounters", dev.pvparena.world.IslandEncounters.CODEC);
        guardianType = getEntityStoreRegistry().registerComponent(dev.pvparena.world.IslandEncounters.Guardian.class, dev.pvparena.world.IslandEncounters.Guardian::new);
        botBodyType = getEntityStoreRegistry().registerComponent(MatchBots.Body.class, MatchBots.Body::new);
        hunterSearchType = getEntityStoreRegistry().registerComponent(IslandHunters.Search.class, IslandHunters.Search::new);
        hunterStatsType = getEntityStoreRegistry().registerComponent(IslandHunters.Stats.class, "PvPHunterStats", IslandHunters.Stats.CODEC);
        historyType = getEntityStoreRegistry().registerResource(MatchHistory.class, "PvPMatchHistory", MatchHistory.CODEC);
        getEntityStoreRegistry().registerSystem(new MatchHistory.Capture());
        teamsType = getEntityStoreRegistry().registerResource(MatchTeams.class, "PvPTeams", MatchTeams.CODEC);
        getCommandRegistry().registerCommand(new MatchTeams.Command());
        getCommandRegistry().registerCommand(new StandingsCommand());
        MatchNetwork.setup(this);
        arenaCatalogType = this.getEntityStoreRegistry().registerResource(ArenaCatalog.class, "PvPArenas", ArenaCatalog.CODEC);

        this.getEventRegistry().registerGlobal(AllNPCsLoadedEvent.class, event -> IslandCreatures.refreshCatalog());
        this.getEventRegistry().registerGlobal(ChunkPreLoadProcessEvent.class, ArenaCatalog::onChunkLoad);
        this.getEventRegistry().registerGlobal(PlayerReadyEvent.class, this::onPlayerReady);
        this.getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, this::onPlayerDisconnect);
        this.getEventRegistry().registerGlobal(AddWorldEvent.class, event -> {
            var world = event.getWorld();
            if (IslandTerrainReset.supports(world)) {
                // Older island templates marked the entire world for deletion on removal.
                var settings = world.getWorldConfig();
                if (settings.isDeleteOnRemove() || settings.isDeleteOnUniverseStart()) {
                    settings.setDeleteOnRemove(false);
                    settings.setDeleteOnUniverseStart(false);
                    settings.markChanged();
                }
                world.getWorldMapManager().getMarkerProviders().remove("playerIcons", OtherPlayersMarkerProvider.INSTANCE);
                world.getWorldMapManager().addMarkerProvider("pvpRoute", new IslandRouteMarkers(world));
            }
        });
        this.getEventRegistry().registerAsyncGlobal(EventPriority.LAST, DrainPlayerFromWorldEvent.class,
            pending -> pending.thenApply(islandRecovery::onDrain));
        this.getEventRegistry().registerGlobal(RemoveWorldEvent.class, islandRecovery::onRemove);
        this.getEventRegistry().registerGlobal(RemovedPlayerFromWorldEvent.class, event -> {
            MatchNetwork.leave(event.getHolder().getComponent(PlayerRef.getComponentType()));
            var world = event.getWorld();
            if (world.isAlive()) world.execute(() -> Hud.refresh(world));
        });
        this.getCommandRegistry().registerCommand(new MenuCommand());
        this.getCommandRegistry().registerCommand(new VoteCommand());
        this.getCommandRegistry().registerCommand(new IslandsCommand());
        this.getCommandRegistry().registerCommand(new IslandMobility.Launch());
        this.getCommandRegistry().registerCommand(new IslandTransit.Travel());
        this.getCommandRegistry().registerCommand(new IslandHuntGuide());
        this.getCommandRegistry().registerCommand(new HuntContracts());
        this.getCommandRegistry().registerCommand(new HistoryCommand());
    }

    public void onPlayerReady(PlayerReadyEvent event) {
        Player player = event.getPlayer();

        Ref<EntityStore> ref = event.getPlayerRef();
        if (ref == null || !ref.isValid()) {
            return;
        }

        PlayerRef playerRef = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            return;
        }

        Hud hud = new Hud(playerRef);
        player.getHudManager().addCustomHud(playerRef, hud);
        var world = ref.getStore().getExternalData().getWorld();
        if (IslandTerrainReset.supports(world)) {
            IslandSpawns.install(world);
            IslandSpawns.protectInitialSpawn(world, ref);
            IslandMobility.giveCrystal(ref.getStore(), ref);
        }
        Hud.refresh(world);

        // Se a partida está em andamento, o jogador que entra neste instante também joga em Adventure.
        PvPConfig config = ref.getStore().getResource(PvPConfig.getPvpConfigType());
        GameManager.applyEffects(ref, ref.getStore(), config);
        if (config.iniciado()) {
            IslandSpawns.placeLateJoin(world, ref.getStore(), ref);
            Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        }
    }

    public void onPlayerDisconnect(PlayerDisconnectEvent event) {
        PlayerRef playerRef = event.getPlayerRef();
        if (playerRef == null) {
            return;
        }

        Hud.forget(playerRef.getUuid());
        GameManager.clearVoteFor(playerRef.getUuid());
    }
}
