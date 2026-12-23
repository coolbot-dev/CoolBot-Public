package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RecurringRosterUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.RecurringRosterManager;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.lang.reflect.Method;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

public class TestRecurringRosterCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String action = ctx.getOptions("action").getAsString();
        
        ctx.getEvent().deferReply(false).queue();
        
        try {
            switch (action) {
                case "check":
                    handleCheck(ctx);
                    break;
                case "set_post_time":
                    handleSetPostTime(ctx);
                    break;
                case "force_clone":
                    handleForceClone(ctx);
                    break;
                default:
                    ctx.getEvent().getHook().sendMessage("Unknown action: " + action).queue();
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.getEvent().getHook().sendMessage("Error: " + e.getMessage()).queue();
        }
    }

    private void handleCheck(SlashCommandContext ctx) {
        ctx.getEvent().getHook().sendMessage("Running recurring roster check").queue();
        
        try {
            // Use reflection to call the private checkAndCreateRosters method
            RecurringRosterManager manager = new RecurringRosterManager();
            Method method = RecurringRosterManager.class.getDeclaredMethod("checkAndCreateRosters");
            method.setAccessible(true);
            method.invoke(manager);
            
            ctx.getEvent().getHook().sendMessage("Recurring roster check completed").queue();
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.getEvent().getHook().sendMessage("Failed to run check: " + e.getMessage()).queue();
        }
    }

    private void handleSetPostTime(SlashCommandContext ctx) {
        String rosterId = ctx.getOptions("rosterid").getAsString();
        Optional<Integer> minutesOpt = Optional.empty();
        try {
            if (ctx.getOptions("minutes") != null) {
                minutesOpt = Optional.of(ctx.getOptions("minutes").getAsInt());
            }
        } catch (Exception e) {
            // Option not provided, use default
        }
        
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            ctx.getEvent().getHook().sendMessage("Roster not found: " + rosterId).queue();
            return;
        }
        
        Roster roster = rosterOpt.get();
        
        if (roster.getParentTemplateId() == null) {
            ctx.getEvent().getHook().sendMessage("This roster is not a recurring roster instance.").queue();
            return;
        }
        
        long newPostTime;
        if (minutesOpt.isPresent()) {
            // Set to X minutes in the past (so it will be posted on next check)
            newPostTime = ZonedDateTime.now(ZoneId.of("UTC")).toEpochSecond() - (minutesOpt.get() * 60L);
        } else {
            // Set to 1 minute in the past
            newPostTime = ZonedDateTime.now(ZoneId.of("UTC")).toEpochSecond() - 60;
        }
        
        roster.setScheduledPostTime(newPostTime);
        roster.updateSelf();
        
        String timeStr = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(newPostTime), ZoneId.of("UTC")).toString();
        ctx.getEvent().getHook().sendMessage(
            "Set scheduledPostTime for roster `" + rosterId + "` to " + timeStr +
            " (will be posted on next check if messageID is null)"
        ).queue();
    }

    private void handleForceClone(SlashCommandContext ctx) {
        String templateId = ctx.getOptions("templateid").getAsString();
        Optional<Integer> daysOpt = Optional.empty();
        try {
            if (ctx.getOptions("days") != null) {
                daysOpt = Optional.of(ctx.getOptions("days").getAsInt());
            }
        } catch (Exception e) {
            // Option not provided, use default
        }
        
        Optional<Roster> templateOpt = DBUtils.findRosterByID(templateId);
        if (templateOpt.isEmpty()) {
            ctx.getEvent().getHook().sendMessage("Template not found: " + templateId).queue();
            return;
        }
        
        Roster template = templateOpt.get();
        if (!template.isTemplate() || template.getRecurrence() == null || !template.getRecurrence().isEnabled()) {
            ctx.getEvent().getHook().sendMessage("This is not an enabled recurring template.").queue();
            return;
        }
        
        // Calculate start time (default: 7 days from now, or use provided days)
        int daysAhead = daysOpt.orElse(7);
        long startTime = ZonedDateTime.now(ZoneId.of("UTC")).plusDays(daysAhead).toEpochSecond();
        
        // Check if instance already exists
        if (RecurringRosterUtils.hasInstanceForDate(templateId, startTime)) {
            ctx.getEvent().getHook().sendMessage("Roster instance already exists for this date.").queue();
            return;
        }
        
        try {
            // Use reflection to call the private cloneRosterInstance method
            RecurringRosterManager manager = new RecurringRosterManager();
            Method method = RecurringRosterManager.class.getDeclaredMethod("cloneRosterInstance", Roster.class, long.class);
            method.setAccessible(true);
            method.invoke(manager, template, startTime);
            
            String timeStr = ZonedDateTime.ofInstant(java.time.Instant.ofEpochSecond(startTime), ZoneId.of("UTC")).toString();
            ctx.getEvent().getHook().sendMessage(
                "Cloned roster instance for template `" + templateId + "` with startTime " + timeStr
            ).queue();
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.getEvent().getHook().sendMessage(" Failed to clone: " + e.getMessage()).queue();
        }
    }

    @Override
    public String getName() {
        return "owner testrecurringroster";
    }

    @Override
    public String getHelp() {
        return "Test recurring roster functionality (check, set_post_time, force_clone)";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "action", "Action to perform", true)
                .addChoice("check", "check")
                .addChoice("set_post_time", "set_post_time")
                .addChoice("force_clone", "force_clone"),
            new OptionData(OptionType.STRING, "rosterid", "Roster ID (for set_post_time)", false),
            new OptionData(OptionType.STRING, "templateid", "Template ID (for force_clone)", false),
            new OptionData(OptionType.INTEGER, "minutes", "Minutes in the past for post time (default: 1)", false),
            new OptionData(OptionType.INTEGER, "days", "Days ahead for clone (default: 7)", false)
        );
    }
}

