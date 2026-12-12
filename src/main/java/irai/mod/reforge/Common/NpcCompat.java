package irai.mod.reforge.Common;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;

/** Compatibility helpers for NPC data stored in the current ECS component API. */
public final class NpcCompat {
    private NpcCompat() {}

    public static NPCComponent get(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        if (accessor == null || ref == null) {
            return null;
        }
        var componentType = NPCComponent.getComponentType();
        return componentType == null ? null : accessor.getComponent(ref, componentType);
    }
}
