package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.BlackjackUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.BlackjackGame;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.games.BlackjackService;
import dev.coolbot.bot.services.games.GameDisplayUtil;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;

public class BlackjackHitButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        
        try {
            BlackjackGame game = BlackjackService.hit(gameID);
        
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
            
                String statusText = GameDisplayUtil.formatBlackjackDisplay(game);
            
            if (game.isBust(game.playerHand)) {
                statusText += "\n\n**Bust!** You lost **$" + String.format("%,.2f", game.betAmount / 100.0) + "**.";
                
                game.state = GameState.ENDED;
                game.result = BlackjackGame.BlackjackResult.LOSE;
                
                // Send feed notification for loss
                String userId = game.ownerID;
                EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
                profile.calculateInterest();
                dev.coolbot.bot.utils.EconFeedUtil.sendGameLoss(game.guildID, userId, "Blackjack", game.betAmount);
                
                BlackjackUtils.addBlackjackToDB(game);
                
                children.add(TextDisplay.of(statusText));
                children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
                children.add(ActionRow.of(
                    Button.primary("blackjack:playagain:" + gameID + ":" + ctx.getAuthorId() + ":" + game.betAmount, "Play Again")
                ));
            } else {
                children.add(TextDisplay.of(statusText));
                children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
                
                List<Button> buttons = new ArrayList<>();
                buttons.add(Button.primary("blackjack:hit:" + gameID + ":" + ctx.getAuthorId(), "Hit"));
                buttons.add(Button.secondary("blackjack:stand:" + gameID + ":" + ctx.getAuthorId(), "Stand"));
                children.add(ActionRow.of(buttons));
            }
            
            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        
        ctx.getEvent().getHook().deleteOriginal().queue();
        } catch (IllegalArgumentException e) {
            ctx.respond(e.getMessage());
        } catch (Exception e) {
            ctx.respond("An error occurred: " + e.getMessage());
        }
    }

    @Override
    public String getName() {
        return "blackjack:hit";
    }
}

