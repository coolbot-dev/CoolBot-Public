package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.StockApiService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.IOException;
import java.util.List;

public class QuoteCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String ticker = ctx.getOptions("ticker").getAsString().toUpperCase().trim();
        
        // Validate input
        if (ticker.isEmpty() || ticker.length() > 10) {
            ctx.respondE("Invalid ticker symbol. Ticker must be 1-10 characters.");
            return;
        }
        
        StockApiService stockService = StockApiService.getInstance();
        StockApiService.QuoteData quote;
        
        try {
            quote = stockService.getQuote(ticker);
            if (quote == null) {
                ctx.respondE("Failed to fetch stock quote for **" + ticker + "**. Please check the ticker symbol and try again.");
                return;
            }
        } catch (IOException e) {
            ctx.respondE("Error fetching stock quote: " + e.getMessage());
            return;
        }
        
        // Build response
        StringBuilder response = new StringBuilder();
        response.append("**Stock Quote - ").append(ticker).append("**\n\n");
        response.append("**Current Price:** $").append(String.format("%.2f", quote.getCurrentPriceAsDouble())).append("\n");
        
        String changeStr = quote.change >= 0 ? "+" : "";
        String percentChangeStr = quote.percentChange >= 0 ? "+" : "";
        
        response.append("**Change:** ").append(changeStr).append("$").append(String.format("%.2f", quote.change))
                .append(" (").append(percentChangeStr).append(String.format("%.2f", quote.percentChange)).append("%)\n");
        response.append("**Open:** $").append(String.format("%.2f", quote.open)).append("\n");
        response.append("**High:** $").append(String.format("%.2f", quote.high)).append("\n");
        response.append("**Low:** $").append(String.format("%.2f", quote.low)).append("\n");
        response.append("**Previous Close:** $").append(String.format("%.2f", quote.previousClose));
        
        ctx.respondE(response.toString());
    }
    
    @Override
    public String getName() {
        return "stock quote";
    }
    
    @Override
    public String getHelp() {
        return "Get current stock quote for a ticker symbol. Usage: /stock quote ticker:<SYMBOL>";
    }
    
    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "ticker", "Stock ticker symbol (e.g., AAPL)", true)
        );
    }
}

