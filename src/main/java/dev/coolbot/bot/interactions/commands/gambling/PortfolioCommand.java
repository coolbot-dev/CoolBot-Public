package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.StockApiService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public class PortfolioCommand extends CommandBase {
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
        
        // Defer response to prevent timeout while fetching stock prices
        boolean isPublic = ctx.getOptions("public") != null && ctx.getOptions("public").getAsBoolean();
        ctx.getEvent().deferReply(!isPublic).queue();
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        Map<String, Integer> holdings = profile.getStockHoldings();
        
        if (holdings.isEmpty()) {
            ctx.getEvent().getHook().sendMessage("**Portfolio - " + displayName + "**\n\nYou don't own any stocks.").setEphemeral(!isPublic).queue();
            return;
        }
        
        StockApiService stockService = StockApiService.getInstance();
        StringBuilder response = new StringBuilder();
        response.append("**Portfolio - ").append(displayName).append("**\n\n");
        
        long totalPortfolioValue = 0;
        long totalCostBasis = 0;
        
        for (Map.Entry<String, Integer> entry : holdings.entrySet()) {
            String ticker = entry.getKey();
            int quantity = entry.getValue();
            
            if (quantity <= 0) {
                continue; // Skip negative quantities (shorts)
            }
            
            // Get current price
            long currentPrice;
            try {
                currentPrice = stockService.getCurrentPrice(ticker);
                if (currentPrice <= 0) {
                    response.append("**").append(ticker).append("**: ").append(quantity)
                            .append(" shares (Price unavailable)\n");
                    continue;
                }
            } catch (IOException e) {
                response.append("**").append(ticker).append("**: ").append(quantity)
                        .append(" shares (Error fetching price)\n");
                continue;
            }
            
            // Calculate values (all in cents)
            long currentValue = currentPrice * quantity;
            long avgBuyPrice = profile.getAverageBuyPrice(ticker);
            long costBasis = avgBuyPrice * quantity;
            long gainLoss = currentValue - costBasis;
            double gainLossPercent = costBasis > 0 ? (gainLoss * 100.0 / costBasis) : 0.0;
            
            totalPortfolioValue += currentValue;
            totalCostBasis += costBasis;
            
            // Format response for this stock - show actual decimal values
            String gainLossStr = gainLoss >= 0 ? "+" : "";
            String gainLossPercentStr = gainLossPercent >= 0 ? "+" : "";
            
            response.append("**").append(ticker).append("**\n");
            response.append("  Quantity: ").append(quantity).append(" shares\n");
            response.append("  Avg Buy Price: $").append(String.format("%.2f", avgBuyPrice / 100.0)).append("\n");
            response.append("  Current Price: $").append(String.format("%.2f", currentPrice / 100.0)).append("\n");
            response.append("  Total Value: $").append(String.format("%,.2f", currentValue / 100.0)).append("\n");
            response.append("  Gain/Loss: ").append(gainLossStr).append("$").append(String.format("%,.2f", gainLoss / 100.0))
                    .append(" (").append(gainLossPercentStr).append(String.format("%.2f", gainLossPercent)).append("%)\n\n");
        }
        
        // Add totals
        long totalGainLoss = totalPortfolioValue - totalCostBasis;
        double totalGainLossPercent = totalCostBasis > 0 ? (totalGainLoss * 100.0 / totalCostBasis) : 0.0;
        String totalGainLossStr = totalGainLoss >= 0 ? "+" : "";
        String totalGainLossPercentStr = totalGainLossPercent >= 0 ? "+" : "";
        
        response.append("**Total Portfolio Value:** $").append(String.format("%,.2f", totalPortfolioValue / 100.0)).append("\n");
        response.append("**Total Cost Basis:** $").append(String.format("%,.2f", totalCostBasis / 100.0)).append("\n");
        response.append("**Total Gain/Loss:** ").append(totalGainLossStr).append("$").append(String.format("%,.2f", totalGainLoss / 100.0))
                .append(" (").append(totalGainLossPercentStr).append(String.format("%.2f", totalGainLossPercent)).append("%)");
        
        ctx.getEvent().getHook().sendMessage(response.toString()).setEphemeral(!isPublic).queue();
    }
    
    @Override
    public String getName() {
        return "stock portfolio";
    }
    
    @Override
    public String getHelp() {
        return "View your stock portfolio and current holdings. Usage: /stock portfolio";
    }
    
    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.USER, "user", "User whose portfolio to view (optional)", false),
            new OptionData(OptionType.BOOLEAN, "public", "Send the response publicly (optional)", false)
        );
    }
}

