package irai.mod.reforge.addon;

import java.io.File;

import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerMouseButtonEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerMouseMotionEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;

import irai.mod.reforge.Commands.CharacterPathAdminCommand;
import irai.mod.reforge.Commands.CharacterPathCommand;
import irai.mod.reforge.Commands.CharacterPathEditorCommand;
import irai.mod.reforge.Common.CharacterPathAddonApi;
import irai.mod.reforge.Entity.Events.CharacterPathStatSystem;
import irai.mod.reforge.Interactions.CharacterPathStatueInteraction;
import irai.mod.reforge.Progression.CharacterPathEditorService;
import irai.mod.reforge.Progression.CharacterPathService;
import irai.mod.reforge.ReforgePlugin;
import irai.mod.reforge.UI.CharacterPathEditorPage;
import irai.mod.reforge.UI.CharacterPathUI;

/** Optional plugin that contains and runs the player Character Path skill tree. */
public final class CharacterPathAddonPlugin extends JavaPlugin {
    private final CharacterPathAddonApi.Provider bridge = new CharacterPathAddonApi.Provider() {
        @Override
        public double bonus(com.hypixel.hytale.server.core.entity.entities.Player player,
                            CharacterPathAddonApi.Bonus bonus) {
            return CharacterPathService.bonus(player, CharacterPathService.Bonus.valueOf(bonus.name()));
        }

        @Override
        public double bonusForWeapon(com.hypixel.hytale.server.core.entity.entities.Player player,
                                     String weaponId,
                                     CharacterPathAddonApi.Bonus bonus) {
            return CharacterPathService.bonusForWeapon(
                    player, weaponId, CharacterPathService.Bonus.valueOf(bonus.name()));
        }

        @Override
        public void awardBenchXp(com.hypixel.hytale.server.core.entity.entities.Player player,
                                 int baseXp, String source, boolean failed) {
            CharacterPathService.awardBenchXp(player, baseXp, source, failed);
        }

        @Override
        public void setBenchXpScales(double successfulScale, double failedScale) {
            CharacterPathService.setBenchXpScales(successfulScale, failedScale);
        }

        @Override
        public void openEditor(com.hypixel.hytale.server.core.entity.entities.Player player) {
            CharacterPathUI.openEditor(player);
        }
    };

    public CharacterPathAddonPlugin(JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        File dataFolder = new File(".");
        File pathData = new File(dataFolder, "server/character_path");
        CharacterPathUI.initialize();
        CharacterPathService.initialize(pathData);
        CharacterPathEditorService.initialize(pathData);
        CharacterPathAddonApi.install(bridge);

        ReforgePlugin core = ReforgePlugin.getInstance();
        if (core != null) {
            var config = core.getCharacterPathProgressionRuntimeConfig();
            CharacterPathService.setBenchXpScales(
                    config.getSuccessfulBenchXpScale(), config.getFailedBenchXpScale());
        }

        getCodecRegistry(Interaction.CODEC).register(
                "CharacterPathStatueInteraction",
                CharacterPathStatueInteraction.class,
                CharacterPathStatueInteraction.CODEC);
        getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, event -> {
            if (event == null) return;
            CharacterPathEditorPage.clearMouseState(event.getPlayerRef());
            CharacterPathUI.closeForDisconnect(event.getPlayerRef());
        });
        getEventRegistry().registerGlobal(PlayerMouseButtonEvent.class,
                CharacterPathEditorPage::onMouseButton);
        getEventRegistry().registerGlobal(PlayerMouseMotionEvent.class,
                CharacterPathEditorPage::onMouseMotion);

        getCommandRegistry().registerCommand(
                new CharacterPathCommand("forgified", "Open the Forgified skill tree", false));
        getCommandRegistry().registerCommand(
                new CharacterPathAdminCommand("forgifiedadmin", "OP controls for Forgified progression", false));
        getCommandRegistry().registerCommand(
                new CharacterPathEditorCommand("forgifiededit", "Edit and publish the Forgified skill tree", false));
        getEntityStoreRegistry().registerSystem(new CharacterPathStatSystem());
    }

    @Override
    protected void shutdown() {
        CharacterPathAddonApi.uninstall(bridge);
    }
}
