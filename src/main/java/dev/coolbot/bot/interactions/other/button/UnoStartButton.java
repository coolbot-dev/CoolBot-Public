package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

public class UnoStartButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String gameID = ctx.getArg(2);
        String ownerID = ctx.getArg(3);
        String userId = ctx.getAuthorId();

        if (!userId.equals(ownerID)) {
            ctx.respond("Only the game owner can start the game.");
            return;
        }

        UnoGame game = UnoUtils.findUnoByID(gameID);
        if (game == null) {
            ctx.respond("Game not found.");
            return;
        }

        if (game.state != GameState.WAITING) {
            ctx.respond("This game has already started!");
            return;
        }

        if (game.players.size() < 3) {
            ctx.respond("You need at least 3 players to start Uno!");
            return;
        }

        // Start the game
        game.startGame();

        Guild guild = Bot.jda.getGuildById(game.guildID);
        if (guild == null) {
            ctx.respond("Guild not found.");
            return;
        }

        TextChannel channel = guild.getTextChannelById(game.channelID);
        if (channel == null) {
            ctx.respond("Channel not found.");
            return;
        }

        if (game.messageID == null || game.messageID.isEmpty()) {
            ctx.respond("Game message ID is missing.");
            return;
        }

        // Update message will be handled by startGame() -> updateGameMessage()
        ctx.respond("Game started!", true);
    }

    @Override
    public String getName() {
        return "uno:start";
    }
}

