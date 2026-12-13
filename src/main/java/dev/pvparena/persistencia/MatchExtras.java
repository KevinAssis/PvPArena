package dev.pvparena.persistencia;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;

import dev.pvparena.world.CombatCadence;
import lombok.Data;

@Data
public final class MatchExtras {
    public static final BuilderCodec<MatchExtras> CODEC = BuilderCodec.builder(MatchExtras.class, MatchExtras::new)
        .append(new KeyedCodec<>("Hunts", Codec.BOOLEAN), MatchExtras::hunts, MatchExtras::hunts).add()
        .append(new KeyedCodec<>("HuntKills", Codec.INTEGER), MatchExtras::huntKills, MatchExtras::huntKills).add()
        .append(new KeyedCodec<>("HuntItem", Codec.STRING), MatchExtras::huntItem, MatchExtras::huntItem).add()
        .append(new KeyedCodec<>("HuntItemCount", Codec.INTEGER), MatchExtras::huntItemCount, MatchExtras::huntItemCount).add()
        .append(new KeyedCodec<>("HuntLoot", Codec.BOOLEAN), MatchExtras::huntLoot, MatchExtras::huntLoot).add()
        .append(new KeyedCodec<>("HuntPoints", Codec.DOUBLE), MatchExtras::huntPoints, MatchExtras::huntPoints).add()
        .append(new KeyedCodec<>("HoldArena", Codec.BOOLEAN), MatchExtras::holdArena, MatchExtras::holdArena).add()
        .append(new KeyedCodec<>("ArenaRelay", Codec.BOOLEAN), MatchExtras::arenaRelay, MatchExtras::arenaRelay).add()
        .append(new KeyedCodec<>("ObjectivePoints", Codec.DOUBLE), MatchExtras::objectivePoints, MatchExtras::objectivePoints).add()
        .append(new KeyedCodec<>("RelayStages", Codec.INTEGER), MatchExtras::relayStages, MatchExtras::relayStages).add()
        .append(new KeyedCodec<>("BotHookshot", Codec.BOOLEAN), MatchExtras::botHookshot, MatchExtras::botHookshot).add()
        .append(new KeyedCodec<>("BotRanged", Codec.BOOLEAN), MatchExtras::botRanged, MatchExtras::botRanged).add()
        .append(new KeyedCodec<>("BotMining", Codec.BOOLEAN), MatchExtras::botMining, MatchExtras::botMining).add()
        .append(new KeyedCodec<>("StartingHatchet", Codec.BOOLEAN), MatchExtras::startingHatchet, MatchExtras::startingHatchet).add()
        .append(new KeyedCodec<>("StartingWeapons", Codec.BOOLEAN), MatchExtras::startingWeapons, MatchExtras::startingWeapons).add()
        .append(new KeyedCodec<>("StartingSwordAndShield", Codec.BOOLEAN), MatchExtras::startingSwordAndShield, MatchExtras::startingSwordAndShield).add()
        .append(new KeyedCodec<>("BotGlider", Codec.BOOLEAN), MatchExtras::botGlider, MatchExtras::botGlider).add()
        .append(new KeyedCodec<>("BotBuilding", Codec.BOOLEAN), MatchExtras::botBuilding, MatchExtras::botBuilding).add()
        .append(new KeyedCodec<>("Guardians", Codec.BOOLEAN), MatchExtras::guardians, MatchExtras::guardians).add()
        .append(new KeyedCodec<>("Vendors", Codec.BOOLEAN), MatchExtras::vendors, MatchExtras::vendors).add()
        .append(new KeyedCodec<>("GuardianRole", Codec.STRING), MatchExtras::guardianRole, MatchExtras::guardianRole).add()
        .append(new KeyedCodec<>("GuardianItem", Codec.STRING), MatchExtras::guardianItem, MatchExtras::guardianItem).add()
        .append(new KeyedCodec<>("GuardianCount", Codec.INTEGER), MatchExtras::guardianCount, MatchExtras::guardianCount).add()
        .append(new KeyedCodec<>("GuardianChance", Codec.DOUBLE), MatchExtras::guardianChance, MatchExtras::guardianChance).add()
        .append(new KeyedCodec<>("VendorChance", Codec.DOUBLE), MatchExtras::vendorChance, MatchExtras::vendorChance).add()
        .append(new KeyedCodec<>("BotCount", Codec.INTEGER), MatchExtras::botCount, MatchExtras::botCount).add()
        .append(new KeyedCodec<>("BotDifficulty", Codec.INTEGER), MatchExtras::botDifficulty, MatchExtras::botDifficulty).add()
        .append(new KeyedCodec<>("BotCombatLog", Codec.BOOLEAN), MatchExtras::botCombatLog, MatchExtras::botCombatLog).add()
        .append(new KeyedCodec<>("BotAttackBias", Codec.INTEGER), MatchExtras::botAttackBias, MatchExtras::botAttackBias).add()
        .append(new KeyedCodec<>("BotAggression", Codec.INTEGER), MatchExtras::botAggression, MatchExtras::botAggression).add()
        .append(new KeyedCodec<>("BotHealthPercent", Codec.INTEGER), MatchExtras::botHealthPercent, MatchExtras::botHealthPercent).add()
        .append(new KeyedCodec<>("BotDamagePercent", Codec.INTEGER), MatchExtras::botDamagePercent, MatchExtras::botDamagePercent).add()
        .append(new KeyedCodec<>("BotSpeedPercent", Codec.INTEGER), MatchExtras::botSpeedPercent, MatchExtras::botSpeedPercent).add()
        .append(new KeyedCodec<>("BotCombatSpeedPercent", Codec.INTEGER), MatchExtras::botCombatSpeedPercent, MatchExtras::botCombatSpeedPercent).add()
        .append(new KeyedCodec<>("HuntersTargetBots", Codec.BOOLEAN), MatchExtras::huntersTargetBots, MatchExtras::huntersTargetBots).add()
        .append(new KeyedCodec<>("TeamMode", Codec.STRING), MatchExtras::teamMode, MatchExtras::teamMode).add()
        .append(new KeyedCodec<>("TeamCount", Codec.INTEGER), MatchExtras::teamCount, MatchExtras::teamCount).add()
        .append(new KeyedCodec<>("TeamMean", Codec.BOOLEAN), MatchExtras::teamMean, MatchExtras::teamMean).add()
        .append(new KeyedCodec<>("TeamArena", Codec.STRING), MatchExtras::teamArena, MatchExtras::teamArena).add()
        .build();

    private boolean hunts = true;
    private int huntKills = 3;
    private String huntItem = "PvP_Potion_Speed";
    private int huntItemCount = 2;
    private boolean huntLoot = true;
    private double huntPoints = 1;
    private boolean holdArena = true;
    private boolean arenaRelay = true;
    private double objectivePoints = 3;
    private int relayStages = 3;

    private boolean startingHatchet = true;
    private boolean startingWeapons = true;
    private boolean startingSwordAndShield;
    private boolean botHookshot = true;
    private boolean botRanged = true;
    private boolean botMining = true;
    private boolean botGlider = true;
    private boolean botBuilding = true;
    private boolean guardians = true;
    private boolean vendors = true;
    private String guardianRole = "Skeleton_Fighter";
    private String guardianItem = "Ingredient_Scraps";
    private int guardianCount = 12;
    private double guardianChance = .12;
    private double vendorChance = .4;
    private int botCount;
    private int botDifficulty = 3;
    private boolean botCombatLog;
    private int botAggression = 50;
    private int botAttackBias = 50;
    private int botHealthPercent;
    private int botDamagePercent;
    private int botSpeedPercent;
    private int botCombatSpeedPercent;
    private boolean huntersTargetBots;
    private String teamMode = "OFF";
    private int teamCount = 2;
    private boolean teamMean;
    private String teamArena = "INDIVIDUAL";

    public void validate() {
        if (botCount < 0 || botDifficulty < 1 || botDifficulty > 10 || botAggression < 0 || botAggression > 100
            || botAttackBias < 0 || botAttackBias > 100) {
            throw new IllegalArgumentException("Use quantidade de bots não negativa, dificuldade de 1 a 10, agressividade e preferência por ataque de 0 a 100.");
        }
        if (botHealthPercent < -90 || botHealthPercent > 300 || botDamagePercent < -90 || botDamagePercent > 300
            || botSpeedPercent < -60 || botSpeedPercent > 60 || botSpeedPercent % 20 != 0) {
            throw new IllegalArgumentException("Bots jogadores aceitam vida e dano de -90% a +300%, e velocidade de -60% a +60% em passos de 20%.");
        }
        if (botCombatSpeedPercent < CombatCadence.MIN_PERCENT || botCombatSpeedPercent > CombatCadence.MAX_PERCENT) {
            throw new IllegalArgumentException("Bots jogadores aceitam cadência de combate de -80% a +200%.");
        }
        teamMode = teamMode.strip().toUpperCase(java.util.Locale.ROOT);
        teamArena = teamArena.strip().toUpperCase(java.util.Locale.ROOT);
        if (teamCount < 2 || !java.util.Set.of("OFF", "AUTO", "CHOICE").contains(teamMode)
            || !java.util.Set.of("INDIVIDUAL", "BEST", "SUM").contains(teamArena)) {
            throw new IllegalArgumentException("Times aceitam dois ou mais grupos. Modos OFF, AUTO ou CHOICE e arena INDIVIDUAL, BEST ou SUM.");
        }
        if (huntKills < 1 || huntKills > 100 || huntItemCount < 0 || huntItemCount > 64
            || !(huntPoints >= 0 && huntPoints <= 100) || !(objectivePoints >= 0 && objectivePoints <= 100)
            || relayStages < 1 || relayStages > 10) {
            throw new IllegalArgumentException("Contratos aceitam 1 a 100 abates e até 64 itens. Pontos de 0 a 100 e revezamento de 1 a 10 entregas.");
        }
        if (!(guardianChance >= 0 && guardianChance <= 1 && vendorChance >= 0 && vendorChance <= 1)
            || guardianCount < 1 || guardianCount > 64) {
            throw new IllegalArgumentException("Encontros aceitam chance de 0 a 1 e saque de 1 a 64 itens.");
        }
        if (guardians && (Item.getAssetMap().getAsset(guardianItem) == null
            || !dev.pvparena.world.IslandCreatures.catalog().stream().anyMatch(creature -> creature.eligible() && creature.id().equals(guardianRole)))) {
            throw new IllegalArgumentException("Escolha um item e uma criatura válidos para os guardiões.");
        }
        if (hunts && huntItemCount > 0 && Item.getAssetMap().getAsset(huntItem.strip()) == null) {
            throw new IllegalArgumentException("Item da recompensa de caça desconhecido: " + huntItem);
        }
    }
}
