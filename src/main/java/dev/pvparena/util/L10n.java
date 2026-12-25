package dev.pvparena.util;

import java.util.Locale;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;

public final class L10n {
    private L10n() {}

    public static String text(PlayerRef player, String key, Object... args) {
        String language = player == null ? "" : player.getLanguage();
        boolean portuguese = language != null && (language.equalsIgnoreCase("pt")
            || language.regionMatches(true, 0, "pt-", 0, 3)
            || language.regionMatches(true, 0, "pt_", 0, 3));
        String pattern = I18nModule.get().getMessage(portuguese ? "pt-BR" : "en-US", "server." + key);
        if (pattern == null && portuguese) pattern = I18nModule.get().getMessage("en-US", "server." + key);
        return pattern == null ? key : args.length == 0 ? pattern : String.format(Locale.ROOT, pattern, args);
    }

    public static Message message(String key) {
        return Message.translation("server." + key);
    }
}
