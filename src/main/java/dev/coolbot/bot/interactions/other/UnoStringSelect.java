package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import dev.coolbot.bot.utils.EconFeedUtil;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.util.ArrayList;
import java.util.List;

import static dev.coolbot.bot.db.objects.games.UnoGame.getCardByID;

public class UnoStringSelect implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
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
            return;
        }

        UnoPlayer currentPlayer = game.getNextPlayer();
        Guild guild = Bot.jda.getGuildById(game.guildID);
        if (guild == null) {
            ctx.respond("Guild not found.");
            return;
        }

        String selectedCardID = ctx.getEvent().getValues().get(0);
        UnoGame.UnoCard card = currentPlayer.getCard(selectedCardID);
        UnoGame.UnoCard cardByID = getCardByID(selectedCardID);
        
        // If the card is a wild card, the player must select a new color
        // Update the turn message to show color selection
        if (cardByID.color.equals(UnoGame.UnoCardColor.BLACK)) {
            String clrBtnID = "uno:wild:" + gameID + ":" + currentPlayer.snowflakeID;
            
            // Build message with hand visible so player can choose color strategically
            StringBuilder sb = new StringBuilder();
            sb.append("## Your Turn\n\n");
            sb.append("**Top Card:** ").append(game.lastPlayed().toString()).append("\n\n");
            sb.append("**You played:** ").append(card).append("\n\n");
            sb.append("**Your Remaining Cards:**\n");
            List<UnoGame.UnoCard> remainingCards = currentPlayer.getCards();
            for (UnoGame.UnoCard remainingCard : remainingCards) {
                sb.append("- ").append(remainingCard).append("\n");
            }
            sb.append("\n**Select a color:**");
            
            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of(sb.toString()));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                Button.secondary(clrBtnID + ":red:" + cardByID.cardID, "Red").withEmoji(Emoji.fromUnicode("🔴")),
                Button.secondary(clrBtnID + ":blue:" + cardByID.cardID, "Blue").withEmoji(Emoji.fromUnicode("🔵")),
                Button.secondary(clrBtnID + ":green:" + cardByID.cardID, "Green").withEmoji(Emoji.fromUnicode("🟢")),
                Button.secondary(clrBtnID + ":yellow:" + cardByID.cardID, "Yellow").withEmoji(Emoji.fromUnicode("🟡"))
            ));
            
            Container container = Container.of(children);
            // Edit the turn message (the message that contained the select menu) to show color selection
            ctx.getEvent().getMessage().editMessageComponents(container).useComponentsV2().queue();
        } else {
            // Check if current player is about to win (has only 1 card left)
            boolean isWinning = currentPlayer.getCards().size() == 1;
            
            // If it's a SKIP card, capture the player that will be skipped BEFORE playing the card
            UnoPlayer skippedPlayer = null;
            if (cardByID.type.equals(UnoGame.UnoCardType.SKIP)) {
                // Peek at the queue to get the next player (who will be skipped)
                skippedPlayer = game.players.peek();
            }
            
            game.playCard(currentPlayer, selectedCardID);

            // Delete the turn message directly (the message that contains the select menu)
            ctx.getEvent().getMessage().delete().queue();

            // Check if current player won (they had 1 card and just played it)
            if (isWinning) {
                // Player won! Calculate payout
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
                String logMessage = currentPlayer.getName() + " played " + card;
                // Check if next player was skipped
                if (cardByID.type.equals(UnoGame.UnoCardType.SKIP) && skippedPlayer != null) {
                    net.dv8tion.jda.api.entities.Member skippedMember = guild.getMemberById(skippedPlayer.snowflakeID);
                    String skippedName = skippedMember != null ? skippedMember.getEffectiveName() : skippedPlayer.snowflakeID;
                    logMessage += " (skipped " + skippedName + ")";
                }
                game.updateGameMessage(logMessage, true);
            }
        }
        
        // Interaction is already deferred

    }

    @Override
    public String getName() {
        return "uno:csm";
    }
}
