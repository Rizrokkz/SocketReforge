package irai.mod.reforge.Common;

import com.hypixel.hytale.server.core.entity.entities.Player;

/** Optional bridge between Socket Reforge and the Character Path addon. */
public final class CharacterPathAddonApi {
    public enum Bonus {
        MAX_HEALTH_FLAT, HEALTH_REGEN_PER_SECOND,
        MAX_MANA_FLAT, MANA_REGEN_PER_SECOND,
        MAX_STAMINA_FLAT, STAMINA_REGEN_PER_SECOND,
        DAMAGE_PERCENT, DAMAGE_RESISTANCE, CRIT_DAMAGE_PERCENT, CRIT_CHANCE_PERCENT, ATTACK_SPEED_PERCENT,
        LORE_XP_GAIN_PERCENT,
        REFINING_CHANCE, REFINING_BREAK_PROTECTION, REFINING_DEGRADE_PROTECTION,
        REFINING_SAME_CHANCE, REFINING_UPGRADE_CHANCE, REFINING_JACKPOT_CHANCE,
        SOCKET_CHANCE, ELEMENTAL_DAMAGE,
        ELEMENTAL_DOT_CRIT_CHANCE, ELEMENTAL_DOT_CRIT_DAMAGE,
        ELEMENTAL_STACK_BASE, POISON_STACK_BASE, BLEED_STACK_BASE
    }

    public interface Provider {
        double bonus(Player player, Bonus bonus);
        double bonusForWeapon(Player player, String weaponId, Bonus bonus);
        void awardBenchXp(Player player, int baseXp, String source, boolean failed);
        void setBenchXpScales(double successfulScale, double failedScale);
        void openEditor(Player player);
    }

    private static volatile Provider provider;

    private CharacterPathAddonApi() {}

    public static void install(Provider addon) {
        provider = addon;
    }

    public static void uninstall(Provider addon) {
        if (provider == addon) provider = null;
    }

    public static boolean isAvailable() {
        return provider != null;
    }

    public static double bonus(Player player, Bonus bonus) {
        Provider active = provider;
        if (active == null || player == null || bonus == null) return 0.0d;
        try {
            double value = active.bonus(player, bonus);
            return Double.isFinite(value) ? value : 0.0d;
        } catch (Throwable ignored) {
            return 0.0d;
        }
    }

    public static double bonusForWeapon(Player player, String weaponId, Bonus bonus) {
        Provider active = provider;
        if (active == null || player == null || bonus == null) return 0.0d;
        try {
            double value = active.bonusForWeapon(player, weaponId, bonus);
            return Double.isFinite(value) ? value : 0.0d;
        } catch (Throwable ignored) {
            return 0.0d;
        }
    }

    public static void awardBenchXp(Player player, int baseXp, String source) {
        awardBenchXp(player, baseXp, source, false);
    }

    public static void awardBenchXp(Player player, int baseXp, String source, boolean failed) {
        Provider active = provider;
        if (active == null || player == null) return;
        try {
            active.awardBenchXp(player, baseXp, source, failed);
        } catch (Throwable ignored) {
            // The core reforge action should still complete if the optional addon is unavailable.
        }
    }

    public static void setBenchXpScales(double successfulScale, double failedScale) {
        Provider active = provider;
        if (active == null) return;
        try {
            active.setBenchXpScales(successfulScale, failedScale);
        } catch (Throwable ignored) {
        }
    }

    public static void openEditor(Player player) {
        Provider active = provider;
        if (active == null || player == null) return;
        try {
            active.openEditor(player);
        } catch (Throwable ignored) {
        }
    }
}
