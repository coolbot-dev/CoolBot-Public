package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.CoinflipUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.CoinflipGame;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class CoinflipCommand extends CommandBase {
    private static final long MIN_BET = 1000; // $10.00 in cents
    private static final long MAX_BET = 1000000; // $10,000.00 in cents

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        // Bet comes in as dollars from user, convert to cents
        long betDollars = ctx.getOptions("bet").getAsLong();
        long bet = betDollars * 100; // Convert to cents
        String choice = ctx.getOptions("choice").getAsString().toUpperCase();
        
        if (bet < MIN_BET || bet > MAX_BET) {
            ctx.respondE(String.format("Bet amount must be between **$%.2f** and **$%.2f**.", MIN_BET / 100.0, MAX_BET / 100.0));
            return;
        }
        
        if (!choice.equals("HEADS") && !choice.equals("TAILS")) {
            ctx.respondE("Choice must be either **HEADS** or **TAILS**.");
            return;
        }
        
        String userId = ctx.getUser().getId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance (cannot bet with negative balance)
        if (profile.getBalance() < bet) {
            ctx.respondE(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to bet.", 
                    profile.getBalance() / 100.0, bet / 100.0));
            return;
        }
        
        if (!ctx.isFromGuild() || ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }
        
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        CoinflipGame game = new CoinflipGame(gameID, userId, ctx.getGuild().getId(), ctx.getChannel().getId(), bet, choice);
        CoinflipUtils.addCoinflipToDB(game);
        
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Coinflip\n\n**Bet:** $" + String.format("%,.2f", bet / 100.0) + "\n**Your Choice:** " + choice));
        children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        children.add(ActionRow.of(
            Button.primary("coinflip:flip:" + gameID + ":" + userId, "Flip Coin")
        ));
        
        Container container = Container.of(children);
        
        ctx.getEvent().replyComponents(container)
            .useComponentsV2()
            .queue(hook -> {
                hook.retrieveOriginal().queue(message -> {
                    game.messageID = message.getId();
                    CoinflipUtils.addCoinflipToDB(game);
                });
            });
    }

    @Override
    public String getName() {
        return "gamble coinflip";
    }

    @Override
    public String getHelp() {
        return "Flip a coin and double your bet if you win";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.INTEGER, "bet", "Bet amount (in dollars)", true)
                .setMinValue((int)(MIN_BET / 100))
                .setMaxValue((int)(MAX_BET / 100)),
            new OptionData(OptionType.STRING, "choice", "Your choice", true)
                .addChoice("Heads", "HEADS")
                .addChoice("Tails", "TAILS")
        );
    }
}

