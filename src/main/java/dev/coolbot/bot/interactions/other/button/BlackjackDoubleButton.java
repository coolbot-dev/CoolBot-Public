package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.games.BlackjackGame;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.games.BlackjackService;
import dev.coolbot.bot.services.games.GameDisplayUtil;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;

public class BlackjackDoubleButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        
        try {
            BlackjackService.GameResult result = BlackjackService.doubleDown(gameID);
            BlackjackGame game = result.game;
            
        StringBuilder resultTextBuilder = new StringBuilder();
        resultTextBuilder.append("## Blackjack\n\n**Bet:** $").append(String.format("%,.2f", game.betAmount / 100.0)).append(" (doubled)\n");
            resultTextBuilder.append("**Your Hand:** ").append(GameDisplayUtil.formatHand(game.playerHand)).append(" (").append(game.calculateHandValue(game.playerHand)).append(")\n");
            resultTextBuilder.append("**Dealer Hand:** ").append(GameDisplayUtil.formatDealerHand(game)).append("\n\n");
        
        switch (game.result) {
            case WIN:
                    resultTextBuilder.append("**You won! 🎉** You received **$").append(String.format("%,.2f", result.payout / 100.0)).append("**.");
                break;
            case BLACKJACK:
                    resultTextBuilder.append("**Blackjack! 🎉** You received **$").append(String.format("%,.2f", result.payout / 100.0)).append("**.");
                break;
            case PUSH:
                    resultTextBuilder.append("**Push!** Your bet of **$").append(String.format("%,.2f", result.payout / 100.0)).append("** was returned.");
                break;
            case LOSE:
                resultTextBuilder.append("**You lost.** You lost **$").append(String.format("%,.2f", game.betAmount / 100.0)).append("**.");
                break;
        }
        
        final String resultText = resultTextBuilder.toString();
        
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
            children.add(TextDisplay.of(resultText));
            children.add(net.dv8tion.jda.api.components.separator.Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(net.dv8tion.jda.api.components.actionrow.ActionRow.of(
                net.dv8tion.jda.api.components.buttons.Button.primary("blackjack:playagain:" + gameID + ":" + userId + ":" + (game.betAmount / 2), "Play Again")
            ));
            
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
        return "blackjack:double";
    }
}

