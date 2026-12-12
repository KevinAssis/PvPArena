package dev.pvparena.world;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.asset.util.ColorParseUtil;
import com.hypixel.hytale.server.core.codec.ProtocolCodecs;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;

public final class IslandWorldProvider implements IWorldGenProvider {
    public static final String ID = "PvPIslands";
    public static final BuilderCodec<IslandWorldProvider> CODEC = BuilderCodec.builder(
        IslandWorldProvider.class, IslandWorldProvider::new
    )
        .append(new KeyedCodec<>("LaunchStations", Codec.BOOLEAN), (p, v) -> p.launchStations = v, p -> p.launchStations).add()
        .append(new KeyedCodec<>("FastTravel", Codec.BOOLEAN), (p, v) -> p.fastTravel = v, p -> p.fastTravel).add()
        .append(new KeyedCodec<>("TransitMapMarkers", Codec.BOOLEAN), (p, v) -> p.transitMapMarkers = v, p -> p.transitMapMarkers).add()
        .append(new KeyedCodec<>("Guideposts", Codec.BOOLEAN), (p, v) -> p.guideposts = v, p -> p.guideposts).add()
        .append(new KeyedCodec<>("ShortcutChance", Codec.DOUBLE), (p, v) -> p.shortcutChance = v, p -> p.shortcutChance).add()
        .append(new KeyedCodec<>("ShortcutGap", Codec.INTEGER), (p, v) -> p.shortcutGap = v, p -> p.shortcutGap).add()
        .append(new KeyedCodec<>("ArenaMapMarkers", Codec.BOOLEAN), (p, v) -> p.arenaMapMarkers = v, p -> p.arenaMapMarkers).add()
        .append(new KeyedCodec<>("WorkshopMapMarkers", Codec.BOOLEAN), (p, v) -> p.workshopMapMarkers = v, p -> p.workshopMapMarkers).add()
        .append(new KeyedCodec<>("TravelRange", Codec.INTEGER), (p, v) -> p.travelRange = v, p -> p.travelRange).add()
        .append(new KeyedCodec<>("TravelWait", Codec.INTEGER), (p, v) -> p.travelWait = v, p -> p.travelWait).add()
        .append(new KeyedCodec<>("TravelCooldown", Codec.INTEGER), (p, v) -> p.travelCooldown = v, p -> p.travelCooldown).add()
        .append(new KeyedCodec<>("StationFrequency", Codec.DOUBLE), (p, v) -> p.stationFrequency = v, p -> p.stationFrequency).add()
        .append(new KeyedCodec<>("LaunchUpward", Codec.DOUBLE), (p, v) -> p.launchUpward = v, p -> p.launchUpward).add()
        .append(new KeyedCodec<>("LaunchForward", Codec.DOUBLE), (p, v) -> p.launchForward = v, p -> p.launchForward).add()
        .append(new KeyedCodec<>("NaturalDistribution", Codec.BOOLEAN), (p, v) -> p.naturalDistribution = v, p -> p.naturalDistribution).add()
        .append(new KeyedCodec<>("IslandSupportChance", Codec.DOUBLE), (p, v) -> p.islandSupportChance = v, p -> p.islandSupportChance).add()
        .append(new KeyedCodec<>("MazeSupportChance", Codec.DOUBLE), (p, v) -> p.mazeSupportChance = v, p -> p.mazeSupportChance).add()
        .append(new KeyedCodec<>("MinIslandGap", Codec.INTEGER), (p, v) -> p.minIslandGap = v, p -> p.minIslandGap).add()
        .append(new KeyedCodec<>("BridgeStairsBlock", Codec.STRING), (p, v) -> p.bridgeStairsBlock = v, p -> p.bridgeStairsBlock).add()
        .append(new KeyedCodec<>("BridgeRange", Codec.INTEGER), (p, v) -> p.bridgeRange = v, p -> p.bridgeRange).add()
        .append(new KeyedCodec<>("BottomWaterLevel", Codec.INTEGER), (p, v) -> p.bottomWaterLevel = v, p -> p.bottomWaterLevel).add()
        .append(new KeyedCodec<>("OceanRampChance", Codec.DOUBLE), (p, v) -> p.oceanRampChance = v, p -> p.oceanRampChance).add()
        .append(new KeyedCodec<>("OceanRampMaxRise", Codec.INTEGER), (p, v) -> p.oceanRampMaxRise = v, p -> p.oceanRampMaxRise).add()
        .append(new KeyedCodec<>("LakeFrequency", Codec.DOUBLE), (p, v) -> p.lakeFrequency = v, p -> p.lakeFrequency).add()
        .append(new KeyedCodec<>("LakeWaterfallChance", Codec.DOUBLE), (p, v) -> p.lakeWaterfallChance = v, p -> p.lakeWaterfallChance).add()
        .append(new KeyedCodec<>("LavaPoolChance", Codec.DOUBLE), (p, v) -> p.lavaPoolChance = v, p -> p.lavaPoolChance).add()
        .append(new KeyedCodec<>("LavaFallChance", Codec.DOUBLE), (p, v) -> p.lavaFallChance = v, p -> p.lavaFallChance).add()
        .append(new KeyedCodec<>("SurfaceMazeFrequency", Codec.DOUBLE), (p, v) -> p.surfaceMazeFrequency = v, p -> p.surfaceMazeFrequency).add()
        .append(new KeyedCodec<>("MazeOnlyFrequency", Codec.DOUBLE), (p, v) -> p.mazeOnlyFrequency = v, p -> p.mazeOnlyFrequency).add()
        .append(new KeyedCodec<>("MazeFacadeBlock", Codec.STRING), (p, v) -> p.mazeFacadeBlock = v, p -> p.mazeFacadeBlock).add()
        .append(new KeyedCodec<>("MazeLoopChance", Codec.DOUBLE), (p, v) -> p.mazeLoopChance = v, p -> p.mazeLoopChance).add()
        .append(new KeyedCodec<>("MazeGalleries", Codec.BOOLEAN), (p, v) -> p.mazeGalleries = v, p -> p.mazeGalleries).add()
        .append(new KeyedCodec<>("MazeSideLadders", Codec.BOOLEAN), (p, v) -> p.mazeSideLadders = v, p -> p.mazeSideLadders).add()
        .append(new KeyedCodec<>("MazeParkourChance", Codec.DOUBLE), (p, v) -> p.mazeParkourChance = v, p -> p.mazeParkourChance).add()
        .append(new KeyedCodec<>("MazeParkourGlider", Codec.BOOLEAN), (p, v) -> p.mazeParkourGlider = v, p -> p.mazeParkourGlider).add()
        .append(new KeyedCodec<>("LightSpacing", Codec.INTEGER), (p, v) -> p.lightSpacing = v, p -> p.lightSpacing).add()
        .append(new KeyedCodec<>("LightRegionSize", Codec.INTEGER), (p, v) -> p.lightRegionSize = v, p -> p.lightRegionSize).add()
        .append(new KeyedCodec<>("DarkRegionChance", Codec.DOUBLE), (p, v) -> p.darkRegionChance = v, p -> p.darkRegionChance).add()
        .append(new KeyedCodec<>("BrightRegionChance", Codec.DOUBLE), (p, v) -> p.brightRegionChance = v, p -> p.brightRegionChance).add()
        .append(new KeyedCodec<>("LightVariants", Codec.STRING), (p, v) -> p.lightVariants = v, p -> p.lightVariants).add()
        .append(new KeyedCodec<>("LightBlock", Codec.STRING), (p, v) -> p.lightBlock = v, p -> p.lightBlock).add()
        .append(new KeyedCodec<>("RockFrequency", Codec.DOUBLE), (p, v) -> p.rockFrequency = v, p -> p.rockFrequency).add()
        .append(new KeyedCodec<>("ShapeVariation", Codec.DOUBLE), (p, v) -> p.shapeVariation = v, p -> p.shapeVariation).add()
        .append(new KeyedCodec<>("NativeTrees", Codec.BOOLEAN), (p, v) -> p.nativeTrees = v, p -> p.nativeTrees).add()
        .append(new KeyedCodec<>("FruitBushFrequency", Codec.DOUBLE), (p, v) -> p.fruitBushFrequency = v, p -> p.fruitBushFrequency).add()
        .append(new KeyedCodec<>("PotionLoot", PotionLoot.CODEC), (p, v) -> p.potions = v, p -> p.potions).add()
        .append(new KeyedCodec<>("Fauna", IslandFauna.CODEC), (p, v) -> p.fauna = v, p -> p.fauna).add()
        .append(new KeyedCodec<>("GliderLootChance", Codec.DOUBLE), (p, v) -> p.gliderLootChance = v, p -> p.gliderLootChance).add()
        .append(new KeyedCodec<>("MazeLootFrequency", Codec.DOUBLE), (p, v) -> p.mazeLootFrequency = v, p -> p.mazeLootFrequency).add()
        .append(new KeyedCodec<>("StarterFrequency", Codec.DOUBLE), (p, v) -> p.starterFrequency = v, p -> p.starterFrequency).add()
        .append(new KeyedCodec<>("Spacing", Codec.INTEGER), (p, v) -> p.spacing = v, p -> p.spacing).add()
        .append(new KeyedCodec<>("Frequency", Codec.DOUBLE), (p, v) -> p.frequency = v, p -> p.frequency).add()
        .append(new KeyedCodec<>("MinRadius", Codec.INTEGER), (p, v) -> p.minRadius = v, p -> p.minRadius).add()
        .append(new KeyedCodec<>("MaxRadius", Codec.INTEGER), (p, v) -> p.maxRadius = v, p -> p.maxRadius).add()
        .append(new KeyedCodec<>("MinSurfaceY", Codec.INTEGER), (p, v) -> p.minSurfaceY = v, p -> p.minSurfaceY).add()
        .append(new KeyedCodec<>("MaxSurfaceY", Codec.INTEGER), (p, v) -> p.maxSurfaceY = v, p -> p.maxSurfaceY).add()
        .append(new KeyedCodec<>("Layers", Codec.INTEGER), (p, v) -> p.layers = v, p -> p.layers).add()
        .append(new KeyedCodec<>("Thickness", Codec.INTEGER), (p, v) -> p.thickness = v, p -> p.thickness).add()
        .append(new KeyedCodec<>("BridgeWidth", Codec.INTEGER), (p, v) -> p.bridgeWidth = v, p -> p.bridgeWidth).add()
        .append(new KeyedCodec<>("BaseBlock", Codec.STRING), (p, v) -> p.baseBlock = v, p -> p.baseBlock).add()
        .append(new KeyedCodec<>("SurfaceBlock", Codec.STRING), (p, v) -> p.surfaceBlock = v, p -> p.surfaceBlock).add()
        .append(new KeyedCodec<>("BridgeBlock", Codec.STRING), (p, v) -> p.bridgeBlock = v, p -> p.bridgeBlock).add()
        .append(new KeyedCodec<>("NativeWorldStructure", Codec.STRING),
            (p, v) -> p.nativeWorldStructure = v, p -> p.nativeWorldStructure).add()
        .append(new KeyedCodec<>("NativeBiomeSurface", Codec.BOOLEAN),
            (p, v) -> p.nativeBiomeSurface = v, p -> p.nativeBiomeSurface).add()
        .append(new KeyedCodec<>("Environment", Codec.STRING), (p, v) -> p.environment = v, p -> p.environment).add()
        .append(new KeyedCodec<>("Tint", ProtocolCodecs.COLOR), (p, v) -> p.tint = v, p -> p.tint).add()
        .append(new KeyedCodec<>("TreeSpacing", Codec.INTEGER), (p, v) -> p.treeSpacing = v, p -> p.treeSpacing).add()
        .append(new KeyedCodec<>("TreeFrequency", Codec.DOUBLE), (p, v) -> p.treeFrequency = v, p -> p.treeFrequency).add()
        .append(new KeyedCodec<>("TrunkBlock", Codec.STRING), (p, v) -> p.trunkBlock = v, p -> p.trunkBlock).add()
        .append(new KeyedCodec<>("LeavesBlock", Codec.STRING), (p, v) -> p.leavesBlock = v, p -> p.leavesBlock).add()
        .append(new KeyedCodec<>("Interior", IslandInteriorConfig.CODEC), (p, v) -> p.interior = v, p -> p.interior).add()
        .append(new KeyedCodec<>("ArenaFrequency", Codec.DOUBLE), (p, v) -> p.arenaFrequency = v, p -> p.arenaFrequency).add()
        .append(new KeyedCodec<>("ArenaMinRadius", Codec.INTEGER), (p, v) -> p.arenaMinRadius = v, p -> p.arenaMinRadius).add()
        .append(new KeyedCodec<>("ArenaMaxRadius", Codec.INTEGER), (p, v) -> p.arenaMaxRadius = v, p -> p.arenaMaxRadius).add()
        .append(new KeyedCodec<>("ArenaRadiusDeviation", Codec.DOUBLE), (p, v) -> p.arenaRadiusDeviation = v, p -> p.arenaRadiusDeviation).add()
        .append(new KeyedCodec<>("ArenaUndergroundFrequency", Codec.DOUBLE),
            (p, v) -> p.arenaUndergroundFrequency = v, p -> p.arenaUndergroundFrequency).add()
        .append(new KeyedCodec<>("ConnectIslands", Codec.BOOLEAN), (p, v) -> p.connectIslands = v, p -> p.connectIslands).add()
        .append(new KeyedCodec<>("ConnectLayers", Codec.BOOLEAN),
            (p, v) -> p.connectLayers = v, p -> p.connectLayers).add()
        .append(new KeyedCodec<>("ArenaBlock", Codec.STRING), (p, v) -> p.arenaBlock = v, p -> p.arenaBlock).add()
        .append(new KeyedCodec<>("HookAnchorChance", Codec.DOUBLE),
            (p, v) -> p.hookAnchorChance = v, p -> p.hookAnchorChance).add()
        .append(new KeyedCodec<>("IslandHookAnchorChance", Codec.DOUBLE),
            (p, v) -> p.islandHookAnchorChance = v, p -> p.islandHookAnchorChance).add()
        .append(new KeyedCodec<>("HookAnchorSpacing", Codec.INTEGER),
            (p, v) -> p.hookAnchorSpacing = v, p -> p.hookAnchorSpacing).add()
        .append(new KeyedCodec<>("AdvancedMetals", Codec.BOOLEAN),
            (p, v) -> p.advancedMetals = v, p -> p.advancedMetals).add()
        .append(new KeyedCodec<>("Workshops", ArrayCodec.ofBuilderCodec(WorkshopConfig.CODEC, WorkshopConfig[]::new)),
            (p, v) -> p.workshops = v, p -> p.workshops).add()
        .build();

    private boolean naturalDistribution;
    private int minIslandGap = 7;
    private int bridgeRange;
    private String bridgeStairsBlock = "";
    private double lakeFrequency;
    private int bottomWaterLevel = -2;
    private double surfaceMazeFrequency;
    private double mazeOnlyFrequency;
    private int lightSpacing;
    private String lightBlock = "Rock_Crystal_Blue_Block";
    private String lightVariants = "";
    private double rockFrequency;
    private double shapeVariation;
    private boolean nativeTrees;
    private double starterFrequency;
    private double mazeLootFrequency;
    private int lightRegionSize;
    private double darkRegionChance = .18;
    private double brightRegionChance = .25;
    private IslandFauna fauna = new IslandFauna();
    private boolean launchStations;
    private double oceanRampChance;
    private double lakeWaterfallChance;
    private double lavaPoolChance;
    private double lavaFallChance;
    private double islandSupportChance;
    private double mazeSupportChance;
    private int oceanRampMaxRise = 28;
    private String mazeFacadeBlock = "";
    private double mazeLoopChance;
    private boolean mazeGalleries;
    private boolean mazeSideLadders;
    private double mazeParkourChance;
    private boolean mazeParkourGlider;
    private boolean fastTravel;
    private boolean transitMapMarkers;
    private boolean guideposts;
    private double shortcutChance;
    private int shortcutGap = 72;
    private boolean arenaMapMarkers;
    private boolean workshopMapMarkers;
    private int travelRange = 480;
    private int travelWait = 5;
    private int travelCooldown = 45;
    private double stationFrequency = .85;
    private double launchUpward = 30;
    private double launchForward = 16;
    private double gliderLootChance = 0.02;
    private double fruitBushFrequency = .45;
    private PotionLoot potions = new PotionLoot();
    private int spacing = 112;
    private double frequency = 0.8;
    private int minRadius = 10;
    private int maxRadius = 42;
    private int minSurfaceY = 85;
    private int maxSurfaceY = 245;
    private int layers = 2;
    private int thickness = 18;
    private int bridgeWidth = 3;
    private String baseBlock = "Rock_Stone";
    private String surfaceBlock = "Soil_Grass";
    private String bridgeBlock = "Wood_Softwood_Planks";
    private String nativeWorldStructure = "";
    private boolean nativeBiomeSurface;
    private String environment = "Env_PvP_Islands";
    private Color tint = new Color((byte) 121, (byte) 160, (byte) 91);
    private int treeSpacing = 12;
    private double treeFrequency = 0.35;
    private String trunkBlock = "Wood_Oak_Trunk";
    private String leavesBlock = "Plant_Leaves_Oak";
    private IslandInteriorConfig interior = new IslandInteriorConfig();
    private double arenaFrequency = 0.55;
    private int arenaMinRadius = 5;
    private int arenaMaxRadius = 13;
    private double arenaRadiusDeviation = 3;
    private double arenaUndergroundFrequency = 0.3;
    private boolean connectLayers = true;
    private boolean connectIslands;
    private String arenaBlock = "Rock_Stone_Brick";
    private double hookAnchorChance;
    private double islandHookAnchorChance;
    private int hookAnchorSpacing = 12;
    private boolean advancedMetals;
    private WorkshopConfig[] workshops = {new WorkshopConfig()};

    @Override
    public IWorldGen getGenerator() throws WorldGenLoadException {
        if (spacing < 16 || spacing > 4096 || minRadius < 4 || minRadius > maxRadius || maxRadius > 2044
            || (!naturalDistribution && maxRadius > (spacing - 8) / 2)) {
            throw new WorldGenLoadException("PvPIslands: confira o intervalo de raios. A grade antiga ainda requer folga entre ilhas.");
        }
        if (bottomWaterLevel < -2 || bottomWaterLevel >= ChunkUtil.HEIGHT) {
            throw new WorldGenLoadException("PvPIslands: água no fundo aceita -2 para desligar, -1 para altura automática ou 0 a 319.");
        }
        if (minIslandGap < 0 || minIslandGap > 4096 || bridgeRange < 0 || bridgeRange > 12288
            || lightSpacing < 0 || lightSpacing > 4096) {
            throw new WorldGenLoadException("PvPIslands: confira a folga das ilhas e os alcances de pontes e iluminação.");
        }
        if (!(frequency >= 0 && frequency <= 1) || bridgeWidth < 1 || bridgeWidth > minRadius) {
            throw new WorldGenLoadException("PvPIslands: frequência deve estar entre 0 e 1 e a ponte deve caber na menor ilha.");
        }
        if (!(islandSupportChance >= 0 && islandSupportChance <= 1 && mazeSupportChance >= 0 && mazeSupportChance <= 1)) {
            throw new WorldGenLoadException("PvPIslands: as chances de colunas de ilhas e labirintos devem estar entre 0 e 1.");
        }
        if (!(treeFrequency >= 0 && treeFrequency <= 1) || treeSpacing < 5 || treeSpacing > 4096) {
            throw new WorldGenLoadException("PvPIslands: use frequência de árvores entre 0 e 1 e espaçamento entre 5 e 4096.");
        }
        if (!(shapeVariation >= 0 && shapeVariation <= 1) || !(starterFrequency >= 0 && starterFrequency <= 1)
            || !(mazeLootFrequency >= 0 && mazeLootFrequency <= 1)
            || !(gliderLootChance >= 0 && gliderLootChance <= 1) || !(lakeFrequency >= 0 && lakeFrequency <= 1)
            || !(rockFrequency >= 0 && rockFrequency <= 1) || !(surfaceMazeFrequency >= 0 && surfaceMazeFrequency <= 1)
            || !(mazeOnlyFrequency >= 0 && mazeOnlyFrequency <= 1) || !(fruitBushFrequency >= 0 && fruitBushFrequency <= 1)) {
            throw new WorldGenLoadException("PvPIslands: variação de forma e frequência de recursos devem estar entre 0 e 1.");
        }
        if (!potions.valid()) {
            throw new WorldGenLoadException("PvPIslands: chances de saque devem estar entre 0 e 1, pesos devem ser não negativos e a quantidade de tochas deve estar entre 1 e 20.");
        }
        if (!(stationFrequency >= 0 && stationFrequency <= 1 && launchUpward >= 8 && launchUpward <= 56
            && launchForward >= 0 && launchForward <= 32)) {
            throw new WorldGenLoadException("PvPIslands: estações exigem frequência de 0 a 1, impulso vertical de 8 a 56 e horizontal de 0 a 32.");
        }
        if (travelRange < 64 || travelRange > 1024 || travelWait < 1 || travelWait > 20
            || travelCooldown < 0 || travelCooldown > 600) {
            throw new WorldGenLoadException("PvPIslands: viagem exige alcance de 64 a 1024, espera de 1 a 20 e recarga de 0 a 600.");
        }
        if (lightRegionSize < 0 || lightRegionSize > 2048 || (lightRegionSize > 0 && lightRegionSize < 32)
            || !(darkRegionChance >= 0 && brightRegionChance >= 0 && darkRegionChance + brightRegionChance <= 1)) {
            throw new WorldGenLoadException("PvPIslands: regiões de luz aceitam 0 ou 32 a 2048 blocos e a soma das chances escura e clara deve ser de até 1.");
        }
        if (!(mazeLoopChance >= 0 && mazeLoopChance <= 1 && mazeParkourChance >= 0 && mazeParkourChance <= 1)) {
            throw new WorldGenLoadException("PvPIslands: as chances de portas alternativas e de circuito de pulos devem estar entre 0 e 1.");
        }
        if (!(oceanRampChance >= 0 && oceanRampChance <= 1 && lakeWaterfallChance >= 0 && lakeWaterfallChance <= 1)
            || oceanRampMaxRise < 1 || oceanRampMaxRise > 64) {
            throw new WorldGenLoadException("PvPIslands: rampas do oceano aceitam chance de 0 a 1 e desnível de 1 a 64 blocos.");
        }
        if (!(lavaPoolChance >= 0 && lavaPoolChance <= 1 && lavaFallChance >= 0 && lavaFallChance <= 1)) {
            throw new WorldGenLoadException("PvPIslands: as chances de poços e de quedas de lava devem estar entre 0 e 1.");
        }
        NativeTrees prefabs = null;
        if (nativeTrees && treeFrequency > 0) {
            try {
                int freeHeight = ChunkUtil.HEIGHT - maxSurfaceY;
                if (layers > 1) freeHeight = Math.min(freeHeight, (maxSurfaceY - minSurfaceY + 1) / layers - thickness);
                int decorations = (shapeVariation > 0 ? 3 : 0) + (rockFrequency > 0 ? 4 : 0);
                prefabs = NativeTrees.load(freeHeight - decorations - 2);
            } catch (RuntimeException failure) {
                throw new WorldGenLoadException("PvPIslands: " + failure.getMessage());
            }
        }
        int clearance = treeFrequency > 0 || workshops.length > 0 ? 10 : 4;
        if (prefabs != null) clearance = Math.max(clearance, prefabs.height() + 2);
        if (shapeVariation > 0) clearance += 3;
        if (rockFrequency > 0) clearance += 4;
        if (mazeOnlyFrequency > 0 || surfaceMazeFrequency > 0) clearance = Math.max(17, clearance);
        if (layers < 1 || layers > ChunkUtil.HEIGHT || thickness < 1 || thickness > minSurfaceY + 1
            || minSurfaceY < 0 || maxSurfaceY > ChunkUtil.HEIGHT - clearance || minSurfaceY > maxSurfaceY
            || (layers > 1 && (maxSurfaceY - minSurfaceY + 1) / layers < thickness + clearance)) {
            throw new WorldGenLoadException("PvPIslands: a faixa de alturas precisa comportar a espessura e o espaço livre entre camadas.");
        }

        if (!(arenaFrequency >= 0 && arenaFrequency <= 1) || !(arenaUndergroundFrequency >= 0 && arenaUndergroundFrequency <= 1)
            || arenaMinRadius < 2 || arenaMinRadius > arenaMaxRadius
            || !Double.isFinite(arenaRadiusDeviation) || arenaRadiusDeviation < 0) {
            throw new WorldGenLoadException("PvPIslands: frequência ou intervalo de raios da arena inválido.");
        }

        int environmentId = Environment.getAssetMap().getIndex(environment);
        if (environmentId < 0) {
            throw new WorldGenLoadException("PvPIslands: ambiente desconhecido: " + environment);
        }

        List<WorkshopConfig.Bench> benches = new ArrayList<>();
        var blockIds = new HashSet<Integer>();
        var configuredWorkshops = new ArrayList<>(List.of(workshops));
        if (advancedMetals) {
            for (var extra : List.of(WorkshopConfig.optional("Bench_Armour", .75, 3),
                WorkshopConfig.optional("Bench_Weapon", .75, 3))) {
                if (configuredWorkshops.stream().noneMatch(workshop -> workshop.id().equals(extra.id()))) {
                    configuredWorkshops.add(extra);
                }
            }
        }
        for (WorkshopConfig workshop : configuredWorkshops) {
            WorkshopConfig.Bench bench = workshop.resolve();
            if (!blockIds.add(bench.block())) {
                throw new WorldGenLoadException("PvPIslands: o mesmo bloco de mesa aparece mais de uma vez.");
            }
            if (bench.frequency() > 0) {
                int height = bench.height();
                if (maxSurfaceY + height >= ChunkUtil.HEIGHT
                    || (layers > 1 && height >= clearance)) {
                    throw new WorldGenLoadException("PvPIslands: altura insuficiente para a mesa " + bench.id());
                }
                benches.add(bench);
            }
        }

        int oceanSurface = bottomWaterLevel == -1 ? minSurfaceY - 1 : bottomWaterLevel;
        IslandWorldGenerator.Water water = null;
        if (lakeFrequency > 0 || oceanSurface >= 0 || lavaPoolChance > 0) {
            var regular = reservoir("Water", lakeFrequency, lakeWaterfallChance);
            var lava = lavaPoolChance == 0 ? null : reservoir("Lava", lavaPoolChance, lavaFallChance);
            water = new IslandWorldGenerator.Water(oceanSurface, oceanRampChance, oceanRampMaxRise, regular, lava);
        }
        var scatter = naturalDistribution ? new IslandScatter(spacing, frequency, minRadius, maxRadius, minSurfaceY,
            maxSurfaceY, layers, thickness + clearance, minIslandGap, bridgeRange, connectLayers, shapeVariation) : null;
        var lighting = new IslandLighting(lightSpacing, resolveLights(), lightRegionSize, darkRegionChance, brightRegionChance);
        if (!(shortcutChance >= 0 && shortcutChance <= 1) || shortcutGap < 9 || shortcutGap > 128) {
            throw new WorldGenLoadException("PvPIslands: atalhos aceitam chance de 0 a 1 e vão máximo de 9 a 128 blocos.");
        }
        if (!(hookAnchorChance >= 0 && hookAnchorChance <= 1 && islandHookAnchorChance >= 0 && islandHookAnchorChance <= 1)
            || hookAnchorSpacing < 8 || hookAnchorSpacing > 14) {
            throw new WorldGenLoadException("PvPIslands: âncoras aceitam chance de 0 a 1 e intervalo de 8 a 14 blocos.");
        }
        var anchors = hookAnchorChance == 0 && islandHookAnchorChance == 0 ? null
            : new IslandWorldGenerator.HookAnchors(hookAnchorChance, islandHookAnchorChance, hookAnchorSpacing, blockIndex("Scrap_Hook"));
        var mazeDesign = new SkyMaze.Design(mazeFacadeBlock.isBlank() ? 0 : blockIndex(mazeFacadeBlock.strip()),
            mazeLoopChance, mazeSideLadders, mazeGalleries, mazeParkourChance, mazeParkourGlider);
        var surface = new IslandWorldGenerator.Surface(surfaceMazeFrequency, mazeOnlyFrequency, mazeDesign, lighting,
            rockFrequency, clearance, fruitBushFrequency,
            fruitBushFrequency > 0 ? blockIndex("PvP_Fruit_Bush") : 0);
        var supports = new IslandSupports.Rules(islandSupportChance, mazeSupportChance,
            islandSupportChance > 0 ? blockIndex("Rock_Stone") : 0,
            mazeSupportChance > 0 ? blockIndex("Rock_Stone_Brick") : 0,
            mazeSupportChance > 0 ? blockIndex("Rock_Stone_Brick_Smooth") : 0);

        return new IslandWorldGenerator(spacing, frequency, minRadius, maxRadius, minSurfaceY, maxSurfaceY,
            layers, thickness, bridgeWidth, blockIndex(baseBlock), blockIndex(surfaceBlock),
            blockIndex(bridgeBlock), environmentId, ColorParseUtil.colorToARGBInt(tint),
            new IslandWorldGenerator.Trees(treeSpacing, treeFrequency,
                blockIndex(trunkBlock), blockIndex(leavesBlock), prefabs), interior.resolve(advancedMetals),
            new IslandWorldGenerator.Arenas(arenaFrequency, arenaUndergroundFrequency,
                new IslandInterior.Range(arenaMinRadius, arenaMaxRadius, arenaRadiusDeviation), blockIndex(arenaBlock)), List.copyOf(benches), connectLayers, connectIslands, shapeVariation,
            starterFrequency == 0 ? null : new IslandWorldGenerator.Starter(starterFrequency,
                blockIndex("Plant_Bush"), blockIndex("Rubble_Stone"), blockIndex("PvP_Starter_Cache")),
            mazeLootFrequency == 0 ? null : new IslandWorldGenerator.Loot(mazeLootFrequency, blockIndex("PvP_Maze_Loot"),
                gliderLootChance, blockIndex("PvP_Maze_Glider_Loot")), potions, scatter, water, surface,
            bridgeStairsBlock.isBlank() ? null : BridgeStairs.resolve(bridgeStairsBlock),
            new IslandMobility.Settings(launchStations, stationFrequency, launchUpward, launchForward,
                launchStations || fastTravel ? blockIndex(IslandMobility.PAD) : 0,
                new IslandTransit.Settings(fastTravel, travelRange, travelWait, travelCooldown), transitMapMarkers), fauna.resolve(),
            new IslandRouteMarkers.Options(arenaMapMarkers, workshopMapMarkers),
            new IslandWorldGenerator.Trails(shortcutChance, shortcutGap, guideposts ? blockIndex(FieldGuidepost.ID) : 0),
            anchors, NativeIslandBiomes.resolve(nativeWorldStructure, nativeBiomeSurface), supports);
    }

    private static IslandWorldGenerator.Reservoir reservoir(String name, double frequency, double falls)
        throws WorldGenLoadException {
        var assets = Fluid.getAssetMap();
        int source = assets.getIndex(name + "_Source");
        int flowing = assets.getIndex(name);
        var stationary = assets.getAsset(source);
        var running = assets.getAsset(flowing);
        if (source <= 0 || stationary == null || (falls > 0 && (flowing <= 0 || running == null))) {
            throw new WorldGenLoadException("PvPIslands: fluido indisponível para geração de " + name + ".");
        }
        return new IslandWorldGenerator.Reservoir(frequency, source, (byte) stationary.getMaxFluidLevel(),
            falls, flowing, running == null ? 0 : (byte) running.getMaxFluidLevel());
    }

    private List<Integer> resolveLights() throws WorldGenLoadException {
        if (lightSpacing == 0) return List.of();
        var palette = new java.util.LinkedHashSet<Integer>();
        for (String name : (lightBlock + "," + lightVariants).split(",")) {
            if (name.isBlank()) continue;
            int id = blockIndex(name.strip());
            BlockType type = BlockType.getAssetMap().getAsset(id);
            if (type.getMaterial() != com.hypixel.hytale.protocol.BlockMaterial.Solid || type.getLight() == null) {
                throw new WorldGenLoadException("PvPIslands: " + name.strip() + " precisa ser um bloco sólido luminoso.");
            }
            palette.add(id);
        }
        if (palette.isEmpty()) throw new WorldGenLoadException("PvPIslands: indique ao menos um bloco luminoso.");
        return List.copyOf(palette);
    }

    static int blockIndex(String name) throws WorldGenLoadException {
        int index = BlockType.getAssetMap().getIndex(name);
        if (index <= 0) {
            throw new WorldGenLoadException("PvPIslands: bloco sólido desconhecido: " + name);
        }
        return index;
    }
}
