package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterReminder;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;

import java.util.List;
import java.util.Optional;

import static dev.coolbot.bot.db.objects.games.UnoGame.getCardByID;

public class RosterStringSelect implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        String rosterId = ctx.getArg(1);
        Optional<Roster> rosterByID = DBUtils.findRosterByID(rosterId);
        if(rosterByID.isEmpty()){
            ctx.respond("That roster does not exist");
        }
        Roster roster = rosterByID.get();
        roster.removeUserFromRoles(ctx.getAuthorId());
        String value = ctx.getEvent().getValues().getFirst();
        if(!value.equals("none")) {
            Log.debug(value);
            
            // Check role prerequisites
            Roster.RosterRole role = roster.getRoles().get(value);
            if (role != null && role.getRequiredRoleIds() != null && !role.getRequiredRoleIds().isEmpty()) {
                boolean hasRequiredRole = false;
                StringBuilder roleNames = new StringBuilder();
                
                for (String requiredRoleId : role.getRequiredRoleIds()) {
                    net.dv8tion.jda.api.entities.Role discordRole = ctx.getGuild().getRoleById(requiredRoleId);
                    if (discordRole != null) {
                        if (roleNames.length() > 0) roleNames.append(", ");
                        roleNames.append("@").append(discordRole.getName());
                        
                        if (ctx.getMember().getRoles().contains(discordRole)) {
                            hasRequiredRole = true;
                        }
                    }
                }
                
                if (!hasRequiredRole) {
                    ctx.respond("You need one of these roles to join **" + role.getRoleName() + "**: " + roleNames.toString(), true);
                    return;
                }
            }
            
            // Check role capacity limit
            if (role != null && role.getMaxMembers() > 0) {
                int currentMembers = role.getMemberIDs().size();
                // Check if user is already in this role (switching from another role)
                boolean alreadyInRole = role.getMemberIDs().contains(ctx.getAuthorId());
                
                if (!alreadyInRole && currentMembers >= role.getMaxMembers()) {
                    ctx.respond("**" + role.getRoleName() + "** is full! (" + currentMembers + " / " + role.getMaxMembers() + ")", true);
                    return;
                }
            }
            
            roster.addUserToRole(value, ctx.getAuthorId(), new APIMember(ctx.getMember()));
        } else {
            // User selected "none" - clean up their reminder preferences (analytics cleanup happens in removeUserFromRoles)
            RosterReminderUtils.deleteRosterReminder(ctx.getAuthorId(), roster.getSnowflakeID());
            ctx.getEvent().deferEdit().queue();
        }
        roster.updateSelf();

        if (value.equals("none")) {
            RealtimeEvents.publishRosterLeave(roster.getGuildID(), ctx.getAuthorId(), roster.getSnowflakeID());
        } else {
            RealtimeEvents.publishRosterJoin(roster.getGuildID(), ctx.getAuthorId(), roster.getSnowflakeID(), false, value);
        }

        Message message = ctx.getMessage();
        message.editMessage("").useComponentsV2().setComponents(roster.asContainer()).queue();

        if(value.equals("none")){
            return;
        }

        // Get or create reminder preferences
        RosterReminder reminder = RosterReminderUtils.getRosterReminder(ctx.getAuthorId(), rosterId);

        // Create buttons with current state
        Button btn60 = Button.success("roster_reminder_toggle:" + rosterId + ":60",
                reminder.isRemind60() ? "✓ 60 min" : "60 min");
        Button btn45 = Button.success("roster_reminder_toggle:" + rosterId + ":45",
                reminder.isRemind45() ? "✓ 45 min" : "45 min");
        Button btn30 = Button.success("roster_reminder_toggle:" + rosterId + ":30",
                reminder.isRemind30() ? "✓ 30 min" : "30 min");
        Button btn15 = Button.success("roster_reminder_toggle:" + rosterId + ":15",
                reminder.isRemind15() ? "✓ 15 min" : "15 min");
        Button btn5 = Button.success("roster_reminder_toggle:" + rosterId + ":5",
                reminder.isRemind5() ? "✓ 5 min" : "5 min");

        String rosterInfo = "**" + roster.getName() + "**\n" +
                "<t:" + roster.getStartTimeSeconds() + ":F>";

        ctx.getEvent().reply(rosterInfo + "\n\nSelect reminder intervals:")
                .setEphemeral(true)
                .addComponents(ActionRow.of(btn60, btn45, btn30, btn15, btn5))
                .queue();

    }

    @Override
    public String getName() {
        return "roster_ssm";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
