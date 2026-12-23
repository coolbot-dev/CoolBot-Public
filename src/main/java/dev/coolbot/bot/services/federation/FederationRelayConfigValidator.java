package dev.coolbot.bot.services.federation;

import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.db.objects.Federation;

import java.util.Set;

/**
 * Validates {@link Federation.GuildRelayBundle} payloads from the API before persistence.
 */
public final class FederationRelayConfigValidator {

    private static final Set<String> ANNOUNCEMENT_MODES = Set.of(
        "existing_thread",
        "channel",
        "thread_under_channel"
    );

    private FederationRelayConfigValidator() {
    }

    /**
     * @return error message for client, or null if ok
     */
    public static String validateBundle(Federation f, String guildId, Federation.GuildRelayBundle bundle) {
        if (f == null || guildId == null) {
            return "Invalid federation context";
        }
        if (!FederationService.guildParticipates(f, guildId)) {
            return "Guild is not a participant in this federation";
        }
        String st = f.getStatus() == null ? "" : f.getStatus();
        if ("completed".equals(st) || "cancelled".equals(st)) {
            return "Cannot update relay on a completed or cancelled federation";
        }
        if ("read_only".equals(st)) {
            return "Federation is read-only after host plan change";
        }
        if (bundle == null) {
            return null;
        }
        if (bundle.announcements != null) {
            String err = validateRelayTarget(bundle.announcements, "announcements");
            if (err != null) {
                return err;
            }
        }
        if (bundle.bridge != null) {
            String err = validateBridge(bundle.bridge);
            if (err != null) {
                return err;
            }
        }
        return null;
    }

    private static String validateRelayTarget(Federation.RelayTarget t, String label) {
        if (t.mode == null || t.mode.isBlank()) {
            if (nonBlank(t.threadId) || nonBlank(t.channelId) || nonBlank(t.parentChannelId)) {
                return label + ".mode is required when channel or thread ids are set";
            }
            return null;
        }
        String mode = t.mode.trim();
        if (!ANNOUNCEMENT_MODES.contains(mode)) {
            return label + ".mode must be one of: existing_thread, channel, thread_under_channel";
        }
        return switch (mode) {
            case "existing_thread" -> requireSnowflake(t.threadId, label + ".threadId");
            case "channel" -> requireSnowflake(t.channelId, label + ".channelId");
            case "thread_under_channel" -> requireSnowflake(t.parentChannelId, label + ".parentChannelId");
            default -> null;
        };
    }

    private static String validateBridge(Federation.BridgeConfig b) {
        if (!b.enabled) {
            return null;
        }
        boolean hasThread = nonBlank(b.sourceThreadId);
        boolean hasChannel = nonBlank(b.sourceChannelId);
        if (!hasThread && !hasChannel) {
            return "bridge.enabled requires bridge.sourceChannelId or bridge.sourceThreadId";
        }
        if (hasThread) {
            ParamValidationResult r = ParamValidator.requireSnowflake(b.sourceThreadId.trim(), "bridge.sourceThreadId");
            if (!r.isOk()) {
                return r.getError();
            }
        }
        if (hasChannel) {
            ParamValidationResult r = ParamValidator.requireSnowflake(b.sourceChannelId.trim(), "bridge.sourceChannelId");
            if (!r.isOk()) {
                return r.getError();
            }
        }
        return null;
    }

    private static String requireSnowflake(String value, String field) {
        if (!nonBlank(value)) {
            return field + " is required for this relay mode";
        }
        ParamValidationResult r = ParamValidator.requireSnowflake(value.trim(), field);
        return r.isOk() ? null : r.getError();
    }

    private static boolean nonBlank(String s) {
        return s != null && !s.isBlank();
    }
}
