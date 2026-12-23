package dev.coolbot.bot.interactions.commands.game;

import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

import static dev.coolbot.bot.db.dbutils.UnoUtils.findUnoByID;
import static dev.coolbot.bot.db.dbutils.UnoUtils.isUnoInDB;

public class UnoEndCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String id = ctx.getOptions("id").getAsString();
        UnoGame unoGame;
        if (!isUnoInDB(id)) {
            ctx.respondE("There is no Uno game with that ID!");
            return;
        } else {
            unoGame = findUnoByID(id);
            if (unoGame.state != GameState.ENDED) {
                ctx.respondE("That game has already ended!");
                return;
            }
            if (!ctx.getAuthorId().equals(unoGame.ownerID)) {
                ctx.respondE("You do not own this game!");
                return;
            }
        }


        ctx.respondE("The game will end at the beginning of the next turn!");
    }

    @Override
    public String getName() {
        return "uno end";
    }

    @Override
    public String getHelp() {
        return "Queues an UNO game to end at the start of the next turn\nUsage: /uno end id:id";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "id", "The ID of the Uno game to join", true));
    }

}
