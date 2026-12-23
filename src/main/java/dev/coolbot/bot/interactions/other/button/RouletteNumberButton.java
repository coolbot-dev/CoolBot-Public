package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.RouletteUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.RouletteGame;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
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

public class RouletteNumberButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        int number = Integer.parseInt(ctx.getArg(4));
        
        RouletteGame game = RouletteUtils.findRouletteByID(gameID);
        
        if (game == null) {
            ctx.respond("Game not found.");
            return;
        }
        
        if (game.spun) {
            ctx.respond("Wheel has already been spun.");
            return;
        }
        
        // Default bet amount: $100.00 in cents
        long betAmount = 10000;
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance (cannot bet with negative balance)
        if (profile.getBalance() < betAmount) {
            ctx.respond(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to bet.", 
                    profile.getBalance() / 100.0, betAmount / 100.0));
            return;
        }
        
        // Deduct bet
        profile.subtractBalance(betAmount);
        EconProfileUtils.updateEconProfile(profile);
        
        // Add bet to game with format "number:17"
        String betKey = "number:" + number;
        game.bets.put(betKey, betAmount);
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
        
        // Update the main game message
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
                        String num = betDisplay.substring(7);
                        betDisplay = "Number " + num;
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
            ));
            
            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        
        // Edit the ephemeral number selection message to show bet confirmation
        // Determine the range from the number (number buttons are in ranges 0-18 or 19-36)
        String range = (number <= 18) ? "0-18" : "19-36";
        int start, end;
        if (range.equals("0-18")) {
            start = 0;
            end = 18;
        } else {
            start = 19;
            end = 36;
        }
        
        // Get all number bets placed by this user in this range for display
        StringBuilder betConfirmations = new StringBuilder("**Bets placed:**\n");
        boolean hasBets = false;
        for (int i = start; i <= end; i++) {
            String numBetKey = "number:" + i;
            if (game.bets.containsKey(numBetKey)) {
                betConfirmations.append("- Number ").append(i).append("\n");
                hasBets = true;
            }
        }
        if (!hasBets) {
            betConfirmations.append("None");
        }
        
        // Build the updated ephemeral message with bet confirmation
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> ephemeralChildren = new ArrayList<>();
        ephemeralChildren.add(TextDisplay.of("## Select Number (" + range + ")\n\nChoose a number to bet on:"));
        ephemeralChildren.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        
        // Add bet confirmation text
        ephemeralChildren.add(TextDisplay.of(betConfirmations.toString()));
        ephemeralChildren.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        
        // Recreate number buttons
        List<Button> numberButtons = new ArrayList<>();
        for (int i = start; i <= end; i++) {
            numberButtons.add(Button.secondary(
                "roulette:number:" + gameID + ":" + userId + ":" + i, String.valueOf(i)
            ));
        }
        
        // Add buttons in rows of 5
        for (int i = 0; i < numberButtons.size(); i += 5) {
            int rowEnd = Math.min(i + 5, numberButtons.size());
            ephemeralChildren.add(ActionRow.of(numberButtons.subList(i, rowEnd)));
        }
        
        // Add a back button in the last row
        ephemeralChildren.add(ActionRow.of(
            Button.secondary("roulette:back:" + gameID + ":" + userId, "← Back")
        ));
        
        Container ephemeralContainer = Container.of(ephemeralChildren);
        // Edit the same ephemeral message that contains the number buttons
        // This updates the message to show bet confirmations while keeping the buttons available
        ctx.getMessage().editMessageComponents(ephemeralContainer).useComponentsV2().queue();
    }

    @Override
    public String getName() {
        return "roulette:number";
    }
}

