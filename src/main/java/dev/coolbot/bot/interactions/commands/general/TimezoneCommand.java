package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.TimezoneList;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.time.ZoneId;
import java.util.List;

public class TimezoneCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        UserConfig userConfig = UsersUtils.findUserByID(ctx.getAuthorId());
        OptionMapping option = ctx.getOptions("timezone");
        String timezoneOption = option != null ? option.getAsString() : null;

        if (timezoneOption == null || timezoneOption.isBlank()) {
            // Show current timezone
            String current = userConfig.getTimezone();
            if (current == null || current.isBlank()) {
                ctx.respond("You don't have a timezone set. Use `/timezone timezone:<name>` to set one (e.g. America/New_York). The AI will use it to show times in your local time.", true);
                return;
            }
            ctx.respond("Your timezone is set to **" + current + "**. The AI uses this to show times in your local time. Use `/timezone timezone:<name>` to change it.", true);
            return;
        }

        if (TimezoneList.isClearValue(timezoneOption)) {
            userConfig.setTimezone(null).updateSelf();
            ctx.respond("Your timezone has been cleared.", true);
            return;
        }

        try {
            ZoneId.of(timezoneOption.trim());
        } catch (Exception e) {
            ctx.respond("Invalid timezone: `" + timezoneOption + "`. Use a valid IANA timezone (e.g. America/New_York, Europe/London).", true);
            return;
        }

        userConfig.setTimezone(timezoneOption.trim()).updateSelf();
        ctx.respond("Your timezone is now set to **" + timezoneOption.trim() + "**. The AI will use it when giving you times.", true);
    }

    @Override
    public String getName() {
        return "timezone";
    }

    @Override
    public String getHelp() {
        return "Set or view your timezone for AI (so it can show times in your local time).";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
                new OptionData(OptionType.STRING, "timezone", "Your timezone (IANA id, e.g. America/New_York). Omit to view current.", false)
                        .setAutoComplete(true)
        );
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }
}
