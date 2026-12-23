package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Map;

public class BalanceCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String userId;
        String displayName;
        
        // Check if user option is provided
        if (ctx.getOptions("user") != null) {
            userId = ctx.getOptions("user").getAsUser().getId();
            displayName = ctx.getOptions("user").getAsUser().getAsMention();
        } else {
            userId = ctx.getUser().getId();
            displayName = ctx.getUser().getAsMention();
        }
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        
        profile.calculateInterest();
        EconProfileUtils.updateEconProfile(profile);
        
        StringBuilder response = new StringBuilder();
        response.append("## Financial Status - ").append(displayName).append("\n\n");
        response.append("**Balance:** $").append(String.format("%,.2f", profile.getBalance() / 100.0)).append("\n");
        
        if (profile.hasLoan()) {
            response.append("**Loan:** $").append(String.format("%,.2f", profile.getLoanAmount() / 100.0))
                    .append(" ($").append(String.format("%,.2f", profile.getLoanInterest() / 100.0))
                    .append(" interest)\n");
        }
        
        // Calculate portfolio value if user has stocks (in cents)
        Map<String, Integer> holdings = profile.getStockHoldings();
        long portfolioValueCents = 0;
        if (!holdings.isEmpty()) {
            dev.coolbot.bot.utils.StockApiService stockService = dev.coolbot.bot.utils.StockApiService.getInstance();
            for (Map.Entry<String, Integer> entry : holdings.entrySet()) {
                String ticker = entry.getKey();
                int quantity = entry.getValue();
                if (quantity > 0) {
                    try {
                        long currentPrice = stockService.getCurrentPrice(ticker);
                        if (currentPrice > 0) {
                            portfolioValueCents += currentPrice * quantity;
                        }
                    } catch (Exception e) {
                        // Ignore errors for individual stocks in balance display
                    }
                }
            }
        }
        
        // Net worth is already in cents, convert to dollars for display
        response.append("**Net Worth:** $").append(String.format("%,.2f", profile.getNetWorthWithPortfolio(portfolioValueCents) / 100.0)).append("\n");
        
        if (portfolioValueCents > 0) {
            response.append("**Portfolio Value:** $").append(String.format("%,.2f", portfolioValueCents / 100.0)).append("\n");
        }
        
        if (profile.isInDebt()) {
            response.append("\n*This user is currently in debt.*");
        }
        
        // Check if user wants public response
        boolean isPublic = ctx.getOptions("public") != null && ctx.getOptions("public").getAsBoolean();
        
        if (isPublic) {
            ctx.respond(response.toString());
        } else {
            ctx.respondE(response.toString());
        }
    }

    @Override
    public String getName() {
        return "gamble balance";
    }

    @Override
    public String getHelp() {
        return "Check your current balance, loan status, and net worth";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.USER, "user", "User to check balance of (optional)", false),
            new OptionData(OptionType.BOOLEAN, "public", "Send the response publicly (optional)", false)
        );
    }
}

