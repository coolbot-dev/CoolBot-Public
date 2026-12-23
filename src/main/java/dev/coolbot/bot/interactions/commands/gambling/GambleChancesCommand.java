package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class GambleChancesCommand extends CommandBase {
    
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        StringBuilder response = new StringBuilder();
        response.append("## Casino Games - Odds & House Edge\n\n");
        
        // Coinflip
        response.append("### Coinflip\n");
        response.append("**Win Chance:** 50%\n");
        response.append("**Payout:** 2x bet (1:1)\n");
        response.append("**House Edge:** 0%\n");
        response.append("Bet on heads or tails. Double your bet if you win.\n\n");
        
        // Roulette
        response.append("### Roulette\n");
        response.append("European roulette with 37 numbers (0-36).\n");
        response.append("**Red/Black/Even/Odd/High/Low:**\n");
        response.append("- Win Chance: 48.65% (18/37)\n");
        response.append("- Payout: 2x bet (1:1)\n");
        response.append("**Dozen Bets (1-12, 13-24, 25-36):**\n");
        response.append("- Win Chance: 32.43% (12/37)\n");
        response.append("- Payout: 3x bet (2:1)\n");
        response.append("**Single Number (0-36):**\n");
        response.append("- Win Chance: 2.70% (1/37)\n");
        response.append("- Payout: 36x bet (35:1)\n");
        response.append("**House Edge:** 2.70%\n\n");
        
        // Slots
        response.append("### Slots\n");
        response.append("Spin the reels and match symbols for big wins.\n");
        response.append("**Jackpot (Three 7s):**\n");
        response.append("- Win Chance: ~0.29% (1/343)\n");
        response.append("- Payout: 100x bet\n");
        response.append("**Big Win (Three BARs):**\n");
        response.append("- Win Chance: ~0.29% (1/343)\n");
        response.append("- Payout: 10x bet\n");
        response.append("**Medium Win (Three BELLs):**\n");
        response.append("- Win Chance: ~0.29% (1/343)\n");
        response.append("- Payout: 5x bet\n");
        response.append("**Small Win (Other matches):**\n");
        response.append("- Win Chance: ~37%\n");
        response.append("- Payout: 2x bet\n");
        response.append("**House Edge:** ~26%\n\n");
        
        // Blackjack
        response.append("### Blackjack\n");
        response.append("Beat the dealer without going over 21. Uses standard blackjack rules.\n");
        response.append("**Natural Blackjack:**\n");
        response.append("- Payout: 2.5x bet\n");
        response.append("**Regular Win:**\n");
        response.append("- Payout: 2x bet\n");
        response.append("**Push (Tie):**\n");
        response.append("- Bet returned\n");
        response.append("**House Edge:** ~0.5% (with optimal play)\n");
        response.append("Dealer must hit on 16 and stand on 17.\n\n");
        
        response.append("**Note:** All games require a minimum bet of $10 and maximum bet of $10,000.");
        
        ctx.respond(response.toString());
    }

    @Override
    public String getName() {
        return "gamble chances";
    }

    @Override
    public String getHelp() {
        return "View detailed odds and house edge for all casino games";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of();
    }
}


