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
import dev.pvparena.util.L10n;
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
    private static final List<String> TABS = List.of("pvp.terrain.tab.islands", "pvp.terrain.tab.plants", "pvp.terrain.tab.underground", "pvp.terrain.tab.ores", "pvp.terrain.tab.arenas", "pvp.terrain.tab.workshops",
        "pvp.terrain.tab.wildlife", "pvp.terrain.tab.loot", "pvp.terrain.tab.teams", "pvp.terrain.tab.bots", "pvp.terrain.tab.rules", "pvp.terrain.tab.transit");
    private static final Set<String> BLOCK_FIELDS = Set.of("BaseBlock", "SurfaceBlock", "BridgeBlock", "BridgeStairsBlock",
        "ArenaBlock", "LadderBlock", "LightBlock", "MazeFacadeBlock", "Block", "FloorBlock", "LightVariants");

    private final World world;
    private final PvPConfig config;
    private BsonDocument draft;
    private BsonDocument rulesBaseline;
    private BsonDocument rulesDraft;
    private final Map<String, String> invalid = new HashMap<>();
    private BsonDocument baseline;
    private String status;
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
        status = L10n.text(player, "pvp.terrain.status.regenerate");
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
            String label = L10n.text(playerRef, TABS.get(i));
            cmd.set(selector + ".Text", i == tab ? "[" + label + "]" : label);
            event(evt, selector, "tab", i);
        }
        cmd.set("#Status.Text", status);
        cmd.set("#Heading.Text", L10n.text(playerRef, TABS.get(tab)));
        cmd.set("#SectionHelp.Text", L10n.text(playerRef, TerrainFieldHelp.section(tab)));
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
            cmd.set("#Status.Text", L10n.text(playerRef, "pvp.terrain.status.pick", caption(picking)));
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
            cmd.set("#Index.Text", L10n.text(playerRef, "pvp.terrain.status.preview"));
            renderInfo(cmd, 0, preview);
            return;
        }

        List<Field> fields = fields(entries);
        if (array) {
            cmd.set("#Index.Text", entries.isEmpty() ? L10n.text(playerRef, "pvp.terrain.status.empty") : (entry + 1) + "/" + entries.size());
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
            var lines = matches.isEmpty() ? List.of(L10n.text(playerRef, "pvp.terrain.status.noCreatures"))
                : matches.subList(from, Math.min(from + ROWS, matches.size()));
            renderInfo(cmd, 0, lines);
        }
    }

    private String caption(Field field) {
        return L10n.text(playerRef, field.label());
    }

    private void renderFields(UICommandBuilder cmd, UIEventBuilder evt) {
        for (int row = 0; row < visibleFields.size(); row++) {
            Field field = visibleFields.get(row);
            cmd.append("#Fields", "TerrainField.ui");
            String selector = "#Fields[" + row + "]";
            cmd.set(selector + " #Caption.Text", caption(field));
            cmd.set(selector + " #Help.Text", L10n.text(playerRef, TerrainFieldHelp.field(field)));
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
                    show(L10n.text(playerRef, "pvp.terrain.status.invalidEntry"));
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
                    status = L10n.text(playerRef, "pvp.terrain.status.overwriteNameChanged");
                    sendUpdate(new UICommandBuilder().set("#Overwrite.Visible", false)
                        .set("#CancelOverwrite.Visible", false).set("#Status.Text", status));
                }
                return;
            }
            case "cancelOverwrite" -> {
                pendingOverwrite = null;
                status = L10n.text(playerRef, "pvp.terrain.status.overwriteCanceled");
            }
            case "export", "import", "overwrite" -> {
                var confirmation = data.action.equals("overwrite") ? pendingOverwrite : null;
                if (data.action.equals("overwrite") && (confirmation == null || !confirmation.name().equals(profileName))) return;
                pendingOverwrite = null;
                try {
                    if (!data.action.equals("import")) {
                        if (!invalid.isEmpty()) throw new IllegalArgumentException(L10n.text(playerRef, "pvp.terrain.status.invalidExport"));
                        SettingsProfiles.decodeRules(rulesDraft);
                        TerrainSettings.validate(world, draft);
                        var file = SettingsProfiles.export(profileName, draft, rulesDraft, confirmation);
                        status = L10n.text(playerRef, "pvp.terrain.status.exported", file.getParent().getFileName(), file.getFileName());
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
                        status = L10n.text(playerRef, "pvp.terrain.status.profileImported");
                    }
                } catch (SettingsProfiles.ProfileExists exists) {
                    pendingOverwrite = exists.profile();
                    status = L10n.text(playerRef, "pvp.terrain.status.overwrite", pendingOverwrite.name());
                } catch (IOException | WorldGenLoadException | RuntimeException error) {
                    status = error.getMessage() == null ? L10n.text(playerRef, "pvp.terrain.status.profileError") : error.getMessage();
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
                    show(L10n.text(playerRef, "pvp.terrain.status.invalidField"));
                    return;
                }
                try {
                    if (data.action.equals("preview")) {
                        preview = TerrainSettings.preview(world, draft, playerRef);
                        status = L10n.text(playerRef, "pvp.terrain.status.previewDetails");
                    } else if (config.iniciado() || IslandSpawns.isStarting(world) || IslandTerrainReset.isRunning(world)) {
                        show(L10n.text(playerRef, "pvp.terrain.status.saveBetweenMatches"));
                        return;
                    } else {
                        if (!SettingsProfiles.rules(config).equals(rulesBaseline)) {
                            throw new IOException(L10n.text(playerRef, "pvp.terrain.status.rulesChanged"));
                        }
                        var settings = SettingsProfiles.decodeRules(rulesDraft);
                        TerrainSettings.save(world, baseline, draft);
                        baseline = BsonDocument.parse(draft.toJson());
                        config.applySettings(settings);
                        rulesBaseline = SettingsProfiles.rules(config);
                        setRulesDraft(BsonDocument.parse(rulesBaseline.toJson()));
                        store.saveAllResources();
                        dev.pvparena.state.GameManager.refreshEffects(world);
                        status = L10n.text(playerRef, "pvp.terrain.status.saved");
                    }
                } catch (IOException | WorldGenLoadException | RuntimeException error) {
                    show(error.getMessage() == null ? L10n.text(playerRef, "pvp.terrain.status.settingsError") : error.getMessage());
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
                + (c.decorative() ? L10n.text(playerRef, "pvp.terrain.status.decorative")
                    : c.eligible() ? "" : L10n.text(playerRef, "pvp.terrain.status.terrestrial"))).toList();
    }

    private List<Field> fields(BsonArray entries) {
        var rows = new ArrayList<Field>();
        switch (tab) {
            case 0 -> {
                add(rows, draft, "ShapeVariation", "pvp.terrain.field.ShapeVariation", 0.0);
                add(rows, draft, "Spacing", "pvp.terrain.field.Spacing", 112);
                add(rows, draft, "Frequency", "pvp.terrain.field.Frequency", .8);
                add(rows, draft, "MinRadius", "pvp.terrain.field.MinRadius", 10);
                add(rows, draft, "MaxRadius", "pvp.terrain.field.MaxRadius", 42);
                add(rows, draft, "MinSurfaceY", "pvp.terrain.field.MinSurfaceY", 85);
                add(rows, draft, "MaxSurfaceY", "pvp.terrain.field.MaxSurfaceY", 245);
                add(rows, draft, "Layers", "pvp.terrain.field.Layers", 2);
                add(rows, draft, "Thickness", "pvp.terrain.field.Thickness", 18);
                add(rows, draft, "NaturalDistribution", "pvp.terrain.field.NaturalDistribution", false);
                add(rows, draft, "IslandSupportChance", "pvp.terrain.field.IslandSupportChance", 0.0);
                add(rows, draft, "MinIslandGap", "pvp.terrain.field.MinIslandGap", 7);
                add(rows, draft, "BridgeRange", "pvp.terrain.field.BridgeRange", 0);
                add(rows, draft, "LakeFrequency", "pvp.terrain.field.LakeFrequency", 0.0);
                add(rows, draft, "LakeWaterfallChance", "pvp.terrain.field.LakeWaterfallChance", 0.0);
                add(rows, draft, "LavaPoolChance", "pvp.terrain.field.LavaPoolChance", 0.0);
                add(rows, draft, "LavaFallChance", "pvp.terrain.field.LavaFallChance", 0.0);
                add(rows, draft, "BottomWaterLevel", "pvp.terrain.field.BottomWaterLevel", -2);
                add(rows, draft, "OceanRampChance", "pvp.terrain.field.OceanRampChance", 0.0);
                add(rows, draft, "OceanRampMaxRise", "pvp.terrain.field.OceanRampMaxRise", 28);
                add(rows, draft, "LightSpacing", "pvp.terrain.field.LightSpacing", 0);
                add(rows, draft, "LightRegionSize", "pvp.terrain.field.LightRegionSize", 0);
                add(rows, draft, "DarkRegionChance", "pvp.terrain.field.DarkRegionChance", .18);
                add(rows, draft, "BrightRegionChance", "pvp.terrain.field.BrightRegionChance", .25);
                add(rows, draft, "LightBlock", "pvp.terrain.field.LightBlock", "Rock_Crystal_Blue_Block");
                add(rows, draft, "LightVariants", "pvp.terrain.field.LightVariants", "");
                add(rows, draft, "RockFrequency", "pvp.terrain.field.RockFrequency", 0.0);
                add(rows, draft, "BridgeWidth", "pvp.terrain.field.BridgeWidth", 3);
                add(rows, draft, "ConnectIslands", "pvp.terrain.field.ConnectIslands", false);
                add(rows, draft, "ConnectLayers", "pvp.terrain.field.ConnectLayers", true);
                add(rows, draft, "BaseBlock", "pvp.terrain.field.BaseBlock", "Rock_Stone");
                add(rows, draft, "SurfaceBlock", "pvp.terrain.field.SurfaceBlock", "Soil_Grass");
                add(rows, draft, "BridgeBlock", "pvp.terrain.field.BridgeBlock", "Wood_Softwood_Planks");
                add(rows, draft, "BridgeStairsBlock", "pvp.terrain.field.BridgeStairsBlock", "");
                add(rows, draft, "NativeWorldStructure", "pvp.terrain.field.NativeWorldStructure", "");
                add(rows, draft, "NativeBiomeSurface", "pvp.terrain.field.NativeBiomeSurface", false);
                add(rows, draft, "Environment", "pvp.terrain.field.Environment", "Env_PvP_Islands");
                add(rows, draft, "Tint", "pvp.terrain.field.Tint", "#79A05B");
                add(rows, rulesDraft, "SpawnRadius", "pvp.terrain.field.SpawnRadius", PvPConfig.DEFAULT_SPAWN_RADIUS);
                add(rows, rulesDraft, "RespawnMinRadius", "pvp.terrain.field.RespawnMinRadius", 0);
                add(rows, rulesDraft, "RespawnRadius", "pvp.terrain.field.RespawnRadius", PvPConfig.DEFAULT_SPAWN_RADIUS);
            }
            case 1 -> {
                add(rows, draft, "NativeTrees", "pvp.terrain.field.NativeTrees", true);
                add(rows, draft, "TreeFrequency", "pvp.terrain.field.TreeFrequency", .35);
                add(rows, draft, "TreeSpacing", "pvp.terrain.field.TreeSpacing", 12);
                add(rows, draft, "StarterFrequency", "pvp.terrain.field.StarterFrequency", 0.0);
                add(rows, draft, "FruitBushFrequency", "pvp.terrain.field.FruitBushFrequency", .45);
            }
            case 2 -> {
                var interior = draft.getDocument("Interior");
                add(rows, interior, "Frequency", "pvp.terrain.field.interiorFrequency", .8);
                add(rows, interior, "CaveFrequency", "pvp.terrain.field.CaveFrequency", .35);
                add(rows, interior, "CaveRoughness", "pvp.terrain.field.CaveRoughness", 0.0);
                add(rows, interior, "RoomSpacing", "pvp.terrain.field.RoomSpacing", 14);
                add(rows, interior, "RoomFrequency", "pvp.terrain.field.RoomFrequency", .75);
                add(rows, draft, "AdvancedMetals", "pvp.terrain.field.AdvancedMetals", false);
                add(rows, draft, "MazeLootFrequency", "pvp.terrain.field.MazeLootFrequency", 0.0);
                add(rows, draft, "GliderLootChance", "pvp.terrain.field.GliderLootChance", 0.02);
                add(rows, draft, "SurfaceMazeFrequency", "pvp.terrain.field.SurfaceMazeFrequency", 0.0);
                add(rows, draft, "MazeOnlyFrequency", "pvp.terrain.field.MazeOnlyFrequency", 0.0);
                add(rows, draft, "MazeSupportChance", "pvp.terrain.field.MazeSupportChance", 0.0);
                add(rows, draft, "MazeFacadeBlock", "pvp.terrain.field.MazeFacadeBlock", "");
                add(rows, draft, "MazeLoopChance", "pvp.terrain.field.MazeLoopChance", 0.0);
                add(rows, draft, "MazeGalleries", "pvp.terrain.field.MazeGalleries", false);
                add(rows, draft, "MazeSideLadders", "pvp.terrain.field.MazeSideLadders", false);
                add(rows, draft, "MazeParkourChance", "pvp.terrain.field.MazeParkourChance", 0.0);
                add(rows, draft, "MazeParkourGlider", "pvp.terrain.field.MazeParkourGlider", false);
                add(rows, interior, "LadderBlock", "pvp.terrain.field.LadderBlock", "Furniture_Crude_Ladder");
                variations(rows, interior.getDocument("Floors"), "pvp.terrain.variation.floors");
                variations(rows, interior.getDocument("CorridorWidth"), "pvp.terrain.variation.corridors");
                variations(rows, interior.getDocument("RoomSize"), "pvp.terrain.variation.rooms");
            }
            case 3 -> {
                if (entries.isEmpty()) break;
                var ore = entries.get(entry).asDocument();
                add(rows, ore, "Block", "pvp.terrain.field.oreBlock", "Ore_Thorium_Sandstone");
                add(rows, ore, "Frequency", "pvp.terrain.field.oreFrequency", 0.0);
                add(rows, ore, "Spacing", "pvp.terrain.field.oreSpacing", 15);
                add(rows, ore, "MinRadius", "pvp.terrain.field.MinRadius", 1);
                add(rows, ore, "MaxRadius", "pvp.terrain.field.MaxRadius", 3);
            }
            case 4 -> {
                add(rows, draft, "ArenaFrequency", "pvp.terrain.field.ArenaFrequency", .55);
                add(rows, draft, "ArenaUndergroundFrequency", "pvp.terrain.field.ArenaUndergroundFrequency", .30);
                add(rows, draft, "ArenaMinRadius", "pvp.terrain.field.ArenaMinRadius", 5);
                add(rows, draft, "ArenaMaxRadius", "pvp.terrain.field.ArenaMaxRadius", 13);
                add(rows, draft, "ArenaRadiusDeviation", "pvp.terrain.field.ArenaRadiusDeviation", 3.0);
                add(rows, draft, "ArenaBlock", "pvp.terrain.field.ArenaBlock", "Rock_Stone_Brick");
                add(rows, matchDraft, "Guardians", "pvp.terrain.field.Guardians", false);
                add(rows, matchDraft, "GuardianChance", "pvp.terrain.field.GuardianChance", .12);
                add(rows, matchDraft, "GuardianRole", "pvp.terrain.field.GuardianRole", "Skeleton_Fighter");
                add(rows, matchDraft, "GuardianItem", "pvp.terrain.field.GuardianItem", "Ingredient_Scraps");
                add(rows, matchDraft, "GuardianCount", "pvp.terrain.field.GuardianCount", 12);
                add(rows, matchDraft, "HoldArena", "pvp.terrain.field.HoldArena", false);
                add(rows, matchDraft, "ArenaRelay", "pvp.terrain.field.ArenaRelay", false);
                add(rows, matchDraft, "ObjectivePoints", "pvp.terrain.field.ObjectivePoints", 3.0);
                add(rows, matchDraft, "RelayStages", "pvp.terrain.field.RelayStages", 3);
                add(rows, rulesDraft, "RaceEnabled", "pvp.terrain.field.RaceEnabled", true);
                add(rows, rulesDraft, "RaceSeconds", "pvp.terrain.field.RaceSeconds", 120);
                add(rows, rulesDraft, "RaceFirst", "pvp.terrain.field.RaceFirst", 3);
                add(rows, rulesDraft, "RaceSecond", "pvp.terrain.field.RaceSecond", 2);
                add(rows, rulesDraft, "RaceThird", "pvp.terrain.field.RaceThird", 1);
                add(rows, rulesDraft, "RaceMinDistanceRatio", "pvp.terrain.field.RaceMinDistanceRatio", 1.5);
                add(rows, rulesDraft, "RaceArenaMaxDistance", "pvp.terrain.field.RaceArenaMaxDistance", 0);
                add(rows, rulesDraft, "RaceFrontEffect", "pvp.terrain.field.RaceFrontEffect", false);
                add(rows, rulesDraft, "RaceBackEffect", "pvp.terrain.field.RaceBackEffect", false);
            }
            case 5 -> {
                if (entries.isEmpty()) break;
                var bench = entries.get(entry).asDocument();
                add(rows, bench, "Block", "pvp.terrain.field.benchBlock", "Bench_Tannery");
                add(rows, bench, "Frequency", "pvp.terrain.field.benchFrequency", 0.0);
                add(rows, bench, "MinDistance", "pvp.terrain.field.MinDistance", 96);
                add(rows, bench, "MinTier", "pvp.terrain.field.MinTier", 1);
                add(rows, bench, "MaxTier", "pvp.terrain.field.MaxTier", 1);
                add(rows, bench, "Radius", "pvp.terrain.field.Radius", 6);
                add(rows, bench, "FloorBlock", "pvp.terrain.field.FloorBlock", "Rock_Stone_Cobble");
            }
            case 6 -> {
                add(rows, rulesDraft, "CreatureDistance", "pvp.terrain.field.CreatureDistance", 28);
                add(rows, rulesDraft, "CreaturePointsHp", "pvp.terrain.field.CreaturePointsHp", 100);
                draft.putIfAbsent("pvp.terrain.tab.wildlife", new BsonDocument());
                var fauna = draft.getDocument("pvp.terrain.tab.wildlife");
                add(rows, fauna, "SpawnSeconds", "pvp.terrain.field.SpawnSeconds", IslandFauna.INTERVAL);
                add(rows, fauna, "RegionSize", "pvp.terrain.field.RegionSize", 0);
                add(rows, fauna, "HostileChance", "pvp.terrain.field.HostileChance", .4);
                add(rows, fauna, "HunterChance", "pvp.terrain.field.HunterChance", IslandFauna.HUNTER_CHANCE);
                add(rows, fauna, "CalmRoles", "pvp.terrain.field.CalmRoles", IslandFauna.CALM);
                add(rows, fauna, "HostileRoles", "pvp.terrain.field.HostileRoles", IslandFauna.HOSTILE);
                fauna.putIfAbsent("Hunter", new BsonDocument());
                var hunter = fauna.getDocument("Hunter");
                add(rows, hunter, "MinHealth", "pvp.terrain.field.MinHealth", HunterSettings.HEALTH_MIN);
                add(rows, hunter, "MaxHealth", "pvp.terrain.field.MaxHealth", HunterSettings.HEALTH_MAX);
                add(rows, hunter, "MinMeleeDamage", "pvp.terrain.field.MinMeleeDamage", HunterSettings.MELEE_MIN);
                add(rows, hunter, "MaxMeleeDamage", "pvp.terrain.field.MaxMeleeDamage", HunterSettings.MELEE_MAX);
                add(rows, hunter, "MinRangedDamage", "pvp.terrain.field.MinRangedDamage", HunterSettings.RANGED_MIN);
                add(rows, hunter, "MaxRangedDamage", "pvp.terrain.field.MaxRangedDamage", HunterSettings.RANGED_MAX);
                add(rows, hunter, "MinArmorPieces", "pvp.terrain.field.MinArmorPieces", HunterSettings.ARMOR_MIN);
                add(rows, hunter, "MaxArmorPieces", "pvp.terrain.field.MaxArmorPieces", HunterSettings.ARMOR_MAX);
                add(rows, hunter, "DaggerChance", "pvp.terrain.field.DaggerChance", HunterSettings.DAGGER_CHANCE);
                add(rows, hunter, "ShieldChance", "pvp.terrain.field.ShieldChance", HunterSettings.SHIELD_CHANCE);
                add(rows, hunter, "CombatSpeedChance", "pvp.terrain.field.CombatSpeedChance", HunterSettings.COMBAT_SPEED_CHANCE);
                add(rows, hunter, "MinCombatSpeedPercent", "pvp.terrain.field.MinCombatSpeedPercent", 0);
                add(rows, hunter, "MaxCombatSpeedPercent", "pvp.terrain.field.MaxCombatSpeedPercent", 0);
                add(rows, hunter, "Swords", "pvp.terrain.field.Swords", HunterSettings.SWORDS);
                add(rows, hunter, "Daggers", "pvp.terrain.field.Daggers", HunterSettings.DAGGERS);
                add(rows, hunter, "Bows", "pvp.terrain.field.Bows", HunterSettings.BOWS);
                add(rows, hunter, "Shields", "pvp.terrain.field.Shields", HunterSettings.SHIELDS);
                add(rows, hunter, "Armor", "pvp.terrain.field.Armor", HunterSettings.ARMOR);
            }
            case 7 -> {
                add(rows, matchDraft, "Hunts", "pvp.terrain.field.Hunts", false);
                add(rows, matchDraft, "HuntKills", "pvp.terrain.field.HuntKills", 3);
                add(rows, matchDraft, "HuntItem", "pvp.terrain.field.HuntItem", "PvP_Potion_Speed");
                add(rows, matchDraft, "HuntItemCount", "pvp.terrain.field.HuntItemCount", 2);
                add(rows, matchDraft, "HuntLoot", "pvp.terrain.field.HuntLoot", false);
                add(rows, matchDraft, "HuntPoints", "pvp.terrain.field.HuntPoints", 0.0);
                draft.putIfAbsent("PotionLoot", new BsonDocument());
                var potions = draft.getDocument("PotionLoot");
                add(rows, potions, "StarterTorchChance", "pvp.terrain.field.StarterTorchChance", 0.0);
                add(rows, potions, "MazeTorchChance", "pvp.terrain.field.MazeTorchChance", 0.0);
                add(rows, potions, "HookshotChance", "pvp.terrain.field.HookshotChance", 0.0);
                add(rows, potions, "RuneChance", "pvp.terrain.field.RuneChance", 0.0);
                add(rows, potions, "RuneShardChance", "pvp.terrain.field.RuneShardChance", 0.0);
                add(rows, potions, "BuildingMaterialChance", "pvp.terrain.field.BuildingMaterialChance", 0.0);
                add(rows, potions, "AdvancedMaterialChance", "pvp.terrain.field.AdvancedMaterialChance", 0.0);
                double advanced = potions.getNumber("AdvancedMaterialChance", new BsonDouble(0)).doubleValue();
                add(rows, potions, "MediumLeatherChance", "pvp.terrain.field.MediumLeatherChance",
                    PotionLoot.legacyLeatherChance(advanced));
                add(rows, potions, "RuneShardCount", "pvp.terrain.field.RuneShardCount", 2);
                add(rows, potions, "TorchCount", "pvp.terrain.field.TorchCount", 4);
                add(rows, potions, "Chance", "pvp.terrain.field.Chance", PotionLoot.DEFAULT_CHANCE);
                for (var potion : PotionLoot.Potion.values()) {
                    add(rows, potions, potion.key(), "pvp.terrain.potion." + potion.key(), potion.defaultWeight());
                }
            }
            case 8 -> {
                add(rows, matchDraft, "TeamMode", "pvp.terrain.field.TeamMode", "OFF");
                add(rows, matchDraft, "TeamCount", "pvp.terrain.field.TeamCount", 2);
                add(rows, matchDraft, "TeamMean", "pvp.terrain.field.TeamMean", false);
                add(rows, matchDraft, "TeamArena", "pvp.terrain.field.TeamArena", "INDIVIDUAL");
            }
            case 9 -> {
                add(rows, matchDraft, "BotHookshot", "pvp.terrain.field.BotHookshot", true);
                add(rows, matchDraft, "BotRanged", "pvp.terrain.field.BotRanged", true);
                add(rows, matchDraft, "BotMining", "pvp.terrain.field.BotMining", true);
                add(rows, matchDraft, "BotGlider", "pvp.terrain.field.BotGlider", true);
                add(rows, matchDraft, "BotBuilding", "pvp.terrain.field.BotBuilding", true);
                add(rows, matchDraft, "BotCount", "pvp.terrain.field.BotCount", 0);
                add(rows, matchDraft, "BotDifficulty", "pvp.terrain.field.BotDifficulty", 3);
                add(rows, matchDraft, "BotAggression", "pvp.terrain.field.BotAggression", 50);
                add(rows, matchDraft, "BotAttackBias", "pvp.terrain.field.BotAttackBias", 50);
                add(rows, matchDraft, "HuntersTargetBots", "pvp.terrain.field.HuntersTargetBots", false);
                add(rows, matchDraft, "BotHealthPercent", "pvp.terrain.field.BotHealthPercent", 0);
                add(rows, matchDraft, "BotDamagePercent", "pvp.terrain.field.BotDamagePercent", 0);
                add(rows, matchDraft, "BotSpeedPercent", "pvp.terrain.field.BotSpeedPercent", 0);
                add(rows, matchDraft, "BotCombatSpeedPercent", "pvp.terrain.field.BotCombatSpeedPercent", 0);
                add(rows, matchDraft, "BotCombatLog", "pvp.terrain.field.BotCombatLog", false);
            }
            case 10 -> {
                add(rows, rulesDraft, "VictoryMode", "pvp.terrain.field.VictoryMode", "COMBINED");
                add(rows, rulesDraft, "VictoryScore", "pvp.terrain.field.VictoryScore", 10);
                add(rows, matchDraft, "StartingHatchet", "pvp.terrain.field.StartingHatchet", true);
                add(rows, matchDraft, "StartingWeapons", "pvp.terrain.field.StartingWeapons", true);
                add(rows, matchDraft, "StartingSwordAndShield", "pvp.terrain.field.StartingSwordAndShield", false);
                add(rows, rulesDraft, "CountNonPlayerKills", "pvp.terrain.field.CountNonPlayerKills", true);
                add(rows, rulesDraft, "CountNonPlayerDeaths", "pvp.terrain.field.CountNonPlayerDeaths", true);
                add(rows, rulesDraft, "SubtractDeaths", "pvp.terrain.field.SubtractDeaths", false);
                add(rows, matchDraft, "Vendors", "pvp.terrain.field.Vendors", false);
                add(rows, matchDraft, "VendorChance", "pvp.terrain.field.VendorChance", .4);
                add(rows, rulesDraft, "EffectsByScore", "pvp.terrain.field.EffectsByScore", false);
                add(rows, rulesDraft, "AllowNegativeScore", "pvp.terrain.field.AllowNegativeScore", true);
                add(rows, rulesDraft, "EffectPlayerKills", "pvp.terrain.field.EffectPlayerKills", true);
                add(rows, rulesDraft, "EffectEntityKills", "pvp.terrain.field.EffectEntityKills", false);
                add(rows, rulesDraft, "EffectPlayerDeaths", "pvp.terrain.field.EffectPlayerDeaths", true);
                add(rows, rulesDraft, "EffectEntityDeaths", "pvp.terrain.field.EffectEntityDeaths", false);
                add(rows, rulesDraft, "KillHealthPercent", "pvp.terrain.field.KillHealthPercent", 0.0);
                add(rows, rulesDraft, "KillDamagePercent", "pvp.terrain.field.KillDamagePercent", 0.0);
                add(rows, rulesDraft, "DeathHealthPercent", "pvp.terrain.field.DeathHealthPercent", 0.0);
                add(rows, rulesDraft, "DeathDamagePercent", "pvp.terrain.field.DeathDamagePercent", 0.0);
                add(rows, rulesDraft, "ScoreHealthPercent", "pvp.terrain.field.ScoreHealthPercent", 0.0);
                add(rows, rulesDraft, "ScoreDamagePercent", "pvp.terrain.field.ScoreDamagePercent", 0.0);
            }
            case 11 -> {
                add(rows, draft, "LaunchStations", "pvp.terrain.field.LaunchStations", false);
                add(rows, draft, "StationFrequency", "pvp.terrain.field.StationFrequency", .85);
                add(rows, draft, "LaunchUpward", "pvp.terrain.field.LaunchUpward", 30.0);
                add(rows, draft, "LaunchForward", "pvp.terrain.field.LaunchForward", 16.0);
                add(rows, draft, "FastTravel", "pvp.terrain.field.FastTravel", false);
                add(rows, draft, "TransitMapMarkers", "pvp.terrain.field.TransitMapMarkers", false);
                add(rows, draft, "ArenaMapMarkers", "pvp.terrain.field.ArenaMapMarkers", false);
                add(rows, draft, "WorkshopMapMarkers", "pvp.terrain.field.WorkshopMapMarkers", false);
                add(rows, draft, "Guideposts", "pvp.terrain.field.Guideposts", false);
                add(rows, draft, "HookAnchorChance", "pvp.terrain.field.HookAnchorChance", 0.0);
                add(rows, draft, "IslandHookAnchorChance", "pvp.terrain.field.IslandHookAnchorChance", 0.0);
                add(rows, draft, "HookAnchorSpacing", "pvp.terrain.field.HookAnchorSpacing", 12);
                add(rows, draft, "ShortcutChance", "pvp.terrain.field.ShortcutChance", 0.0);
                add(rows, draft, "ShortcutGap", "pvp.terrain.field.ShortcutGap", 72);
                add(rows, draft, "TravelRange", "pvp.terrain.field.TravelRange", 480);
                add(rows, draft, "TravelWait", "pvp.terrain.field.TravelWait", 5);
                add(rows, draft, "TravelCooldown", "pvp.terrain.field.TravelCooldown", 45);
            }
        }
        return rows;
    }

    private static void variations(List<Field> rows, BsonDocument document, String label) {
        add(rows, document, "Min", label + ".min", 1);
        add(rows, document, "Max", label + ".max", 3);
        add(rows, document, "Deviation", label + ".deviation", 1.0);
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
