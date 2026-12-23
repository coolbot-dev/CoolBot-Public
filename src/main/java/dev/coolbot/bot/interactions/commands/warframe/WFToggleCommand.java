package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class WFToggleCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        String whatFor = ctx.getOptions("for").getAsString();

        boolean alerts = false;

        UserConfig userConfig = ctx.getUserConfig();
        try{
            alerts = ctx.getOptions("enabled").getAsBoolean();
        } catch (NullPointerException e){
            ctx.respondE(whatFor + " is " + (userConfig.isSwitch(whatFor) ? "enabled" : "disabled"));
            return;
        }

        String additional = "";
        if(whatFor.equals("market")){
            userConfig.setSwitch("auto-market", false);
            additional += "\nAuto-market has also been disabled";
        }

        userConfig.setSwitch(whatFor, alerts).updateSelf();

        ctx.respondE(whatFor + " is now " + (alerts ? "enabled" : "disabled") + additional);
    }

    @Override
    public String getName() {
        return "wf toggle";
    }

    @Override
    public String getHelp() {
        return "Enable or disable alerts different warframe settings";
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
        return List.of(new OptionData(OptionType.STRING, "for", "What the alert is for", true)
                        .addChoice("Baro Ki'Teer", "voidtrader")
                        .addChoice("Non-standard Invasions", "invasions")
                        .addChoice("Followed market items", "market")
                        .addChoice("Auto toggle followed market items when ingame", "auto-market"),
                new OptionData(OptionType.BOOLEAN, "enabled", "Enabled or not", false));
    }
}
