package dev.pvparena.commands;

import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.PageManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import dev.pvparena.PvPArenaPlugin;
import dev.pvparena.persistencia.PvPConfig;
import dev.pvparena.ui.MenuPvP;

public class MenuCommand extends AbstractCommand {

    public MenuCommand() {
        super("pvp", "Abre o menu do PvP");
    }

    @Override
    protected CompletableFuture<Void> execute(@Nonnull CommandContext context) {

        Ref<EntityStore> ref = context.senderAsPlayerRef();

        if (ref == null || !ref.isValid()) {
            context.sendMessage(Message.raw("Este comando só pode ser usado por um jogador."));
            return CompletableFuture.completedFuture(null);
        }

        // 2. Obtém o mundo e agenda a execução na thread do mundo.
        //    Isso é crucial para evitar problemas de concorrência ao acessar o Store.
        World world = ref.getStore().getExternalData().getWorld();
        world.execute(() -> {
            // 3. Agora, dentro da thread do mundo, acessamos o Store e o Player.
            Store<EntityStore> store = ref.getStore();

            Player player = store.getComponent(ref, Player.getComponentType());
            PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());

            if (player == null || playerRef == null) {
                // Isso não deveria acontecer se a referência for válida, mas é uma boa prática verificar.
                return;
            }

            // 4. Obtém o PageManager do componente Player.
            PageManager pageManager = player.getPageManager();

            PvPConfig config = store.getResource(
                PvPConfig.getPvpConfigType()
            );

            // 5. Cria uma instância da sua página customizada e a abre.
            //    O construtor da sua página deve receber o PlayerRef e quaisquer outros dados necessários.
            MenuPvP page = new MenuPvP(playerRef, config);
            try {
                pageManager.openCustomPage(ref, store, page);

            } catch (Exception e) {
                e.printStackTrace();
                context.sendMessage(Message.raw(e.getMessage()));
            }
        });

        return CompletableFuture.completedFuture(null);


    }



}
