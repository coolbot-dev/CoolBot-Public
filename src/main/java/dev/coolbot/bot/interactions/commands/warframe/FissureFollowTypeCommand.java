package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class FissureFollowTypeCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        UserConfig userConfig = ctx.getUserConfig();
        String type = ctx.getOptions("type").getAsString();
        boolean alerts = ctx.getOptions("alerts").getAsBoolean();

        if (alerts) {
            userConfig.addWfWatchFissure(type).updateSelf();
            ctx.respondE(String.format("You will now receive alerts for %s fissures!", type));
            return;
        }
        userConfig.removeWfWatchFissure(type).updateSelf();
        ctx.respondE(String.format("You will no longer receive alerts for %s fissures!", type));
    }

    @Override
    public String getName() {
        return "fissure type";
    }

    @Override
    public String getHelp() {
        return "Follow or unfollow a Warframe fissure type for DM notifications";
    }

    @Override
    public String category() {
        return "Warframe";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "type", "The mission type", true)
                        .addChoice("Capture", "Capture")
                        .addChoice("Defense", "Defense")
                        .addChoice("Excavation", "Excavation")
                        .addChoice("Exterminate", "Exterminate")
                        .addChoice("Interception", "Interception")
                        .addChoice("Rescue", "Rescue")
                        .addChoice("Survival", "Survival"),
                new OptionData(OptionType.BOOLEAN, "alerts", "Whether or not to get alerts for the selected mission type", true));
    }
}
