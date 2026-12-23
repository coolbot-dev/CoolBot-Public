package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.CoinflipUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.CoinflipGame;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.EconFeedUtil;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;

public class CoinflipFlipButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        CoinflipGame game = CoinflipUtils.findCoinflipByID(gameID);
        
        if (game == null) {
            ctx.respond("Game not found.");
            return;
        }
        
        if (game.flipped) {
            ctx.respond("Coin has already been flipped.");
            return;
        }
        
        game.flip();
        
        String userId = ctx.getAuthorId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance
        if (profile.getBalance() < game.betAmount) {
            ctx.respond(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to flip.", 
                    profile.getBalance() / 100.0, game.betAmount / 100.0));
            return;
        }
        
        // Deduct bet for this flip
        profile.subtractBalance(game.betAmount);
        
        boolean won = game.isWin();
        if (won) {
            long totalReturned = game.betAmount * 2; // Return bet + winnings
            profile.addBalance(totalReturned);
            // Send feed notification for win (total amount returned)
            EconFeedUtil.sendGameWin(game.guildID, userId, "Coinflip", totalReturned);
        } else {
            // Send feed notification for loss
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Coinflip", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        game.state = GameState.ENDED;
        CoinflipUtils.addCoinflipToDB(game);
        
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
            ctx.respond("Game message ID is missing. Please start a new game.");
            return;
        }
        
        channel.retrieveMessageById(game.messageID).queue(message -> {
            if (message == null) {
                ctx.respond("Game message not found. The game may have been deleted.");
                return;
            }
            
            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            
            String resultText = "## Coinflip\n\n**Bet:** $" + String.format("%,.2f", game.betAmount / 100.0) + "\n**Your Choice:** " + game.playerChoice + "\n**Result:** " + game.result;
            
            if (won) {
                resultText += "\n\n**You won! 🎉** You received **$" + String.format("%,.2f", (game.betAmount * 2) / 100.0) + "**.";
            } else {
                resultText += "\n\n**You lost.** You lost **$" + String.format("%,.2f", game.betAmount / 100.0) + "**.";
            }
            
            children.add(TextDisplay.of(resultText));
            children.add(net.dv8tion.jda.api.components.separator.Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(net.dv8tion.jda.api.components.actionrow.ActionRow.of(
                net.dv8tion.jda.api.components.buttons.Button.primary("coinflip:playagain:" + gameID + ":" + userId + ":" + game.betAmount + ":" + game.playerChoice, "Play Again")
            ));
            
            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        
        ctx.getEvent().getHook().deleteOriginal().queue();
    }

    @Override
    public String getName() {
        return "coinflip:flip";
    }
}

