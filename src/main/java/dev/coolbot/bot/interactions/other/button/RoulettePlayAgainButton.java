package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.RouletteUtils;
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
import java.util.UUID;

public class RoulettePlayAgainButton implements IButtonInteraction {

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(ctx.getArg(3))) {
            ctx.respond("You are not allowed to use this button.");
            return;
        }
        
        String oldGameID = ctx.getArg(2);
        String userId = ctx.getAuthorId();
        
        RouletteGame oldGame = RouletteUtils.findRouletteByID(oldGameID);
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
        
        String newGameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        RouletteGame game = new RouletteGame(newGameID, userId, oldGame.guildID, oldGame.channelID);
        RouletteUtils.addRouletteToDB(game);
        
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Roulette\n\nPlace your bets using the menu below, then click Spin!"));
        children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        
        StringSelectMenu betMenu = StringSelectMenu.create("roulette:bet:" + newGameID + ":" + userId)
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
        children.add(TextDisplay.of("**Current Bets:** None"));
        children.add(ActionRow.of(
            Button.primary("roulette:spin:" + newGameID + ":" + userId, "Spin")
                .asDisabled()
        ));
        
        Container container = Container.of(children);
        
        if (oldGame.messageID != null && !oldGame.messageID.isEmpty()) {
            channel.retrieveMessageById(oldGame.messageID).queue(message -> {
                if (message != null) {
                    message.editMessage("").useComponentsV2().setComponents(container).queue(edited -> {
                        game.messageID = edited.getId();
                        RouletteUtils.addRouletteToDB(game);
                    });
                }
            });
        }
        
        ctx.getEvent().getHook().deleteOriginal().queue();
    }

    @Override
    public String getName() {
        return "roulette:playagain";
    }
}



