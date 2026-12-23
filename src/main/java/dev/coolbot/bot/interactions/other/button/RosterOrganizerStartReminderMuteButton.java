package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;

import java.util.Optional;

/**
 * Mute button on organizer DMs for {@link dev.coolbot.bot.managers.RosterOrganizerStartReminderManager}.
 */
public class RosterOrganizerStartReminderMuteButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        Optional<Roster> opt = DBUtils.findRosterByID(ctx.getArg(1));
        if (opt.isEmpty()) {
            ctx.respond("That roster no longer exists.", true);
            return;
        }
        Roster roster = opt.get();
        String userId = ctx.getAuthorId();

        if (userId.equals(roster.getOwnerID())) {
            persistMute(roster, ctx);
            return;
        }

        Guild guild = Bot.jda.getGuildById(roster.getGuildID());
        if (guild == null) {
            ctx.respond("Could not verify permissions for this server.", true);
            return;
        }
        guild.retrieveMemberById(userId).queue(
                member -> onMemberLoaded(roster, member, ctx),
                err -> ctx.respond("Could not verify permissions.", true));
    }

    private static void onMemberLoaded(Roster roster, Member member, ButtonInteractionContext ctx) {
        if (member == null || !RosterChecks.canManage(roster, member)) {
            ctx.respond("Only the organizer or roster managers can mute these reminders.", true);
            return;
        }
        persistMute(roster, ctx);
    }

    private static void persistMute(Roster roster, ButtonInteractionContext ctx) {
        try {
            roster.setOrganizerStartReminderMuted(true).updateSelf();
            ctx.respond("You will not receive more **start roster** reminders for **"
                    + (roster.getName() != null ? roster.getName() : "this roster") + "**.", true);
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("Could not save your preference. Try again.", true);
        }
    }

    @Override
    public String getName() {
        return "roster_org_start_reminder_mute";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}
