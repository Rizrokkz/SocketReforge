package irai.mod.reforge.Interactions;

import org.checkerframework.checker.nullness.compatqual.NonNullDecl;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import irai.mod.reforge.UI.CharacterPathUI;

/** Opens the optional Character Path player UI from its statue block. */
public final class CharacterPathStatueInteraction extends SimpleInteraction {
    public static final BuilderCodec<CharacterPathStatueInteraction> CODEC =
            BuilderCodec.builder(CharacterPathStatueInteraction.class,
                    CharacterPathStatueInteraction::new, SimpleInteraction.CODEC).build();

    @Override
    protected void tick0(boolean firstRun, float time, @NonNullDecl InteractionType type,
                         @NonNullDecl InteractionContext context,
                         @NonNullDecl CooldownHandler cooldownHandler) {
        super.tick0(firstRun, time, type, context, cooldownHandler);
        if (!firstRun || type != InteractionType.Use || context == null) {
            return;
        }

        Ref<EntityStore> owner = context.getOwningEntity();
        if (owner == null) {
            return;
        }
        Store<EntityStore> store = owner.getStore();
        if (store == null) {
            return;
        }
        Player player = store.getComponent(owner, Player.getComponentType());
        if (player != null) {
            CharacterPathUI.open(player);
        }
    }
}
