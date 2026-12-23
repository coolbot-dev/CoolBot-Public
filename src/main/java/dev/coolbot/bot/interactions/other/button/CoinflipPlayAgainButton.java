package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.CoinflipUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.CoinflipGame;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class CoinflipPlayAgainButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String gameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        long betAmount = Long.parseLong(ctx.getArg(4));
        String choice = ctx.getArg(5);
        
        CoinflipGame oldGame = CoinflipUtils.findCoinflipByID(gameID);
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
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Deduct bet (can go negative)
        profile.subtractBalance(betAmount);
        EconProfileUtils.updateEconProfile(profile);
        
        String newGameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        CoinflipGame game = new CoinflipGame(newGameID, userId, oldGame.guildID, oldGame.channelID, betAmount, choice);
        CoinflipUtils.addCoinflipToDB(game);
        
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Coinflip\n\n**Bet:** $" + String.format("%,.2f", betAmount / 100.0) + "\n**Your Choice:** " + choice));
        children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        children.add(ActionRow.of(
            Button.primary("coinflip:flip:" + newGameID + ":" + userId, "Flip Coin")
        ));
        
        Container container = Container.of(children);
        
        if (oldGame.messageID != null && !oldGame.messageID.isEmpty()) {
            channel.retrieveMessageById(oldGame.messageID).queue(message -> {
                if (message != null) {
                    message.editMessage("").useComponentsV2().setComponents(container).queue(edited -> {
                        game.messageID = edited.getId();
                        CoinflipUtils.addCoinflipToDB(game);
                    });
                }
            });
        }
        
        ctx.getEvent().getHook().deleteOriginal().queue();
    }

    @Override
    public String getName() {
        return "coinflip:playagain";
    }
}


