package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.SlotsUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.SlotsGame;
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

public class SlotsSpinButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        SlotsGame game = SlotsUtils.findSlotsByID(gameID);
        
        if (game == null) {
            ctx.respond("Game not found.");
            return;
        }
        
        String userId = ctx.getAuthorId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance (cannot bet with negative balance)
        if (profile.getBalance() < game.betAmount) {
            ctx.respond(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to spin.", 
                    profile.getBalance() / 100.0, game.betAmount / 100.0));
            return;
        }
        
        // Deduct bet for this spin
        profile.subtractBalance(game.betAmount);
        
        game.spin();
        long payout = game.calculatePayout();
        
        if (payout > 0) {
            profile.addBalance(payout);
            // Send feed notification for win
            EconFeedUtil.sendGameWin(game.guildID, userId, "Slots", payout);
        } else {
            // Send feed notification for loss
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Slots", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        SlotsUtils.addSlotsToDB(game);
        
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
            
            String reelsDisplay = game.getSymbolEmoji(game.reels.get(0)) + " " + 
                                 game.getSymbolEmoji(game.reels.get(1)) + " " + 
                                 game.getSymbolEmoji(game.reels.get(2));
            
            String resultText = "## Slots\n\n**Bet:** $" + String.format("%,.2f", game.betAmount / 100.0) + " per spin\n";
            resultText += "**Reels:** " + reelsDisplay + "\n\n";
            
            if (payout > 0) {
                resultText += "**You won! 🎉** You received **$" + String.format("%,.2f", payout / 100.0) + "**!";
            } else {
                resultText += "**No win.** You lost **$" + String.format("%,.2f", game.betAmount / 100.0) + "**.";
            }
            
            children.add(TextDisplay.of(resultText));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                Button.primary("slots:spin:" + gameID + ":" + userId, "Spin Again")
            ));
            
            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        
        ctx.getEvent().getHook().deleteOriginal().queue();
    }

    @Override
    public String getName() {
        return "slots:spin";
    }
}

