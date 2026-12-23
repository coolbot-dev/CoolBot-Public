package dev.coolbot.bot.interactions.commands.game;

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

public class UnoStartCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String id = ctx.getOptions("id").getAsString();
        UnoGame unoGame;
        if (!isUnoInDB(id)) {
            ctx.respondE("There is no Uno game with that ID!");
            return;
        } else {
            unoGame = findUnoByID(id);
            if (unoGame.state != GameState.WAITING) {
                ctx.respondE("That game has already started!");
                return;
            }
            if (!ctx.getAuthorId().equals(unoGame.ownerID)) {
                ctx.respondE("You do not own this game!");
                return;
            }
            if (unoGame.players.size() < 1) {
                ctx.respondE("You can not start this game, there are not enough players!");
            }
        }

        ctx.respondE("Starting!");
        StringBuilder messageBuilder = new StringBuilder();

        for (UnoPlayer player : unoGame.players) {
            if (messageBuilder.isEmpty()) {
                messageBuilder.append("# UNO \n## Now starting with ").append(ctx.getGuild().getMemberById(player.snowflakeID).getEffectiveName());
            } else {
                messageBuilder.append(", ").append(ctx.getGuild().getMemberById(player.snowflakeID).getEffectiveName());
            }

        }
        messageBuilder.append("\n ### ================= LOG =================");
        ctx.getChannel().sendMessage(messageBuilder.toString()).queue(m -> {
            unoGame.messageID = m.getId();
            unoGame.updateSelf();
            unoGame.startGame().updateSelf();


        });


    }

    @Override
    public String getName() {
        return "uno start";
    }

    @Override
    public String getHelp() {
        return "Starts the uno lobby, there must be **at least** 3 players, can only be used by lobby owner\nUsage: /uno start id:id";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "id", "The ID of the Uno game to join", true));
    }

}
