package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.BlackjackUtils;
import dev.coolbot.bot.db.objects.games.BlackjackGame;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.games.BlackjackService;
import dev.coolbot.bot.services.games.GameDisplayUtil;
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

public class BlackjackCommand extends CommandBase {
    private static final long MIN_BET = 1000; // $10.00 in cents
    private static final long MAX_BET = 1000000; // $10,000.00 in cents

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        // Bet comes in as dollars from user, convert to cents
        long betDollars = ctx.getOptions("bet").getAsLong();
        long bet = betDollars * 100; // Convert to cents
        
        if (!ctx.isFromGuild() || ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }
        
        String userId = ctx.getUser().getId();
        
        try {
            BlackjackService.GameStartResult result = BlackjackService.startGame(
                userId, bet, ctx.getGuild().getId(), ctx.getChannel().getId()
            );
            
            BlackjackGame game = result.game;
        List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
        Container container;
        
            if (result.endedImmediately) {
                // Game ended immediately (natural blackjack)
                StringBuilder resultText = new StringBuilder();
                resultText.append(GameDisplayUtil.formatBlackjackDisplay(game));
                resultText.append("\n\n");
            
            long payout = 0;
            switch (game.result) {
                case BLACKJACK:
                    payout = (long) (bet * 2.5);
                    resultText.append("**Blackjack! 🎉** You received **$").append(String.format("%,.2f", payout / 100.0)).append("**.");
                    break;
                case PUSH:
                    payout = bet;
                    resultText.append("**Push!** Both have blackjack. Your bet of **$").append(String.format("%,.2f", payout / 100.0)).append("** was returned.");
                    break;
                case LOSE:
                    resultText.append("**Dealer Blackjack!** You lost **$").append(String.format("%,.2f", bet / 100.0)).append("**.");
                    break;
                case WIN:
                    payout = bet * 2;
                    resultText.append("**You won! 🎉** You received **$").append(String.format("%,.2f", payout / 100.0)).append("**.");
                    break;
            }
            
            children.add(TextDisplay.of(resultText.toString()));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                    Button.primary("blackjack:playagain:" + game.gameID + ":" + userId + ":" + bet, "Play Again")
            ));
            container = Container.of(children);
        } else {
            // Normal game - show buttons
                children.add(TextDisplay.of(GameDisplayUtil.formatBlackjackDisplay(game)));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            
            List<Button> buttons = new ArrayList<>();
                buttons.add(Button.primary("blackjack:hit:" + game.gameID + ":" + userId, "Hit"));
                buttons.add(Button.secondary("blackjack:stand:" + game.gameID + ":" + userId, "Stand"));
            if (game.playerHand.size() == 2) {
                    buttons.add(Button.success("blackjack:double:" + game.gameID + ":" + userId, "Double Down"));
            }
            children.add(ActionRow.of(buttons));
            container = Container.of(children);
        }
        
        ctx.getEvent().replyComponents(container)
            .useComponentsV2()
            .queue(hook -> {
                hook.retrieveOriginal().queue(message -> {
                    game.messageID = message.getId();
                    BlackjackUtils.addBlackjackToDB(game);
                });
            });
        } catch (IllegalArgumentException e) {
            ctx.respondE(e.getMessage());
        } catch (Exception e) {
            ctx.respondE("An error occurred while starting the game: " + e.getMessage());
        }
    }

    @Override
    public String getName() {
        return "gamble blackjack";
    }

    @Override
    public String getHelp() {
        return "Play a game of blackjack";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.INTEGER, "bet", "Bet amount (in dollars)", true)
                .setMinValue((int)(MIN_BET / 100))
                .setMaxValue((int)(MAX_BET / 100))
        );
    }
}

