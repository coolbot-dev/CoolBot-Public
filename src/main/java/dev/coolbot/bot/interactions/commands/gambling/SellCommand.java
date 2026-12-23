package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.StockTransaction;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.StockApiService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.IOException;
import java.util.List;

public class SellCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String userId = ctx.getUser().getId();
        String ticker = ctx.getOptions("ticker").getAsString().toUpperCase().trim();
        int quantity = ctx.getOptions("quantity").getAsInt();
        
        // Validate inputs
        if (ticker.isEmpty() || ticker.length() > 10) {
            ctx.respondE("Invalid ticker symbol. Ticker must be 1-10 characters.");
            return;
        }
        
        if (quantity <= 0) {
            ctx.respondE("Quantity must be greater than 0.");
            return;
        }
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user owns enough shares
        int sharesOwned = profile.getSharesOwned(ticker);
        if (sharesOwned < quantity) {
            ctx.respondE(String.format("Insufficient shares. You own **%d shares** of **%s**, but tried to sell **%d shares**.",
                    sharesOwned, ticker, quantity));
            return;
        }
        
        // Fetch current stock price
        StockApiService stockService = StockApiService.getInstance();
        long currentPrice;
        try {
            currentPrice = stockService.getCurrentPrice(ticker);
            if (currentPrice <= 0) {
                ctx.respondE("Failed to fetch stock price for **" + ticker + "**. Please check the ticker symbol and try again.");
                return;
            }
        } catch (IOException e) {
            ctx.respondE("Error fetching stock price: " + e.getMessage());
            return;
        }
        
        // Calculate total proceeds (in cents)
        long totalProceedsCents = currentPrice * quantity;
        
        // Calculate capital gains tax (FIFO method, in cents)
        long capitalGainsTaxCents = profile.calculateCapitalGainsTax(ticker, quantity, currentPrice);
        long netProceedsCents = totalProceedsCents - capitalGainsTaxCents;
        
        // Create transaction (negative quantity for sell)
        StockTransaction transaction = new StockTransaction(
            ticker,
            currentPrice,
            -quantity, // Negative for sell
            System.currentTimeMillis(),
            StockTransaction.TransactionType.SELL
        );
        
        // Update profile - balance is stored in cents
        profile.addStockTransaction(transaction);
        profile.addBalance(netProceedsCents);
        
        // Track tax as spent (in cents)
        if (capitalGainsTaxCents > 0) {
            profile.setTotalSpent(profile.getTotalSpent() + capitalGainsTaxCents);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        
        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            dev.coolbot.bot.utils.EconFeedUtil.sendStockSell(ctx.getGuild().getId(), userId, ticker, quantity, netProceedsCents, capitalGainsTaxCents);
        }
        
        // Build response message
        StringBuilder response = new StringBuilder();
        response.append(String.format("Successfully sold **%d shares** of **%s** at **$%.2f** per share.\n", 
                quantity, ticker, currentPrice / 100.0));
        response.append(String.format("**Gross Proceeds:** $%.2f\n", totalProceedsCents / 100.0));
        
        if (capitalGainsTaxCents > 0) {
            response.append(String.format("**Capital Gains Tax:** $%.2f\n", capitalGainsTaxCents / 100.0));
        }
        
        response.append(String.format("**Net Proceeds:** $%.2f", netProceedsCents / 100.0));
        
        ctx.respondE(response.toString());
    }
    
    @Override
    public String getName() {
        return "stock sell";
    }
    
    @Override
    public String getHelp() {
        return "Sell stocks. Usage: /stock sell ticker:<SYMBOL> quantity:<NUMBER>";
    }
    
    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "ticker", "Stock ticker symbol (e.g., AAPL)", true),
            new OptionData(OptionType.INTEGER, "quantity", "Number of shares to sell", true)
                .setMinValue(1)
        );
    }
}

