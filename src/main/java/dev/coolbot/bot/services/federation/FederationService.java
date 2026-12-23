package dev.coolbot.bot.services.federation;

import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.services.GuildAuditService;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class FederationService {

    private FederationService() {
    }

    public static void onHostPlanPossiblyDowngraded(String hostGuildId) {
        // Plan-tier billing removed; federations are no longer auto-read-only on downgrade.
    }

    public static boolean hostMayCreateFederation(String hostGuildId) {
        return hostGuildId != null && !hostGuildId.isBlank();
    }

    public static boolean hostMayMutateHostedFederation(String hostGuildId, Federation f) {
        if (f == null || !hostGuildId.equals(f.getHostGuildId())) {
            return false;
        }
        return !f.isHostReadOnlyMode();
    }

    public static String newInviteToken() {
        return UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
    }

    public static boolean guildParticipates(Federation f, String guildId) {
        if (f == null || guildId == null) {
            return false;
        }
        if (guildId.equals(f.getHostGuildId())) {
            return true;
        }
        return f.getMemberGuilds().stream().anyMatch(m -> guildId.equals(m.guildId));
    }

    public static boolean isActiveOrInviting(Federation f) {
        String s = f.getStatus();
        return "active".equals(s) || "inviting".equals(s) || "read_only".equals(s);
    }
}
