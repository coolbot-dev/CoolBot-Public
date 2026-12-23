package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.EconFeedUtil;
import net.dv8tion.jda.api.entities.Guild;

import static dev.coolbot.bot.db.objects.games.UnoGame.getCardByID;

public class UnoWildButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to press this button.");
            return;
        }
        String gameID = ctx.getArg(2);


        UnoGame game = UnoUtils.findUnoByID(gameID);

        if (game.stopQueued) {
            game.state = GameState.ENDED;
            game.updateGameMessage("The game has been stopped", false);
            game.updateSelf();
        }

        UnoPlayer currentPlayer = game.getPlayer(ctx.getAuthorId());
        if (currentPlayer == null) {
            ctx.respond("Player not found in game.");
            return;
        }

        Guild guild = Bot.jda.getGuildById(game.guildID);
        if (guild == null) {
            ctx.respond("Guild not found.");
            return;
        }

        // Delete the message that contains the color selection buttons
        ctx.getEvent().getMessage().delete().queue();

        // Check if current player is about to win (has only 1 card left)
        boolean isWinning = currentPlayer.getCards().size() == 1;

        UnoGame.UnoCard cardByID = getCardByID(ctx.getArg(5));
        UnoGame.UnoCardColor unoCardColor = UnoGame.UnoCardColor.valueOf(ctx.getArg(4).toUpperCase());
        game.playCard(currentPlayer, cardByID, new UnoGame.UnoCard(unoCardColor, cardByID.type, null));

        // Check if current player won (they had 1 card and just played it)
        if (isWinning) {
            // Player won!
            long totalPot = game.getTotalPot();
            EconProfile winnerProfile = EconProfileUtils.findEconProfileByID(currentPlayer.snowflakeID);
            winnerProfile.calculateInterest();
            winnerProfile.addBalance(totalPot);
            EconProfileUtils.updateEconProfile(winnerProfile);
            
            // Send feed notification for win
            EconFeedUtil.sendGameWin(game.guildID, currentPlayer.snowflakeID, "Uno", totalPot);
            
            game.state = GameState.ENDED;
            game.updateGameMessage("**" + currentPlayer.getName() + " has won the game! 🎉**\n\n**Winnings:** $" + String.format("%,.2f", totalPot / 100.0), false);
            game.updateSelf();
        } else {
            String message = currentPlayer.getName() + " played a " + cardByID.toString() + " and changed the color to " + unoCardColor;
            if (cardByID.type.equals(UnoGame.UnoCardType.WILD_DRAW)) {
                message += " (+4)";
            }
            game.updateGameMessage(message, true);
        }
        
        // Delete the ephemeral "thinking" message
        ctx.getEvent().getHook().deleteOriginal().queue();
    }

    @Override
    public String getName() {
        return "uno:wild";
    }
}
