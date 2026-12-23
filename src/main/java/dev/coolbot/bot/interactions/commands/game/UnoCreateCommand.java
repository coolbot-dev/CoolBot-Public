package dev.coolbot.bot.interactions.commands.game;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.UnoUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.UnoGame;
import dev.coolbot.bot.db.objects.games.UnoPlayer;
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

import static dev.coolbot.bot.db.dbutils.DBUtils.isGameObjInDB;

public class UnoCreateCommand extends CommandBase {
    private static final long MIN_BET = 1000; // $10.00 in cents
    private static final long MAX_BET = 1000000; // $10,000.00 in cents

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.isFromGuild() || ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }

        // Bet comes in as dollars from user, convert to cents
        long betDollars = ctx.getOptions("bet").getAsLong();
        long bet = betDollars * 100; // Convert to cents

        if (bet < MIN_BET || bet > MAX_BET) {
            ctx.respondE(String.format("Bet amount must be between **$%.2f** and **$%.2f**.", MIN_BET / 100.0, MAX_BET / 100.0));
            return;
        }

        String userId = ctx.getUser().getId();
        
        // Check balance and deduct bet for owner
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        if (profile.getBalance() < bet) {
            ctx.respondE(String.format("You need **$%.2f** to create an Uno game with this bet. Your current balance is **$%.2f**.", bet / 100.0, profile.getBalance() / 100.0));
            return;
        }
        
        // Deduct bet from owner
        profile.subtractBalance(bet);
        EconProfileUtils.updateEconProfile(profile);

        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");

        while (isGameObjInDB(gameID)) {
            gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        }

        UnoGame unoGame = new UnoGame(gameID, new UnoPlayer(ctx.getMember()), ctx.getGuild().getId(), ctx.getChannel().getId(), bet);
        unoGame.addPlayerBet(userId, bet);
        UnoUtils.addUnoToDB(unoGame);

        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("## Uno\n\n**Bet:** $" + String.format("%,.2f", bet / 100.0) + " per player\n\n**Players:**\n- " + ctx.getUser().getEffectiveName() + "\n\nClick Join to participate!"));
        children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
        children.add(ActionRow.of(
            Button.success("uno:join:" + gameID + ":" + userId, "Join Game"),
            Button.primary("uno:start:" + gameID + ":" + userId, "Start Game").asDisabled()
        ));

        Container container = Container.of(children);

        ctx.getEvent().replyComponents(container)
            .useComponentsV2()
            .queue(hook -> {
                hook.retrieveOriginal().queue(message -> {
                    unoGame.messageID = message.getId();
                    UnoUtils.addUnoToDB(unoGame);
                });
            });
    }

    @Override
    public String getName() {
        return "uno create";
    }

    @Override
    public String getHelp() {
        return "Creates a new UNO game with betting. Players can join and start the game using buttons.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.INTEGER, "bet", "Bet amount per player (in dollars)", true)
                .setMinValue((int)(MIN_BET / 100))
                .setMaxValue((int)(MAX_BET / 100))
        );
    }
}
