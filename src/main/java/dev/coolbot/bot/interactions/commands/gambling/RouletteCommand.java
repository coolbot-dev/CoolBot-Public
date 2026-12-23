package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.RouletteUtils;
import dev.coolbot.bot.db.objects.games.RouletteGame;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class RouletteCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.isFromGuild() || ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }
        
        String userId = ctx.getUser().getId();
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        RouletteGame game = new RouletteGame(gameID, userId, ctx.getGuild().getId(), ctx.getChannel().getId());
        RouletteUtils.addRouletteToDB(game);
        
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
        children.add(TextDisplay.of("**Current Bets:** None"));
        children.add(ActionRow.of(
            Button.primary("roulette:spin:" + gameID + ":" + userId, "Spin")
                .asDisabled()
        ));
        
        Container container = Container.of(children);
        
        ctx.getEvent().replyComponents(container)
            .useComponentsV2()
            .queue(hook -> {
                hook.retrieveOriginal().queue(message -> {
                    game.messageID = message.getId();
                    RouletteUtils.addRouletteToDB(game);
                });
            });
    }

    @Override
    public String getName() {
        return "gamble roulette";
    }

    @Override
    public String getHelp() {
        return "Play roulette and place bets on numbers, colors, and ranges";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of();
    }
}

