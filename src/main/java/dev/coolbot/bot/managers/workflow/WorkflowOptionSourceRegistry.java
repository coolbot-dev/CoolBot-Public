package dev.coolbot.bot.managers.workflow;

import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.Permission;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Shared option sources for workflow editor dropdowns.
 * Keeps repeated choice lists in one place so the dashboard does not drift from runtime behavior.
 */
public final class WorkflowOptionSourceRegistry {

    private static final Map<String, Supplier<List<WorkflowBlockDefinition.Option>>> SOURCES = new LinkedHashMap<>();

    static {
        register("message_trigger_modes", () -> List.of(
                option("Any message", "any_message"),
                option("Matches trigger text", "contains_any")
        ));
        register("discord_lookup_modes", () -> List.of(
                option("Member", "member"),
                option("User", "user"),
                option("Role", "role"),
                option("Channel", "channel"),
                option("Message", "message")
        ));
        register("message_action_modes", () -> List.of(
                option("Fetch history", "fetch_history"),
                option("Purge messages", "purge")
        ));
        register("member_action_modes", () -> List.of(
                option("Add role", "add_role"),
                option("Remove role", "remove_role"),
                option("Kick member", "kick"),
                option("Ban member", "ban"),
                option("Timeout member", "timeout")
        ));
        register("message_delivery_modes", () -> List.of(
                option("Current context", "current_context"),
                option("Send to channel", "channel"),
                option("Send DM", "dm")
        ));
        register("channel_action_modes", () -> List.of(
                option("Create channel", "create_channel"),
                option("Delete channel", "delete_channel"),
                option("Create thread", "create_thread"),
                option("Archive/export", "archive_export")
        ));
        register("channel_creation_types", () -> List.of(
                option("Text", "text"),
                option("Voice", "voice"),
                option("Forum", "forum"),
                option("Stage", "stage")
        ));
        register("voice_action_modes", () -> List.of(
                option("Move one member", "move_member"),
                option("Move members", "move_members")
        ));
        register("ticket_states", () -> {
            List<WorkflowBlockDefinition.Option> options = new ArrayList<>();
            options.add(option("Any state", ""));
            for (Ticket.TicketStatus status : Ticket.TicketStatus.values()) {
                options.add(option(toLabel(status.name()), status.name()));
            }
            return options;
        });
        register("poll_states", () -> {
            List<WorkflowBlockDefinition.Option> options = new ArrayList<>();
            options.add(option("Any state", ""));
            for (Poll.State state : Poll.State.values()) {
                options.add(option(toLabel(state.name()), state.name()));
            }
            return options;
        });
        register("discord_permissions", () -> Arrays.stream(Permission.values())
                .filter(permission -> permission != Permission.UNKNOWN)
                .map(permission -> option(toLabel(permission.name()), permission.name()))
                .toList());
        register("guild_features", () -> Arrays.stream(GuildFeatureType.values())
                .map(type -> option(toLabel(type.name()), type.name()))
                .toList());
        register("regex_modes", () -> List.of(
                option("Match", "match"),
                option("Extract first", "extract_first"),
                option("Extract all", "extract_all"),
                option("Replace", "replace")
        ));
        register("list_utils_modes", () -> List.of(
                option("Split", "split"),
                option("Join", "join"),
                option("Unique", "unique"),
                option("Contains", "contains"),
                option("Shuffle", "shuffle")
        ));
        register("date_time_modes", () -> List.of(
                option("Now", "now"),
                option("Format", "format"),
                option("Add", "add")
        ));
        register("date_time_units", () -> List.of(
                option("Minutes", "minutes"),
                option("Hours", "hours"),
                option("Days", "days")
        ));
        register("transform_modes", () -> List.of(
                option("Lowercase", "lowercase"),
                option("Uppercase", "uppercase"),
                option("Trim", "trim"),
                option("Round", "round"),
                option("Clamp", "clamp"),
                option("Random integer", "random_int")
        ));
    }

    private WorkflowOptionSourceRegistry() {}

    public static List<WorkflowBlockDefinition.Option> getOptions(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        Supplier<List<WorkflowBlockDefinition.Option>> supplier = SOURCES.get(source.trim().toLowerCase(Locale.ROOT));
        if (supplier == null) {
            return null;
        }
        return new ArrayList<>(supplier.get());
    }

    public static boolean hasSource(String source) {
        return source != null && SOURCES.containsKey(source.trim().toLowerCase(Locale.ROOT));
    }

    private static void register(String source, Supplier<List<WorkflowBlockDefinition.Option>> supplier) {
        SOURCES.put(source.toLowerCase(Locale.ROOT), supplier);
    }

    private static WorkflowBlockDefinition.Option option(String label, String value) {
        return new WorkflowBlockDefinition.Option(label, value);
    }

    private static String toLabel(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return "";
        }
        String[] words = rawValue.toLowerCase(Locale.ROOT).split("_");
        StringBuilder builder = new StringBuilder();
        for (String word : words) {
            if (word.isBlank()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return builder.toString();
    }
}
