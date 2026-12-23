package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class FissureFollowSteelPathCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        UserConfig userConfig = ctx.getUserConfig();
        boolean alerts = ctx.getOptions("alerts").getAsBoolean();
        userConfig.setSteelPathFissures(alerts).updateSelf();
        if (alerts) {
            ctx.respondE("You will now receive alerts for Steel Path fissures!");
            return;
        }
        ctx.respondE("You will no longer receive alerts for Steel Path fissures!");
    }

    @Override
    public String getName() {
        return "fissure steel_path";
    }

    @Override
    public String getHelp() {
        return "Follow or unfollow a Warframe fissures on the Steel Path";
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
        return List.of(new OptionData(OptionType.BOOLEAN, "alerts", "Whether or not to get alerts for fissures on the Steel Path", true));
    }
}
