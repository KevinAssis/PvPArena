package dev.pvparena.ui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenLoadException;

import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.world.IslandCreatures;
import dev.pvparena.world.IslandSpawns;
import dev.pvparena.world.PotionLoot;
import dev.pvparena.world.IslandFauna;
import dev.pvparena.world.HunterSettings;
import dev.pvparena.world.IslandTerrainReset;
import dev.pvparena.world.TerrainSettings;
import dev.pvparena.world.SettingsProfiles;

public final class TerrainEditor extends InteractiveCustomUIPage<TerrainEditor.Data> {
    private static final int ROWS = 8;
    private static final List<String> TABS = List.of("Ilhas", "Plantas", "Subsolo", "Minérios", "Arenas", "Oficinas",
        "Fauna", "Saques", "Times", "Bots", "Regras", "Travessia");
    private static final Set<String> BLOCK_FIELDS = Set.of("BaseBlock", "SurfaceBlock", "BridgeBlock", "BridgeStairsBlock",
        "ArenaBlock", "LadderBlock", "LightBlock", "MazeFacadeBlock", "Block", "FloorBlock", "LightVariants");

    private final World world;
    private final PvPConfig config;
    private BsonDocument draft;
    private BsonDocument rulesBaseline;
    private BsonDocument rulesDraft;
    private final Map<String, String> invalid = new HashMap<>();
    private BsonDocument baseline;
    private String status = "Use Regerar terreno para aplicar mudanças no cenário.";
    private String filter = "";
    private int tab;
    private int page;
    private int entry;
    private List<String> preview = List.of();
    private List<Field> visibleFields = List.of();
    private BsonDocument matchDraft;
    private String profileName = "minha-partida";
    private SettingsProfiles.ExistingProfile pendingOverwrite;
    private Field picking;
    private List<TerrainAssets.Option> catalog = List.of();
    private List<TerrainAssets.Option> suggestions = List.of();
    private String search = "";
    private int suggestionPage;


    public TerrainEditor(PlayerRef player, World world, PvPConfig config) throws IOException {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.world = world;
        this.config = config;
        baseline = TerrainSettings.read(world);
        draft = BsonDocument.parse(baseline.toJson());
        rulesBaseline = SettingsProfiles.rules(config);
        setRulesDraft(BsonDocument.parse(rulesBaseline.toJson()));
    }

    private void setRulesDraft(BsonDocument rules) {
        rulesDraft = rules;
        matchDraft = rules.getDocument("MatchExtras");
    }

    record Field(BsonDocument owner, String key, String label, BsonValue initial) {
        BsonValue value() {
            return owner.get(key, initial);
        }
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder evt, Store<EntityStore> store) {
        cmd.append("TerrainEditor.ui");
        for (int i = 0; i < TABS.size(); i++) {
            cmd.append("#Tabs", "TerrainTab.ui");
            String selector = "#Tabs[" + i + "] #Tab";
            cmd.set(selector + ".Text", i == tab ? "[" + TABS.get(i) + "]" : TABS.get(i));
            event(evt, selector, "tab", i);
        }
        cmd.set("#Status.Text", status);
        cmd.set("#Heading.Text", TABS.get(tab));
        cmd.set("#SectionHelp.Text", TerrainFieldHelp.section(tab));
        cmd.set("#Profiles.Visible", picking == null);
        cmd.set("#ProfileName.Value", profileName);
        evt.addEventBinding(CustomUIEventBindingType.ValueChanged, "#ProfileName",
            EventData.of("Action", "profileName").put("@Text", "#ProfileName.Value"), false);
        event(evt, "#Export", "export", 0);
        event(evt, "#Import", "import", 0);
        event(evt, "#Overwrite", "overwrite", 0);
        event(evt, "#CancelOverwrite", "cancelOverwrite", 0);
        cmd.set("#Overwrite.Visible", pendingOverwrite != null);
        cmd.set("#CancelOverwrite.Visible", pendingOverwrite != null);
        cmd.set("#Search.Value", picking == null ? filter : search);
        cmd.set("#Search.Visible", picking != null || tab == 6);
        cmd.set("#Save.Visible", picking == null);
        cmd.set("#Preview.Visible", picking == null);
        evt.addEventBinding(CustomUIEventBindingType.ValueChanged, "#Search",
            EventData.of("Action", "search").put("@Text", "#Search.Value"), false);

        event(evt, "#Back", "back", 0);
        event(evt, "#Save", "save", 0);
        event(evt, "#Preview", "preview", 0);
        event(evt, "#Previous", "previous", 0);
        event(evt, "#Next", "next", 0);
        event(evt, "#Add", "add", 0);
        event(evt, "#Filter", "filter", 0);
        event(evt, "#Remove", "remove", 0);

        if (picking != null) {
            cmd.set("#Add.Visible", false);
            cmd.set("#Remove.Visible", false);
            cmd.set("#Filter.Visible", false);
            cmd.set("#Status.Text", "Escolha " + picking.label() + " pelo nome ou ID.");
            for (int i = 0; i < ROWS; i++) {
                cmd.append("#Fields", "TerrainAssetOption.ui");
                event(evt, "#Fields[" + i + "] #Choose", "asset", i);
            }
            renderSuggestions(cmd);
            return;
        }

        BsonArray entries = entries();
        boolean array = entries != null && preview.isEmpty();
        cmd.set("#Add.Visible", array);
        cmd.set("#Filter.Visible", tab == 6);
        cmd.set("#Remove.Visible", array && !entries.isEmpty());
        if (!preview.isEmpty()) {
            visibleFields = List.of();
            cmd.set("#Index.Text", "Prévia");
            renderInfo(cmd, 0, preview);
            return;
        }

        List<Field> fields = fields(entries);
        if (array) {
            cmd.set("#Index.Text", entries.isEmpty() ? "Lista vazia" : (entry + 1) + "/" + entries.size());
            visibleFields = fields;
            renderFields(cmd, evt);
            return;
        }
        int settingsPages = Math.max(1, Math.ceilDiv(fields.size(), ROWS));
        var matches = tab == 6 ? creatures() : List.<String>of();
        int catalogPages = tab == 6 ? Math.max(1, Math.ceilDiv(matches.size(), ROWS)) : 0;
        int pages = settingsPages + catalogPages;
        page = Math.clamp(page, 0, pages - 1);
        cmd.set("#Index.Text", (page + 1) + "/" + pages);
        if (page < settingsPages) {
            int from = page * ROWS;
            visibleFields = fields.subList(from, Math.min(from + ROWS, fields.size()));
            renderFields(cmd, evt);
        } else {
            visibleFields = List.of();
            int from = (page - settingsPages) * ROWS;
            cmd.set("#Index.Text", (page + 1) + "/" + pages + " · " + matches.size());
            var lines = matches.isEmpty() ? List.of("Nenhuma criatura encontrada.")
                : matches.subList(from, Math.min(from + ROWS, matches.size()));
            renderInfo(cmd, 0, lines);
        }
    }

    private void renderFields(UICommandBuilder cmd, UIEventBuilder evt) {
        for (int row = 0; row < visibleFields.size(); row++) {
            Field field = visibleFields.get(row);
            cmd.append("#Fields", "TerrainField.ui");
            String selector = "#Fields[" + row + "]";
            cmd.set(selector + " #Caption.Text", field.label());
            cmd.set(selector + " #Help.Text", TerrainFieldHelp.field(field));
            boolean flag = field.initial().isBoolean();
            String input = selector + " #Input";
            String checkbox = selector + " #Toggle #CheckBox";
            cmd.set(input + ".Visible", !flag);
            cmd.set(selector + " #Toggle.Visible", flag);
            if (flag) {
                cmd.set(checkbox + ".Value", field.value().asBoolean().getValue());
                evt.addEventBinding(CustomUIEventBindingType.ValueChanged, checkbox,
                    EventData.of("Action", "flag").put("Index", Integer.toString(row)).put("@Checked", checkbox + ".Value"), false);
            } else {
                cmd.set(input + ".Value", invalid.getOrDefault(fieldId(field), format(field.value())));
                evt.addEventBinding(CustomUIEventBindingType.ValueChanged, input,
                    EventData.of("Action", "value").put("Index", Integer.toString(row)).put("@Text", input + ".Value"), false);
            }
            boolean pick = assetKind(field) != null;
            cmd.set(selector + " #Pick.Visible", pick);
            if (pick) event(evt, selector + " #Pick", "pick", row);
        }
    }

    private static void renderInfo(UICommandBuilder cmd, int first, List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            cmd.append("#Fields", "TerrainInfo.ui");
            cmd.set("#Fields[" + (first + i) + "] #Line.Text", lines.get(i));
        }
    }

    private static void event(UIEventBuilder evt, String selector, String action, int index) {
        evt.addEventBinding(CustomUIEventBindingType.Activating, selector,
            EventData.of("Action", action).put("Index", Integer.toString(index)));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Data data) {
        if (!PermissionsModule.get().hasPermission(playerRef.getUuid(), IslandTerrainReset.PERMISSION)) {
            close();
            return;
        }
        int index;
        try {
            index = Integer.parseInt(data.index == null ? "0" : data.index);
        } catch (NumberFormatException ignored) {
            return;
        }
        if (data.action == null) return;
        if (picking != null && !"tab".equals(data.action)) {
            handlePicker(data, index);
            return;
        }
        if ("back".equals(data.action)) {
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player != null) player.getPageManager().openCustomPage(ref, store, new MenuPvP(playerRef, config));
            return;
        }
        BsonArray entries = entries();
        switch (data.action) {
            case "tab" -> {
                if (index < 0 || index >= TABS.size()) return;
                picking = null;
                tab = index;
                page = 0;
                entry = 0;
                preview = List.of();
            }
            case "previous", "next" -> {
                int step = data.action.equals("next") ? 1 : -1;
                if (entries != null) entry = Math.clamp(entry + step, 0, Math.max(0, entries.size() - 1));
                else page = Math.max(0, page + step);
                preview = List.of();
            }
            case "add" -> {
                if (entries == null) return;
                entries.add(newEntry());
                entry = entries.size() - 1;
            }
            case "remove" -> {
                if (entries == null || entries.isEmpty()) return;
                if (invalid.keySet().stream().anyMatch(key -> key.startsWith(tab + "/"))) {
                    show("Corrija os campos inválidos desta lista antes de remover uma entrada.");
                    return;
                }
                entries.remove(entry);
                entry = Math.clamp(entry, 0, Math.max(0, entries.size() - 1));
            }
            case "filter" -> {
                preview = List.of();
                page = Math.ceilDiv(fields(entries).size(), ROWS);
            }
            case "search" -> {
                filter = data.text == null ? "" : data.text.strip();
                // Rebuild happens when paging through results so typing keeps focus.
                return;
            }
            case "flag" -> {
                if (index >= 0 && index < visibleFields.size() && data.checked != null) {
                    var field = visibleFields.get(index);
                    if (field.initial().isBoolean()) field.owner().put(field.key(), BsonBoolean.valueOf(data.checked));
                }
                return;
            }
            case "profileName" -> {
                profileName = data.text == null ? "" : data.text.strip();
                if (pendingOverwrite != null && !pendingOverwrite.name().equals(profileName)) {
                    pendingOverwrite = null;
                    status = "Substituição cancelada após mudar o nome do perfil.";
                    sendUpdate(new UICommandBuilder().set("#Overwrite.Visible", false)
                        .set("#CancelOverwrite.Visible", false).set("#Status.Text", status));
                }
                return;
            }
            case "cancelOverwrite" -> {
                pendingOverwrite = null;
                status = "Substituição cancelada.";
            }
            case "export", "import", "overwrite" -> {
                var confirmation = data.action.equals("overwrite") ? pendingOverwrite : null;
                if (data.action.equals("overwrite") && (confirmation == null || !confirmation.name().equals(profileName))) return;
                pendingOverwrite = null;
                try {
                    if (!data.action.equals("import")) {
                        if (!invalid.isEmpty()) throw new IllegalArgumentException("Corrija os campos inválidos antes de exportar.");
                        SettingsProfiles.decodeRules(rulesDraft);
                        TerrainSettings.validate(world, draft);
                        var file = SettingsProfiles.export(profileName, draft, rulesDraft, confirmation);
                        status = "Perfil exportado em " + file.getParent().getFileName() + "/" + file.getFileName();
                    } else {
                        var profile = SettingsProfiles.load(profileName);
                        var terrain = TerrainSettings.normalize(profile.getDocument("Terrain"));
                        var settings = SettingsProfiles.decodeRules(profile.getDocument("Rules"));
                        TerrainSettings.validate(world, terrain);
                        draft = terrain;
                        setRulesDraft(SettingsProfiles.rules(settings));
                        invalid.clear();
                        page = 0;
                        entry = 0;
                        preview = List.of();
                        status = "Perfil importado no editor. Salve para aplicar as regras e depois regenere o terreno.";
                    }
                } catch (SettingsProfiles.ProfileExists exists) {
                    pendingOverwrite = exists.profile();
                    status = "O perfil " + pendingOverwrite.name() + " já existe. Confirme para sobrescrevê-lo.";
                } catch (IOException | WorldGenLoadException | RuntimeException error) {
                    status = error.getMessage() == null ? "Não foi possível usar o perfil." : error.getMessage();
                }
            }
            case "value" -> {
                if (index >= 0 && index < visibleFields.size() && data.text != null) update(visibleFields.get(index), data.text);
                return;
            }
            case "pick" -> {
                if (index < 0 || index >= visibleFields.size()) return;
                pick(visibleFields.get(index));
            }
            case "preview", "save" -> {
                if (!invalid.isEmpty()) {
                    show("Há um campo inválido. Corrija o valor antes de continuar.");
                    return;
                }
                try {
                    if (data.action.equals("preview")) {
                        preview = TerrainSettings.preview(world, draft);
                        status = "Cada célula mostra quantas ilhas existem. O terreno salvo não foi alterado.";
                    } else if (config.iniciado() || IslandSpawns.isStarting(world) || IslandTerrainReset.isRunning(world)) {
                        show("Salve a configuração entre partidas e sem regeneração em andamento.");
                        return;
                    } else {
                        if (!SettingsProfiles.rules(config).equals(rulesBaseline)) {
                            throw new IOException("As regras mudaram enquanto o editor estava aberto. Reabra para atualizar.");
                        }
                        var settings = SettingsProfiles.decodeRules(rulesDraft);
                        TerrainSettings.save(world, baseline, draft);
                        baseline = BsonDocument.parse(draft.toJson());
                        config.applySettings(settings);
                        rulesBaseline = SettingsProfiles.rules(config);
                        setRulesDraft(BsonDocument.parse(rulesBaseline.toJson()));
                        store.saveAllResources();
                        dev.pvparena.state.GameManager.refreshEffects(world);
                        status = "Configuração salva. Use Regerar terreno para aplicar mudanças no cenário.";
                    }
                } catch (IOException | WorldGenLoadException | RuntimeException error) {
                    show(error.getMessage() == null ? "Não foi possível usar a configuração." : error.getMessage());
                    return;
                }
            }
            default -> { return; }
        }
        rebuild();
    }

    private void show(String text) {
        status = text;
        sendUpdate(new UICommandBuilder().set("#Status.Text", text));
    }

    private TerrainAssets.Kind assetKind(Field field) {
        return switch (field.key()) {
            case "HuntItem", "GuardianItem" -> TerrainAssets.Kind.ITEM;
            case "Swords" -> TerrainAssets.Kind.SWORD;
            case "Daggers" -> TerrainAssets.Kind.DAGGERS;
            case "Bows" -> TerrainAssets.Kind.SHORTBOW;
            case "Shields" -> TerrainAssets.Kind.SHIELD;
            case "Armor" -> TerrainAssets.Kind.ARMOR;
            case "NativeWorldStructure" -> TerrainAssets.Kind.WORLD_STRUCTURE;
            case "Environment" -> TerrainAssets.Kind.ENVIRONMENT;
            case "CalmRoles", "HostileRoles", "GuardianRole" -> TerrainAssets.Kind.CREATURE;
            case "Block" -> tab == 5 ? TerrainAssets.Kind.BENCH : TerrainAssets.Kind.BLOCK;
            default -> BLOCK_FIELDS.contains(field.key()) ? TerrainAssets.Kind.BLOCK : null;
        };
    }

    private void pick(Field field) {
        var kind = assetKind(field);
        if (kind == null) return;
        picking = field;
        catalog = TerrainAssets.list(kind, playerRef.getLanguage());
        search = "";
        suggestionPage = 0;
    }

    private void renderSuggestions(UICommandBuilder cmd) {
        var matches = TerrainAssets.search(catalog, search);
        int pages = Math.max(1, Math.ceilDiv(matches.size(), ROWS));
        suggestionPage = Math.clamp(suggestionPage, 0, pages - 1);
        int from = suggestionPage * ROWS;
        suggestions = matches.subList(from, Math.min(from + ROWS, matches.size()));
        cmd.set("#Index.Text", (suggestionPage + 1) + "/" + pages + " · " + matches.size());
        for (int row = 0; row < ROWS; row++) {
            String selector = "#Fields[" + row + "] #Choose";
            cmd.set(selector + ".Visible", row < suggestions.size());
            if (row < suggestions.size()) cmd.set(selector + ".Text", suggestions.get(row).label());
        }
    }

    private void handlePicker(Data data, int index) {
        switch (data.action) {
            case "back" -> { picking = null; rebuild(); return; }
            case "search" -> { search = data.text == null ? "" : data.text; suggestionPage = 0; }
            case "previous" -> suggestionPage--;
            case "next" -> suggestionPage++;
            case "asset" -> {
                if (index < 0 || index >= suggestions.size()) return;
                String id = suggestions.get(index).id();
                var field = picking;
                if (Set.of("LightVariants", "CalmRoles", "HostileRoles", "Swords", "Daggers", "Bows", "Shields", "Armor").contains(field.key())) {
                    var selected = new java.util.LinkedHashSet<String>();
                    for (String value : field.value().asString().getValue().split(",")) {
                        if (!value.isBlank()) selected.add(value.strip());
                    }
                    if (!selected.add(id)) selected.remove(id);
                    update(field, String.join(", ", selected));
                } else {
                    update(field, id);
                }
                picking = null;
                rebuild();
                return;
            }
            default -> { return; }
        }
        var cmd = new UICommandBuilder();
        renderSuggestions(cmd);
        sendUpdate(cmd, false);
    }

    private void update(Field field, String input) {
        String value = input.strip();
        String key = fieldId(field);
        try {
            var form = field.initial();
            BsonValue replacement = switch (form.getBsonType()) {
                case INT32 -> new BsonInt32(Integer.parseInt(value));
                case DOUBLE -> {
                    double decimal = Double.parseDouble(value.replace(',', '.'));
                    if (!Double.isFinite(decimal)) throw new IllegalArgumentException();
                    yield new BsonDouble(decimal);
                }
                default -> {
                    if (value.isEmpty() && !Set.of("BridgeStairsBlock", "LightVariants", "MazeFacadeBlock", "CalmRoles",
                        "HostileRoles", "NativeWorldStructure", "Swords", "Daggers", "Shields", "Armor").contains(field.key())) {
                        throw new IllegalArgumentException();
                    }
                    yield new BsonString(value);
                }
            };
            field.owner().put(field.key(), replacement);
            invalid.remove(key);
        } catch (IllegalArgumentException error) {
            invalid.put(key, input);
        }
    }

    private String fieldId(Field field) {
        return tab + "/" + entry + "/" + field.label();
    }

    private static String format(BsonValue value) {
        return value.isString() ? value.asString().getValue() : value.isInt32() ? Integer.toString(value.asInt32().getValue()) : Double.toString(value.asNumber().doubleValue());
    }

    private BsonArray entries() {
        return switch (tab) {
            case 3 -> draft.getDocument("Interior").getArray("Ores");
            case 5 -> draft.getArray("Workshops");
            default -> null;
        };
    }

    private BsonDocument newEntry() {
        return tab == 3
            ? BsonDocument.parse("{Block:'Ore_Thorium_Sandstone',Frequency:0.0,Spacing:15,MinRadius:1,MaxRadius:3}")
            : BsonDocument.parse("{Block:'Bench_Tannery',Frequency:0.0,MinDistance:96,Radius:6,FloorBlock:'Rock_Stone_Cobble'}");
    }

    private List<String> creatures() {
        return IslandCreatures.catalog().stream()
            .filter(creature -> creature.id().toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)))
            .map(c -> c.id() + (c.hp() > 0 ? " · " + c.hp() + " HP" : "")
                + (c.decorative() ? " · decorativa ou invulnerável"
                    : c.eligible() ? "" : " · fora do sorteio em terra firme")).toList();
    }

    private List<Field> fields(BsonArray entries) {
        var rows = new ArrayList<Field>();
        switch (tab) {
            case 0 -> {
                add(rows, draft, "ShapeVariation", "Variação de forma", 0.0);
                add(rows, draft, "Spacing", "Escala de distribuição", 112);
                add(rows, draft, "Frequency", "Frequência de ilhas", .8);
                add(rows, draft, "MinRadius", "Raio mínimo", 10);
                add(rows, draft, "MaxRadius", "Raio máximo", 42);
                add(rows, draft, "MinSurfaceY", "Altura mínima", 85);
                add(rows, draft, "MaxSurfaceY", "Altura máxima", 245);
                add(rows, draft, "Layers", "Camadas", 2);
                add(rows, draft, "Thickness", "Espessura", 18);
                add(rows, draft, "NaturalDistribution", "Distribuição irregular", false);
                add(rows, draft, "IslandSupportChance", "Chance de coluna rochosa (0 a 1)", 0.0);
                add(rows, draft, "MinIslandGap", "Folga entre bordas separadas", 7);
                add(rows, draft, "BridgeRange", "Alcance das pontes (0 = auto)", 0);
                add(rows, draft, "LakeFrequency", "Chance de lagos", 0.0);
                add(rows, draft, "LakeWaterfallChance", "Chance de cachoeira por lago (0 a 1)", 0.0);
                add(rows, draft, "LavaPoolChance", "Chance de poço de lava (0 a 1)", 0.0);
                add(rows, draft, "LavaFallChance", "Chance de queda por poço (0 a 1)", 0.0);
                add(rows, draft, "BottomWaterLevel", "Água no fundo (-1 auto, -2 desliga)", -2);
                add(rows, draft, "OceanRampChance", "Chance de rampa de resgate (0 a 1)", 0.0);
                add(rows, draft, "OceanRampMaxRise", "Desnível máximo da rampa (blocos)", 28);
                add(rows, draft, "LightSpacing", "Distância das luzes (0 desliga)", 0);
                add(rows, draft, "LightRegionSize", "Tamanho das regiões de luz (0 desliga)", 0);
                add(rows, draft, "DarkRegionChance", "Chance de região sem luz gerada (0 a 1)", .18);
                add(rows, draft, "BrightRegionChance", "Chance de região com mais luz (0 a 1)", .25);
                add(rows, draft, "LightBlock", "Bloco luminoso", "Rock_Crystal_Blue_Block");
                add(rows, draft, "LightVariants", "Outras luzes (IDs com vírgulas)", "");
                add(rows, draft, "RockFrequency", "Frequência de afloramentos", 0.0);
                add(rows, draft, "BridgeWidth", "Largura das pontes", 3);
                add(rows, draft, "ConnectIslands", "Conectar ilhas", false);
                add(rows, draft, "ConnectLayers", "Conectar camadas", true);
                add(rows, draft, "BaseBlock", "Bloco da base", "Rock_Stone");
                add(rows, draft, "SurfaceBlock", "Bloco de superfícies amplas", "Soil_Grass");
                add(rows, draft, "BridgeBlock", "Bloco das pontes", "Wood_Softwood_Planks");
                add(rows, draft, "BridgeStairsBlock", "Degraus das pontes", "");
                add(rows, draft, "NativeWorldStructure", "WorldStructure nativa (vazio desliga)", "");
                add(rows, draft, "NativeBiomeSurface", "Usar piso dos biomas nas planícies", false);
                add(rows, draft, "Environment", "Ambiente", "Env_PvP_Islands");
                add(rows, draft, "Tint", "Tonalidade", "#79A05B");
                add(rows, rulesDraft, "SpawnRadius", "Distância máxima no início (blocos)", PvPConfig.DEFAULT_SPAWN_RADIUS);
                add(rows, rulesDraft, "RespawnRadius", "Raio de renascimento (blocos)", PvPConfig.DEFAULT_SPAWN_RADIUS);
            }
            case 1 -> {
                add(rows, draft, "NativeTrees", "Usar árvores nativas", true);
                add(rows, draft, "TreeFrequency", "Frequência de árvores", .35);
                add(rows, draft, "TreeSpacing", "Espaçamento das árvores", 12);
                add(rows, draft, "StarterFrequency", "Frequência de recursos iniciais", 0.0);
                add(rows, draft, "FruitBushFrequency", "Frequência de arbustos com frutas (0 a 1)", .45);
            }
            case 2 -> {
                var interior = draft.getDocument("Interior");
                add(rows, interior, "Frequency", "Frequência de interiores", .8);
                add(rows, interior, "CaveFrequency", "Proporção de cavernas", .35);
                add(rows, interior, "CaveRoughness", "Irregularidade das câmaras naturais (0 a 1)", 0.0);
                add(rows, interior, "RoomSpacing", "Espaçamento de salas", 14);
                add(rows, interior, "RoomFrequency", "Frequência de salas", .75);
                add(rows, draft, "AdvancedMetals", "Minérios avançados e oficinas de nível 3", false);
                add(rows, draft, "MazeLootFrequency", "Frequência de saque", 0.0);
                add(rows, draft, "GliderLootChance", "Chance de planador por pote", 0.02);
                add(rows, draft, "SurfaceMazeFrequency", "Chance de labirinto elevado", 0.0);
                add(rows, draft, "MazeOnlyFrequency", "Chance de ilha sem planície", 0.0);
                add(rows, draft, "MazeSupportChance", "Chance de colunas de alvenaria (0 a 1)", 0.0);
                add(rows, draft, "MazeFacadeBlock", "Bloco de torres e contrafortes (vazio desliga)", "");
                add(rows, draft, "MazeLoopChance", "Chance de porta alternativa (0 a 1)", 0.0);
                add(rows, draft, "MazeGalleries", "Abrir salões centrais nos labirintos", false);
                add(rows, draft, "MazeSideLadders", "Adicionar escadas laterais aos labirintos", false);
                add(rows, draft, "MazeParkourChance", "Chance de circuito no telhado (0 a 1)", 0.0);
                add(rows, draft, "MazeParkourGlider", "Planador no prêmio do circuito", false);
                add(rows, interior, "LadderBlock", "Bloco de escada", "Furniture_Crude_Ladder");
                variations(rows, interior.getDocument("Floors"), "Andares");
                variations(rows, interior.getDocument("CorridorWidth"), "Corredores");
                variations(rows, interior.getDocument("RoomSize"), "Salas");
            }
            case 3 -> {
                if (entries.isEmpty()) break;
                var ore = entries.get(entry).asDocument();
                add(rows, ore, "Block", "Bloco do minério", "Ore_Thorium_Sandstone");
                add(rows, ore, "Frequency", "Frequência do veio", 0.0);
                add(rows, ore, "Spacing", "Espaçamento dos veios", 15);
                add(rows, ore, "MinRadius", "Raio mínimo", 1);
                add(rows, ore, "MaxRadius", "Raio máximo", 3);
            }
            case 4 -> {
                add(rows, draft, "ArenaFrequency", "Frequência de arenas", .55);
                add(rows, draft, "ArenaUndergroundFrequency", "Chance subterrânea", .30);
                add(rows, draft, "ArenaMinRadius", "Raio mínimo", 5);
                add(rows, draft, "ArenaMaxRadius", "Raio máximo", 13);
                add(rows, draft, "ArenaRadiusDeviation", "Desvio do raio", 3.0);
                add(rows, draft, "ArenaBlock", "Bloco do piso", "Rock_Stone_Brick");
                add(rows, matchDraft, "Guardians", "Ativar guardiões perto das arenas", false);
                add(rows, matchDraft, "GuardianChance", "Chance de guardião por arena (0 a 1)", .12);
                add(rows, matchDraft, "GuardianRole", "Criatura do encontro", "Skeleton_Fighter");
                add(rows, matchDraft, "GuardianItem", "Saque dividido por dano", "Ingredient_Scraps");
                add(rows, matchDraft, "GuardianCount", "Quantidade total do saque do guardião", 12);
                add(rows, matchDraft, "HoldArena", "Rodada de domínio da arena", false);
                add(rows, matchDraft, "ArenaRelay", "Rodada de entregas na arena", false);
                add(rows, matchDraft, "ObjectivePoints", "Pontos de vitória do objetivo", 3.0);
                add(rows, matchDraft, "RelayStages", "Entregas para vencer a rodada", 3);
                add(rows, rulesDraft, "RaceEnabled", "Ativar corrida até a arena", true);
                add(rows, rulesDraft, "RaceSeconds", "Duração da rodada da arena", 120);
                add(rows, rulesDraft, "RaceFirst", "Pontos do 1º lugar", 3);
                add(rows, rulesDraft, "RaceSecond", "Pontos do 2º lugar", 2);
                add(rows, rulesDraft, "RaceThird", "Pontos do 3º lugar", 1);
                add(rows, rulesDraft, "RaceMinDistanceRatio", "Razão mínima entre distâncias", 1.5);
                add(rows, rulesDraft, "RaceArenaMaxDistance", "Raio máximo para escolher arena", 0);
                add(rows, rulesDraft, "RaceFrontEffect", "Efeito de abate para a metade da frente", false);
                add(rows, rulesDraft, "RaceBackEffect", "Efeito de morte para a metade de trás", false);
            }
            case 5 -> {
                if (entries.isEmpty()) break;
                var bench = entries.get(entry).asDocument();
                add(rows, bench, "Block", "Bloco da mesa", "Bench_Tannery");
                add(rows, bench, "Frequency", "Frequência da mesa", 0.0);
                add(rows, bench, "MinDistance", "Distância mínima", 96);
                add(rows, bench, "MinTier", "Nível mínimo da mesa", 1);
                add(rows, bench, "MaxTier", "Nível máximo da mesa", 1);
                add(rows, bench, "Radius", "Raio da zona", 6);
                add(rows, bench, "FloorBlock", "Bloco do piso", "Rock_Stone_Cobble");
            }
            case 6 -> {
                add(rows, rulesDraft, "CreatureDistance", "Distância mínima da fauna", 28);
                add(rows, rulesDraft, "CreaturePointsHp", "HP por ponto de abate", 100);
                draft.putIfAbsent("Fauna", new BsonDocument());
                var fauna = draft.getDocument("Fauna");
                add(rows, fauna, "SpawnSeconds", "Intervalo de tentativa (segundos)", IslandFauna.INTERVAL);
                add(rows, fauna, "RegionSize", "Tamanho das regiões (0 desliga)", 0);
                add(rows, fauna, "HostileChance", "Chance de região hostil (0 a 1)", .4);
                add(rows, fauna, "HunterChance", "Chance de caçador adicional (0 a 1)", IslandFauna.HUNTER_CHANCE);
                add(rows, fauna, "CalmRoles", "Criaturas tranquilas (IDs com vírgulas)", IslandFauna.CALM);
                add(rows, fauna, "HostileRoles", "Criaturas hostis (IDs com vírgulas)", IslandFauna.HOSTILE);
                fauna.putIfAbsent("Hunter", new BsonDocument());
                var hunter = fauna.getDocument("Hunter");
                add(rows, hunter, "MinHealth", "Caçador · vida base mínima", HunterSettings.HEALTH_MIN);
                add(rows, hunter, "MaxHealth", "Caçador · vida base máxima", HunterSettings.HEALTH_MAX);
                add(rows, hunter, "MinMeleeDamage", "Caçador · dano corpo a corpo mínimo", HunterSettings.MELEE_MIN);
                add(rows, hunter, "MaxMeleeDamage", "Caçador · dano corpo a corpo máximo", HunterSettings.MELEE_MAX);
                add(rows, hunter, "MinRangedDamage", "Caçador · dano de arco mínimo", HunterSettings.RANGED_MIN);
                add(rows, hunter, "MaxRangedDamage", "Caçador · dano de arco máximo", HunterSettings.RANGED_MAX);
                add(rows, hunter, "MinArmorPieces", "Caçador · mínimo de peças de armadura", HunterSettings.ARMOR_MIN);
                add(rows, hunter, "MaxArmorPieces", "Caçador · máximo de peças de armadura", HunterSettings.ARMOR_MAX);
                add(rows, hunter, "DaggerChance", "Caçador · chance de adagas (0 a 1)", HunterSettings.DAGGER_CHANCE);
                add(rows, hunter, "ShieldChance", "Caçador · chance de escudo (0 a 1)", HunterSettings.SHIELD_CHANCE);
                add(rows, hunter, "CombatSpeedChance", "Chance de cadência (0 a 1)", HunterSettings.COMBAT_SPEED_CHANCE);
                add(rows, hunter, "MinCombatSpeedPercent", "Caçador · cadência mín. (%)", 0);
                add(rows, hunter, "MaxCombatSpeedPercent", "Caçador · cadência máx. (%)", 0);
                add(rows, hunter, "Swords", "Espadas dos caçadores", HunterSettings.SWORDS);
                add(rows, hunter, "Daggers", "Adagas dos caçadores", HunterSettings.DAGGERS);
                add(rows, hunter, "Bows", "Arcos curtos dos caçadores", HunterSettings.BOWS);
                add(rows, hunter, "Shields", "Escudos dos caçadores", HunterSettings.SHIELDS);
                add(rows, hunter, "Armor", "Armaduras dos caçadores", HunterSettings.ARMOR);
            }
            case 7 -> {
                add(rows, matchDraft, "Hunts", "Ativar contratos pessoais de caça", false);
                add(rows, matchDraft, "HuntKills", "Abates do contrato", 3);
                add(rows, matchDraft, "HuntItem", "ID do item de recompensa", "PvP_Potion_Speed");
                add(rows, matchDraft, "HuntItemCount", "Quantidade de itens (0 desliga)", 2);
                add(rows, matchDraft, "HuntLoot", "Sortear saque extra da criatura", false);
                add(rows, matchDraft, "HuntPoints", "Pontos de vitória do contrato", 0.0);
                draft.putIfAbsent("PotionLoot", new BsonDocument());
                var potions = draft.getDocument("PotionLoot");
                add(rows, potions, "StarterTorchChance", "Chance de tochas em suprimentos (0 a 1)", 0.0);
                add(rows, potions, "MazeTorchChance", "Chance de tochas no labirinto (0 a 1)", 0.0);
                add(rows, potions, "HookshotChance", "Chance de gancho por pote de labirinto (0 a 1)", 0.0);
                add(rows, potions, "RuneChance", "Chance de runa por pote de labirinto (0 a 1)", 0.0);
                add(rows, potions, "RuneShardChance", "Chance de fragmentos por pote de labirinto (0 a 1)", 0.0);
                add(rows, potions, "BuildingMaterialChance", "Chance de blocos de construção por pote", 0.0);
                add(rows, potions, "AdvancedMaterialChance", "Chance base de materiais avançados por pote", 0.0);
                double advanced = potions.getNumber("AdvancedMaterialChance", new BsonDouble(0)).doubleValue();
                add(rows, potions, "MediumLeatherChance", "Chance de couro médio por pote (0 a 1)",
                    PotionLoot.legacyLeatherChance(advanced));
                add(rows, potions, "RuneShardCount", "Quantidade de fragmentos por saque", 2);
                add(rows, potions, "TorchCount", "Tochas por saque", 4);
                add(rows, potions, "Chance", "Chance de poção por pote (0 a 1)", PotionLoot.DEFAULT_CHANCE);
                for (var potion : PotionLoot.Potion.values()) {
                    add(rows, potions, potion.key(), "Peso • " + potion.label(), potion.defaultWeight());
                }
            }
            case 8 -> {
                add(rows, matchDraft, "TeamMode", "Times (OFF, AUTO, CHOICE)", "OFF");
                add(rows, matchDraft, "TeamCount", "Quantidade de times", 2);
                add(rows, matchDraft, "TeamMean", "Usar média dos pontos do time", false);
                add(rows, matchDraft, "TeamArena", "Arena por time (INDIVIDUAL, BEST, SUM)", "INDIVIDUAL");
            }
            case 9 -> {
                add(rows, matchDraft, "BotHookshot", "Bots usam Hookshot quando têm um gancho", true);
                add(rows, matchDraft, "BotRanged", "Bots usam arcos e munição", true);
                add(rows, matchDraft, "BotMining", "Bots mineram veios com picaretas", true);
                add(rows, matchDraft, "BotGlider", "Bots usam planadores em descidas", true);
                add(rows, matchDraft, "BotBuilding", "Bots colocam blocos para vencer obstáculos", true);
                add(rows, matchDraft, "BotCount", "Quantidade de bots (0 desliga)", 0);
                add(rows, matchDraft, "BotDifficulty", "Dificuldade dos bots (1 a 10)", 3);
                add(rows, matchDraft, "BotAggression", "Agressividade dos bots (0 a 100)", 50);
                add(rows, matchDraft, "BotAttackBias", "Preferência por ataque dos bots (0 a 100)", 50);
                add(rows, matchDraft, "HuntersTargetBots", "Caçadores também atacam bots jogadores", false);
                add(rows, matchDraft, "BotHealthPercent", "Bots jogadores · ajuste de vida (%)", 0);
                add(rows, matchDraft, "BotDamagePercent", "Bots jogadores · ajuste de dano (%)", 0);
                add(rows, matchDraft, "BotSpeedPercent", "Deslocamento dos bots (%)", 0);
                add(rows, matchDraft, "BotCombatSpeedPercent", "Cadência dos bots (%)", 0);
                add(rows, matchDraft, "BotCombatLog", "Registrar combates dos bots no servidor", false);
            }
            case 10 -> {
                add(rows, rulesDraft, "VictoryMode", "Modo de vitória", "COMBINED");
                add(rows, rulesDraft, "VictoryScore", "Meta de vitória", 10);
                add(rows, matchDraft, "StartingHatchet", "Começar com machado de madeira", true);
                add(rows, matchDraft, "StartingWeapons", "Começar com armas básicas", true);
                add(rows, matchDraft, "StartingSwordAndShield", "Usar espada e escudo no lugar das adagas", false);
                add(rows, rulesDraft, "CountNonPlayerKills", "Pontuar abates de criaturas", true);
                add(rows, rulesDraft, "CountNonPlayerDeaths", "Registrar mortes por criaturas", true);
                add(rows, rulesDraft, "SubtractDeaths", "Subtrair mortes do total", false);
                add(rows, matchDraft, "Vendors", "Ativar mercadores nas oficinas", false);
                add(rows, matchDraft, "VendorChance", "Chance de mercador por oficina (0 a 1)", .4);
                add(rows, rulesDraft, "EffectsByScore", "Calcular efeitos pela pontuação", false);
                add(rows, rulesDraft, "AllowNegativeScore", "Permitir total negativo", true);
                add(rows, rulesDraft, "EffectPlayerKills", "Aplicar efeito por abater jogador", true);
                add(rows, rulesDraft, "EffectEntityKills", "Aplicar efeito por abater criatura", false);
                add(rows, rulesDraft, "EffectPlayerDeaths", "Aplicar efeito por morte PvP", true);
                add(rows, rulesDraft, "EffectEntityDeaths", "Aplicar efeito por morte por criatura", false);
                add(rows, rulesDraft, "KillHealthPercent", "Vida por abate (%)", 0.0);
                add(rows, rulesDraft, "KillDamagePercent", "Dano por abate (%)", 0.0);
                add(rows, rulesDraft, "DeathHealthPercent", "Vida por morte (%)", 0.0);
                add(rows, rulesDraft, "DeathDamagePercent", "Dano por morte (%)", 0.0);
                add(rows, rulesDraft, "ScoreHealthPercent", "Vida por ponto (%)", 0.0);
                add(rows, rulesDraft, "ScoreDamagePercent", "Dano por ponto (%)", 0.0);
            }
            case 11 -> {
                add(rows, draft, "LaunchStations", "Ativar estações de impulso", false);
                add(rows, draft, "StationFrequency", "Chance de estação por ilha (0 a 1)", .85);
                add(rows, draft, "LaunchUpward", "Impulso vertical (8 a 56)", 30.0);
                add(rows, draft, "LaunchForward", "Impulso horizontal (0 a 32)", 16.0);
                add(rows, draft, "FastTravel", "Ativar viagem rápida entre estações", false);
                add(rows, draft, "TransitMapMarkers", "Marcar estações e arena ativa no mapa", false);
                add(rows, draft, "ArenaMapMarkers", "Marcar arenas descobertas no mapa", false);
                add(rows, draft, "WorkshopMapMarkers", "Marcar mesas de trabalho no mapa", false);
                add(rows, draft, "Guideposts", "Gerar placas de orientação", false);
                add(rows, draft, "HookAnchorChance", "Chance de âncoras por ponte (0 a 1)", 0.0);
                add(rows, draft, "IslandHookAnchorChance", "Chance de âncoras por borda de ilha (0 a 1)", 0.0);
                add(rows, draft, "HookAnchorSpacing", "Intervalo entre âncoras (8 a 14 blocos)", 12);
                add(rows, draft, "ShortcutChance", "Chance de atalho de pulos entre ilhas", 0.0);
                add(rows, draft, "ShortcutGap", "Vão máximo do atalho (blocos)", 72);
                add(rows, draft, "TravelRange", "Alcance da viagem (blocos)", 480);
                add(rows, draft, "TravelWait", "Espera para viajar (segundos)", 5);
                add(rows, draft, "TravelCooldown", "Recarga da viagem (segundos)", 45);
            }
        }
        return rows;
    }

    private static void variations(List<Field> rows, BsonDocument document, String label) {
        add(rows, document, "Min", label + " — mínimo", 1);
        add(rows, document, "Max", label + " — máximo", 3);
        add(rows, document, "Deviation", label + " — desvio", 1.0);
    }

    private static void add(List<Field> fields, BsonDocument owner, String key, String label, Object fallback) {
        BsonValue value = switch (fallback) {
            case Integer number -> new BsonInt32(number);
            case Double number -> new BsonDouble(number);
            case Boolean flag -> BsonBoolean.valueOf(flag);
            case String text -> new BsonString(text);
            default -> throw new IllegalArgumentException(key);
        };
        fields.add(new Field(owner, key, label, value));
    }

    public static final class Data {
        private String action;
        private String index;
        private String text;
        private Boolean checked;

        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (data, value) -> data.action = value, data -> data.action).add()
            .append(new KeyedCodec<>("Index", Codec.STRING), (data, value) -> data.index = value, data -> data.index).add()
            .append(new KeyedCodec<>("@Checked", Codec.BOOLEAN), (data, value) -> data.checked = value, data -> data.checked).add()
            .append(new KeyedCodec<>("@Text", Codec.STRING), (data, value) -> data.text = value, data -> data.text).add()
            .build();
    }
}
