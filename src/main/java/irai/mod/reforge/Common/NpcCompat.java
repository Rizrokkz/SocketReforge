package irai.mod.reforge.Common;

import java.time.Instant;
import java.util.UUID;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.Role;

/** Accesses NPC state through its ECS component, as required by current Hytale builds. */
public final class NpcCompat {
    private NpcCompat() {}

    public static NPCComponent component(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        if (accessor == null || ref == null || !ref.isValid()) {
            return null;
        }
        var componentType = NPCComponent.getComponentType();
        return componentType == null ? null : accessor.getComponent(ref, componentType);
    }

    public static Role role(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        NPCComponent component = component(accessor, ref);
        return component == null ? null : component.getRole();
    }

    public static String roleName(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        NPCComponent component = component(accessor, ref);
        return component == null ? null : component.getRoleName();
    }

    public static String npcTypeId(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        NPCComponent component = component(accessor, ref);
        return component == null ? null : component.getNPCTypeId();
    }

    public static Instant spawnInstant(ComponentAccessor<EntityStore> accessor, Ref<EntityStore> ref) {
        NPCComponent component = component(accessor, ref);
        return component == null ? null : component.getSpawnInstant();
    }

    public static boolean isReservedBy(ComponentAccessor<EntityStore> accessor,
                                       Ref<EntityStore> ref,
                                       UUID ownerId) {
        NPCComponent component = component(accessor, ref);
        return component != null && ownerId != null && component.isReservedBy(ownerId);
    }

    public static void addReservation(ComponentAccessor<EntityStore> accessor,
                                      Ref<EntityStore> ref,
                                      UUID ownerId) {
        NPCComponent component = component(accessor, ref);
        if (component != null && ownerId != null) {
            component.addReservation(ownerId);
        }
    }

    public static boolean setMarkedTarget(ComponentAccessor<EntityStore> accessor,
                                          Ref<EntityStore> ref,
                                          String slot,
                                          Ref<EntityStore> targetRef) {
        NPCComponent component = component(accessor, ref);
        if (component == null) {
            return false;
        }
        component.onFlockSetTarget(ref, slot, targetRef, accessor);
        return true;
    }
}
