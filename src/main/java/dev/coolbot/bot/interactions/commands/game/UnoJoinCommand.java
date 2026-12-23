package dev.coolbot.bot.interactions.commands.game;

import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

import static dev.coolbot.bot.db.dbutils.UnoUtils.findUnoByID;
import static dev.coolbot.bot.db.dbutils.UnoUtils.isUnoInDB;

public class UnoJoinCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String id = ctx.getOptions("id").getAsString();
        if (!isUnoInDB(id)) {
            ctx.respondE("There is no Uno game with that ID!");
        } else {
            UnoGame unoGame = findUnoByID(id);
            if (unoGame.state != GameState.WAITING) {
                ctx.respondE("That game has already started!");

                return;
            }
            if (unoGame.getPlayer(ctx.getAuthorId()) != null) {
                ctx.respondE("You have already joioned this game!");
                return;
            }
            unoGame.setPlayer(new UnoPlayer(ctx.getMember()));
            UnoUtils.addUnoToDB(unoGame);
            ctx.respond("Joined! You have joined the game, there are " + (unoGame.getPlayers().size() - 1) + " other players!");
        }
    }

    @Override
    public String getName() {
        return "uno join";
    }

    @Override
    public String getHelp() {
        return "Joins an UNO lobby\nUsage: /uno join id:id";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "id", "The ID of the Uno game to join", true));
    }
}
