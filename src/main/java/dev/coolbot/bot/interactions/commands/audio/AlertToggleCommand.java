package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

import static dev.coolbot.bot.db.dbutils.UsersUtils.findUserByID;
import static dev.coolbot.bot.db.dbutils.UsersUtils.updateUserByConfigObject;

public class AlertToggleCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        UserConfig uc = findUserByID(ctx.getUser().getId());

        boolean state = ctx.getOptions("state").getAsBoolean();

        if (state) {
            uc.setAlerts(true);
            ctx.respondE("You will now receive alerts for clips you are part of!");
        } else if (!state) {
            uc.setAlerts(false);
            ctx.respondE("You will no longer receive alerts for clips you are part of!");
        }

        updateUserByConfigObject(uc);
    }

    @Override
    public String getName() {
        return "alerts";
    }

    @Override
    public String getHelp() {
        return "Toggles DM alerts for clips\nUsage: /alerts <on|off>";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public String category() {
        return "Audio";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.BOOLEAN, "state", "True or false", true));
    }
}
