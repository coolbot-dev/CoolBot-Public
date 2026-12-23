package dev.coolbot.bot.interactions.commands.comms;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class CommsCommandSupport {
    private CommsCommandSupport() {}

    record Target(String id, Roster roster, String label) {}

    static List<OptionData> relayOrRosterOptions() {
        return List.of(
                new OptionData(OptionType.STRING, "relay", "Saved Comms relay ID", false),
                new OptionData(OptionType.STRING, "roster", "Roster ID", false)
        );
    }

    static Target requireRelayOrRoster(SlashCommandContext ctx) {
        OptionMapping relay = ctx.getOptions("relay");
        OptionMapping rosterOption = ctx.getOptions("roster");
        if ((relay == null) == (rosterOption == null)) {
            throw new IllegalArgumentException("Choose exactly one saved relay or roster.");
        }
        if (rosterOption != null) {
            Roster roster = DBUtils.findRosterByID(rosterOption.getAsString())
                    .orElseThrow(() -> new IllegalArgumentException("Roster not found."));
            if (!ctx.getGuild().getId().equals(roster.getGuildID())) {
                throw new SecurityException("That roster belongs to another server.");
            }
            return new Target("roster-" + roster.getSnowflakeID(), roster, roster.getName());
        }
        String relayId = relay.getAsString().trim();
        if (relayId.isEmpty()) {
            throw new IllegalArgumentException("Choose a saved relay.");
        }
        return new Target(relayId, null, "Relay `" + relayId + "`");
    }

    static Container errorView(String message) {
        return Container.of(TextDisplay.of("## Comms\n" + message));
    }

    static Container sessionView(String heading, String targetLabel, Map<String, Object> state) {
        List<ContainerChildComponent> children = new ArrayList<>();
        String status = Objects.toString(state.get("state"), "UNKNOWN");
        String error = Objects.toString(state.get("error"), "").trim();
        String speaker = Objects.toString(state.get("speaker"), "").trim();

        children.add(TextDisplay.of("## " + heading + "\n**Target:** " + targetLabel + "\n**State:** " + status));
        children.add(Separator.create(true, Separator.Spacing.SMALL));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> endpoints = state.get("endpoints") instanceof List<?> list
                ? (List<Map<String, Object>>) list
                : List.of();
        if (endpoints.isEmpty()) {
            children.add(TextDisplay.of("No connected voice endpoints."));
        } else {
            StringBuilder lines = new StringBuilder("### Endpoints\n");
            for (Map<String, Object> endpoint : endpoints) {
                String channelId = Objects.toString(endpoint.get("channelId"), "");
                String endpointState = Objects.toString(endpoint.get("state"), "UNKNOWN");
                boolean source = Boolean.TRUE.equals(endpoint.get("source"));
                String endpointError = Objects.toString(endpoint.get("error"), "").trim();
                lines.append(source ? "**Command**" : "**Audience**")
                        .append(" <#").append(channelId).append("> — ")
                        .append(endpointState);
                if (!endpointError.isEmpty()) {
                    lines.append(" (").append(endpointError).append(")");
                }
                lines.append("\n");
            }
            children.add(TextDisplay.of(lines.toString().trim()));
        }

        if (!speaker.isEmpty()) {
            children.add(TextDisplay.of("**Active speaker:** <@" + speaker + ">"));
        }
        if (!error.isEmpty()) {
            children.add(TextDisplay.of("**Error:** " + error));
        }
        return Container.of(children);
    }

    static Container capacityView(Map<String, Object> capacity) {
        boolean enabled = Boolean.TRUE.equals(capacity.get("enabled"));
        boolean ready = Boolean.TRUE.equals(capacity.get("ready"));
        return Container.of(
                TextDisplay.of("## Comms capacity"),
                Separator.create(true, Separator.Spacing.SMALL),
                TextDisplay.of(
                        "**Feature:** " + (enabled ? "Enabled" : "Disabled") + "\n"
                                + "**Runtime:** " + (ready ? "Ready" : "Unavailable") + "\n"
                                + "**Identities available:** " + capacity.get("available") + " of " + capacity.get("installed")
                )
        );
    }

    static Container participateView(String channelId, boolean enabled) {
        return Container.of(TextDisplay.of(
                "## Comms participation\n"
                        + (enabled
                        ? "Your managed channel <#" + channelId + "> is opted into approved Comms relays."
                        : "Your managed channel <#" + channelId + "> is opted out of Comms relays.")
        ));
    }
}
