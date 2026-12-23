package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.EconFeedUtil;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.util.ArrayList;
import java.util.List;

public class UnoPlay implements IButtonInteraction {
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

        UnoPlayer currentPlayer = game.getNextPlayer();
        TextChannel channel;
        Guild guild = null;

        guild = Bot.jda.getGuildById(game.guildID);
        // If either the guild or channel are not found, it is not possible to retrieve the message
        if (guild == null) {
            throw new NullPointerException("Guild not found!");
        }
        channel = guild.getTextChannelById(game.channelID);
        if (channel == null) {
            throw new NullPointerException("Channel not found!");
        }

        // Just to count how many cards they drew
        int preDrawCardCount = currentPlayer.getCards().size();
        // Draw the cards (drawCard draws until the player has a valid card)
        UnoPlayer postDrawPlayer = game.drawCard(currentPlayer);

        int cardsDrawn = postDrawPlayer.getCards().size() - preDrawCardCount;



        UnoGame.UnoCard unoCard = game.getValidCardsToPlay(postDrawPlayer).get(0);
        if (unoCard.color.equals(UnoGame.UnoCardColor.BLACK)) {
            String clrBtnID = "uno:wild:" + gameID + ":" + currentPlayer.snowflakeID;
            
            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of("## Your Turn\n\n**Top Card:** " + game.lastPlayed().toString() + "\n\n**You drew " + cardsDrawn + " cards and played:** " + unoCard + "\n\n**Select a color:**"));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                Button.secondary(clrBtnID + ":red:" + unoCard.cardID, "Red").withEmoji(Emoji.fromUnicode("🔴")),
                Button.secondary(clrBtnID + ":blue:" + unoCard.cardID, "Blue").withEmoji(Emoji.fromUnicode("🔵")),
                Button.secondary(clrBtnID + ":green:" + unoCard.cardID, "Green").withEmoji(Emoji.fromUnicode("🟢")),
                Button.secondary(clrBtnID + ":yellow:" + unoCard.cardID, "Yellow").withEmoji(Emoji.fromUnicode("🟡"))
            ));
            
            Container container = Container.of(children);
            // Edit the turn message to show color selection
            ctx.getEvent().getMessage().editMessageComponents(container).useComponentsV2().queue();
        } else {
            // Check if current player is about to win (has only 1 card left after drawing)
            boolean isWinning = postDrawPlayer.getCards().size() == 1;
            
            // We just play the first playable card, and update the message
            game.playCard(currentPlayer, unoCard.cardID);
            game.updateSelf();
            
            // Delete the turn message directly
            ctx.getEvent().getMessage().delete().queue();
            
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
                game.updateGameMessage(currentPlayer.getName() + " drew " + cardsDrawn + " cards and played a " + unoCard, true);
            }
            
            ctx.getEvent().getHook().sendMessage("You drew " + cardsDrawn + " cards!")
                    .setEphemeral(true)
                    .queue();
        }
    }

    @Override
    public String getName() {
        return "uno:play";
    }

}
