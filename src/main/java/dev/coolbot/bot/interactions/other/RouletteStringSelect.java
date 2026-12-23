package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.RouletteUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.RouletteGame;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;

public class RouletteStringSelect implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this menu.");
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
        
        String betType = ctx.getEvent().getValues().get(0);
        String userId = ctx.getAuthorId();
        
        // Default bet amount: $100.00 in cents
        long betAmount = 10000;
        
        // If "number" is selected, show number selection buttons instead of placing bet
        if (betType.equals("number")) {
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
            
            // Send ephemeral message with number range selection (split into two ranges to avoid component limit)
            // This message will be edited by RouletteNumberRangeButton to become the number selection
            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of("## Select Number Range\n\nChoose a number range to bet on:"));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                Button.secondary("roulette:numberrange:" + gameID + ":" + userId + ":0-18", "Numbers 0-18"),
                Button.secondary("roulette:numberrange:" + gameID + ":" + userId + ":19-36", "Numbers 19-36")
            ));
            
            Container container = Container.of(children);
            // Send ephemeral message - this will be edited by the range button to become the number selection
            ctx.getEvent().getHook().sendMessageComponents(container).useComponentsV2().setEphemeral(true).queue();
            return;
        }
        
        // Check if user has sufficient balance (cannot bet with negative balance)
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        if (profile.getBalance() < betAmount) {
            ctx.respond(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to bet.", 
                    profile.getBalance() / 100.0, betAmount / 100.0));
            return;
        }
        
        // Deduct bet
        profile.subtractBalance(betAmount);
        EconProfileUtils.updateEconProfile(profile);
        
        // Add bet to game
        game.bets.put(betType, betAmount);
        RouletteUtils.addRouletteToDB(game);
        
        // Update message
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
            children.add(TextDisplay.of("## Roulette\n\nPlace your bets using the menu below, then click Spin!"));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            
            StringSelectMenu betMenu = StringSelectMenu.create("roulette:bet:" + gameID + ":" + userId)
                .setPlaceholder("Select bet type...")
                .addOption("Red", "red", "1:1 payout")
                .addOption("Black", "black", "1:1 payout")
                .addOption("Even", "even", "1:1 payout")
                .addOption("Odd", "odd", "1:1 payout")
                .addOption("High (19-36)", "high", "1:1 payout")
                .addOption("Low (1-18)", "low", "1:1 payout")
                .addOption("Dozen 1 (1-12)", "dozen1", "2:1 payout")
                .addOption("Dozen 2 (13-24)", "dozen2", "2:1 payout")
                .addOption("Dozen 3 (25-36)", "dozen3", "2:1 payout")
                .addOption("Number (0-36)", "number", "35:1 payout")
                .build();
            
            children.add(ActionRow.of(betMenu));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            
            // Display current bets
            StringBuilder betsText = new StringBuilder("**Current Bets:**\n");
            if (game.bets.isEmpty()) {
                betsText.append("None");
            } else {
                for (var entry : game.bets.entrySet()) {
                    String betDisplay = entry.getKey();
                    // Format number bets better: "number:17" -> "Number 17"
                    if (betDisplay.startsWith("number:")) {
                        String number = betDisplay.substring(7);
                        betDisplay = "Number " + number;
                    } else {
                        // Capitalize first letter for other bet types
                        betDisplay = betDisplay.substring(0, 1).toUpperCase() + betDisplay.substring(1);
                    }
                    betsText.append("- ").append(betDisplay).append(": $").append(String.format("%,.2f", entry.getValue() / 100.0)).append("\n");
                }
            }
            children.add(TextDisplay.of(betsText.toString()));
            
            // Enable spin button if bets are placed
            children.add(ActionRow.of(
                Button.primary("roulette:spin:" + gameID + ":" + userId, "Spin")
                    .asEnabled()
            ));
            
            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        
        // Interaction is already deferred in ComponentInteractionHandler, no need to delete anything
    }

    @Override
    public String getName() {
        return "roulette:bet";
    }
}

