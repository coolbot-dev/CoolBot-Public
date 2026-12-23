package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.BlackjackUtils;
import dev.coolbot.bot.db.objects.games.BlackjackGame;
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

public class BlackjackPlayAgainButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        long betAmount = Long.parseLong(ctx.getArg(4));
        
        BlackjackGame oldGame = BlackjackUtils.findBlackjackByID(gameID);
        if (oldGame == null) {
            ctx.respond("Previous game not found.");
            return;
        }
        
        Guild guild = Bot.jda.getGuildById(oldGame.guildID);
        if (guild == null) {
            ctx.respond("Guild not found.");
            return;
        }
        
        TextChannel channel = guild.getTextChannelById(oldGame.channelID);
        if (channel == null) {
            ctx.respond("Channel not found.");
            return;
        }
        
        try {
            BlackjackService.GameStartResult result = BlackjackService.startGame(
                userId, betAmount, oldGame.guildID, oldGame.channelID
            );
            
            BlackjackGame game = result.game;
            
            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of(GameDisplayUtil.formatBlackjackDisplay(game)));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            
            if (!result.endedImmediately) {
                List<Button> buttons = new ArrayList<>();
                buttons.add(Button.primary("blackjack:hit:" + game.gameID + ":" + userId, "Hit"));
                buttons.add(Button.secondary("blackjack:stand:" + game.gameID + ":" + userId, "Stand"));
                if (game.playerHand.size() == 2) {
                    buttons.add(Button.success("blackjack:double:" + game.gameID + ":" + userId, "Double Down"));
                }
                children.add(ActionRow.of(buttons));
            }
            
            Container container = Container.of(children);
            
            if (oldGame.messageID != null && !oldGame.messageID.isEmpty()) {
                channel.retrieveMessageById(oldGame.messageID).queue(message -> {
                    if (message != null) {
                        message.editMessage("").useComponentsV2().setComponents(container).queue(edited -> {
                            game.messageID = edited.getId();
                            BlackjackUtils.addBlackjackToDB(game);
                        });
                    }
                });
            }
            
            ctx.getEvent().getHook().deleteOriginal().queue();
        } catch (IllegalArgumentException e) {
            ctx.respond(e.getMessage());
        } catch (Exception e) {
            ctx.respond("An error occurred: " + e.getMessage());
        }
    }

    @Override
    public String getName() {
        return "blackjack:playagain";
    }
}


