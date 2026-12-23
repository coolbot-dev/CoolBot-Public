package dev.coolbot.bot.interactions.commands.game.starcitizen;

import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SCRemoveCompboardCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Map<Integer, Integer> map = new HashMap<>();
        UserStorage storage = ctx.getUserStorage();
        for(int i = 1; i < 8; i++){
            int toRemove = tryGetOption(ctx, String.valueOf(i));
            for(int j = 0; j < toRemove; j++){
                storage.decrementCompboard(i);
            }
        }
        storage.updateSelf();
        ctx.respondEmbed(SCCompboardCommand.getCompboardEmbed(storage).build(), true);

    }

    private int tryGetOption(SlashCommandContext ctx, String option){
        int result = 0;
        try {
            result = ctx.getOptions(option).getAsInt();
        } catch (Exception e){

        }
        return result;
    }

    @Override
    public String getName() {
        return "remove-compboard";
    }

    @Override
    public String getHelp() {
        return "Remove X compboards of a certain type";
    }

    @Override
    public String category() {
        return "Star Ctizen";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "1", "Compboard 1"),
                new OptionData(OptionType.INTEGER, "2", "Compboard 2"),
                new OptionData(OptionType.INTEGER, "3", "Compboard 3"),
                new OptionData(OptionType.INTEGER, "4", "Compboard 4"),
                new OptionData(OptionType.INTEGER, "5", "Compboard 5"),
                new OptionData(OptionType.INTEGER, "6", "Compboard 6"),
                new OptionData(OptionType.INTEGER, "7", "Compboard 7"));
    }
}
