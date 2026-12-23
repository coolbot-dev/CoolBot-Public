package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.RosterActions;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;

public class LinkTimelineToRosterCommand extends CommandBase {


    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Optional<Roster> archiveRosterByID = DBUtils.findArchiveRosterByID(ctx.getOptions("rosterid").getAsString());
        if(archiveRosterByID.isEmpty()){
            ctx.respond("Cannot find the archived roster with that ID!", true);
            return;
        }

        Roster archivedRoster = archiveRosterByID.get();
        Roster linkedRoster = RosterActions.linkVoiceTimelines(archivedRoster);
        RealtimeEvents.publishRosterUpdated(linkedRoster.getGuildID(), linkedRoster.getSnowflakeID(), "updated", ctx.getAuthorId(), linkedRoster);
        ctx.respond("Link attempted: " + linkedRoster.getVoiceTimelines().size() + " entries in voiceTimelines", true);
    }

    @Override
    public String getName() {
        return "owner linktimelinestoroster";
    }

    @Override
    public String getHelp() {
        return "Forcefully link timelines to an archived roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "rosterid", "Roster ID", true));
    }
}
