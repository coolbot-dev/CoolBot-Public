package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.RouletteUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.RouletteGame;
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

import java.util.ArrayList;
import java.util.List;

public class RouletteSpinButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        RouletteGame game = RouletteUtils.findRouletteByID(gameID);
        
        if (game == null) {
            ctx.respond("Game not found.");
            return;
        }
        
        if (game.spun) {
            ctx.respond("Wheel has already been spun.");
            return;
        }
        
        if (game.bets.isEmpty()) {
            ctx.respond("You must place at least one bet before spinning.");
            return;
        }
        
        game.spin();
        long totalPayout = game.calculateTotalPayout();
        
        String userId = ctx.getAuthorId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Calculate total bet for feed notification
        long totalBetAmount = game.bets.values().stream().mapToLong(Long::longValue).sum();
        
        if (totalPayout > 0) {
            profile.addBalance(totalPayout);
            // Send feed notification for win
            EconFeedUtil.sendGameWin(game.guildID, userId, "Roulette", totalPayout);
        } else {
            // Send feed notification for loss
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Roulette", totalBetAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        game.state = GameState.ENDED;
        RouletteUtils.addRouletteToDB(game);
        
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
            
            StringBuilder resultText = new StringBuilder();
            resultText.append("## Roulette\n\n");
            resultText.append("**Winning Number:** ").append(game.winningNumber).append(" (").append(game.winningColor).append(")\n\n");
            
            resultText.append("**Your Bets:**\n");
            long totalBet = 0;
            for (var entry : game.bets.entrySet()) {
                long betAmount = entry.getValue();
                totalBet += betAmount;
                long payout = game.calculatePayout(entry.getKey(), betAmount);
                String betDisplay = entry.getKey();
                // Format number bets better: "number:17" -> "Number 17"
                if (betDisplay.startsWith("number:")) {
                    String number = betDisplay.substring(7);
                    betDisplay = "Number " + number;
                } else {
                    // Capitalize first letter for other bet types
                    betDisplay = betDisplay.substring(0, 1).toUpperCase() + betDisplay.substring(1);
                }
                resultText.append("- ").append(betDisplay).append(": $").append(String.format("%,.2f", betAmount / 100.0));
                if (payout > 0) {
                    resultText.append(" - **WON $").append(String.format("%,.2f", payout / 100.0)).append("! 🎉**");
                } else {
                    resultText.append(" - Lost");
                }
                resultText.append("\n");
            }
            
            resultText.append("\n**Total Bet:** $").append(String.format("%,.2f", totalBet / 100.0)).append("\n");
            if (totalPayout > 0) {
                resultText.append("**Total Winnings:** $").append(String.format("%,.2f", totalPayout / 100.0)).append(" 🎉");
            } else {
                resultText.append("**Total Loss:** $").append(String.format("%,.2f", totalBet / 100.0));
            }
            
            children.add(TextDisplay.of(resultText.toString()));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                Button.primary("roulette:playagain:" + gameID + ":" + userId, "Play Again")
            ));
            
            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        
        // Delete the ephemeral "thinking" message
        ctx.getEvent().getHook().deleteOriginal().queue();
    }

    @Override
    public String getName() {
        return "roulette:spin";
    }
}

