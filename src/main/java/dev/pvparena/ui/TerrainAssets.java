package dev.pvparena.ui;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;

import dev.pvparena.world.IslandCreatures;
import dev.pvparena.world.HunterSettings;
import dev.pvparena.world.NativeIslandBiomes;

final class TerrainAssets {
    enum Kind { BLOCK, BENCH, ITEM, SWORD, DAGGERS, SHORTBOW, SHIELD, ARMOR, ENVIRONMENT, CREATURE, WORLD_STRUCTURE }

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    record Option(String id, String name, String index) {
        String label() { return id.equals(name) ? id : name + " · " + id; }
    }

    private TerrainAssets() {}

    static List<Option> list(Kind kind, String language) {
        var i18n = I18nModule.get();
        BiFunction<String, String, Option> translate = (id, key) -> {
            String found = key == null || i18n == null ? null : i18n.getMessage(language, key);
            var name = found == null || found.isBlank() ? id : found;
            return new Option(id, name, normalize(id + " " + name));
        };
        Stream<Option> options = switch (kind) {
            case BLOCK, BENCH -> BlockType.getAssetMap().getAssetMap().entrySet().stream()
                .filter(entry -> !entry.getKey().startsWith("*") && !entry.getValue().isUnknown()
                    && (kind == Kind.BLOCK || (!entry.getValue().isState()
                        && (entry.getValue().getBench() != null || entry.getKey().equals("Bench_Abilities")))))
                .map(entry -> {
                    var item = entry.getValue().getItem();
                    return translate.apply(entry.getKey(), item == null ? null : item.getTranslationKey());
                });
            case ITEM, SWORD, DAGGERS, SHORTBOW, SHIELD, ARMOR -> Item.getAssetMap().getAssetMap().entrySet().stream()
                .filter(entry -> switch (kind) {
                    case SWORD -> HunterSettings.sword(entry.getValue());
                    case DAGGERS -> HunterSettings.dagger(entry.getValue());
                    case SHORTBOW -> HunterSettings.bow(entry.getValue());
                    case SHIELD -> HunterSettings.shield(entry.getValue());
                    case ARMOR -> HunterSettings.armor(entry.getValue());
                    default -> true;
                })
                .map(entry -> translate.apply(entry.getKey(), entry.getValue().getTranslationKey()));
            case ENVIRONMENT -> Environment.getAssetMap().getAssetMap().keySet().stream().map(id -> translate.apply(id, null));
            case WORLD_STRUCTURE -> NativeIslandBiomes.available().stream().map(id -> translate.apply(id, null));
            case CREATURE -> IslandCreatures.catalog().stream().filter(IslandCreatures.Creature::eligible)
                .map(creature -> translate.apply(creature.id(), creature.nameKey()));
        };
        return options.sorted(Comparator.comparing(Option::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Option::id)).toList();
    }

    static List<Option> search(List<Option> options, String text) {
        var query = normalize(text);
        if (query.isEmpty()) return options;
        return options.stream().filter(option -> option.index().contains(query))
            .sorted(Comparator.comparingInt(option -> priority(option, query))).toList();
    }

    private static int priority(Option option, String query) {
        var id = normalize(option.id());
        if (id.equals(query)) return 0;
        if (id.startsWith(query) || normalize(option.name()).startsWith(query)) return 1;
        return 2;
    }

    private static String normalize(String text) {
        return ACCENTS.matcher(Normalizer.normalize(text.strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFD))
            .replaceAll("");
    }
}
