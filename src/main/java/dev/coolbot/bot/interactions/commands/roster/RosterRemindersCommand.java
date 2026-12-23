package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterReminderUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterReminder;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;

public class RosterRemindersCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null) {
            ctx.respondE("This command only works in a guild!");
            return;
        }
        
        // Check if user has view_rosters permission
        if (!hasViewRosterPermission(ctx)) {
            ctx.respondE("You don't have permission to use roster commands!");
            return;
        }

        String rosterId = ctx.getOptions("rosterid").getAsString();
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        
        if (rosterOpt.isEmpty()) {
            ctx.respondE("Roster not found!");
            return;
        }

        Roster roster = rosterOpt.get();
        
        // Check if user is signed up for any role in the roster
        boolean isSignedUp = false;
        for (Roster.RosterRole role : roster.getRoles().values()) {
            if (role.getMemberIDs().contains(ctx.getAuthorId())) {
                isSignedUp = true;
                break;
            }
        }
        
        if (!isSignedUp) {
            ctx.respondE("You must be signed up for a role in this roster to set reminders.");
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
        return "rstr reminders";
    }

    @Override
    public String getHelp() {
        return "Set reminder preferences for a roster";
    }

    @Override
    public String category() {
        return "Roster";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "rosterid", "The ID of the roster", true));
    }
    
    private boolean hasViewRosterPermission(SlashCommandContext ctx) {
        List<String> viewRoleIds = ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("view_role").getValues();
        
        // If view_role is not configured, everyone can view
        if (viewRoleIds.isEmpty()) {
            return true;
        }
        
        // Add create_role and manage_role to the list of allowed roles (OR logic)
        viewRoleIds.addAll(ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("create_role").getValues());
        viewRoleIds.addAll(ctx.getGuildConfig().getFeature(GuildFeatureType.ROSTER).getOption("manage_role").getValues());
        
        // Check if member has any of the allowed roles
        for (String roleId : viewRoleIds) {
            if (roleId == null || roleId.equals("DEFAULT_VALUE") || roleId.equals("unknown")) {
                continue;
            }
            Role role = ctx.getGuild().getRoleById(roleId);
            if (role != null && ctx.getMember().getRoles().contains(role)) {
                return true;
            }
        }
        
        return false;
    }
}

