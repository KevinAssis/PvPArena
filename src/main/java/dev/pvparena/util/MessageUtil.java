package dev.pvparena.util;

import java.util.Objects;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.Universe;

public class MessageUtil {

    public static void broadcast(@Nonnull String message, Object... args) {
        Universe.get().sendMessage(
            Message.raw(
                Objects.requireNonNull(
                    String.format(message, args),
                    "Mensagem null ou vazia"
                )
            )
        );
    }

}
