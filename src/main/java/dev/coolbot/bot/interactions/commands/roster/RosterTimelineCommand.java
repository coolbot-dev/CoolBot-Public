package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterTimelineEntry;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.RosterTimelineService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;

public class RosterTimelineCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null || ctx.getMember() == null) {
            ctx.respondE("This command only works in a guild.");
            return;
        }

        if (!RosterChecks.canCreate(ctx.getGuild().getId(), ctx.getMember())) {
            ctx.respondE("You need roster **create** or **manage** permissions to use this command.");
            return;
        }

        String rosterId = ctx.getOptions("roster").getAsString();
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            ctx.respondE("Could not find that roster.");
            return;
        }
        Roster roster = rosterOpt.get();
        if (!ctx.getGuild().getId().equals(roster.getGuildID())) {
            ctx.respondE("That roster does not belong to this server.");
            return;
        }

        String label = ctx.getOptions("label").getAsString().trim();
        String details = ctx.getOptions("details").getAsString().trim();
        if (label.length() < 2) {
            ctx.respondE("**label** must be at least 2 characters.");
            return;
        }
        if (details.length() < 2) {
            ctx.respondE("**details** must be at least 2 characters.");
            return;
        }

        String whenRaw = null;
        if (ctx.getOptions("when") != null) {
            whenRaw = ctx.getOptions("when").getAsString();
        }
        Long requestedAt = RosterTimelineService.parseWhenString(whenRaw, roster);

        try {
            RosterTimelineEntry entry = RosterTimelineService.createNote(
                    ctx.getGuild().getId(),
                    roster.getSnowflakeID(),
                    label,
                    details,
                    ctx.getAuthorId(),
                    requestedAt,
                    "discord"
            );
            long eventSec = entry.getEventAt() / 1000L;
            ctx.respondE(String.format(
                    "Timeline note added to **%s**.\n**%s** - <t:%d:f>",
                    roster.getName() != null ? roster.getName() : "roster",
                    label,
                    eventSec
            ));
        } catch (Exception ex) {
            ctx.respondE("Failed to add timeline note: " + ex.getMessage());
        }
    }

    @Override
    public String getName() {
        return "roster timeline";
    }

    @Override
    public String getHelp() {
        return "Add a time-anchored note to a live roster timeline (label + details). Requires roster create or manage.";
    }

    @Override
    public String category() {
        return "Roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
                new OptionData(OptionType.STRING, "roster", "Linked live roster", true).setAutoComplete(true),
                new OptionData(OptionType.STRING, "label", "Short title (e.g. Griefed)", true),
                new OptionData(OptionType.STRING, "details", "What happened", true),
                new OptionData(OptionType.STRING, "when", "When it happened (Discord <t:unix:f>, ISO-8601, or leave blank for now)", false)
        );
    }

    /** Shared filter for live roster autocomplete. */
    public static boolean isEligibleLiveRoster(Roster roster) {
        if (roster == null || roster.isArchived() || roster.isDraft()) {
            return false;
        }
        if (roster.getMessageID() == null || roster.getMessageID().isBlank()) {
            return false;
        }
        if (roster.getChannelID() == null || roster.getChannelID().isBlank()) {
            return false;
        }
        return roster.isStarted() || isAllowLinkedNotStartedRoster();
    }

    private static boolean isAllowLinkedNotStartedRoster() {
        return new java.io.File(System.getProperty("user.dir"), "CB_GIVEAWAY_ALLOW_LINKED_NOT_STARTED").exists();
    }
}
