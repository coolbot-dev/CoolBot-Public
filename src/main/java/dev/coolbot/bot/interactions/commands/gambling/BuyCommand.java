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

public class BuyCommand extends CommandBase {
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
        
        if (quantity > 10000) {
            ctx.respondE("Maximum purchase quantity is 10,000 shares per transaction.");
            return;
        }
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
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
        
        // Calculate total cost (in cents)
        long totalCostCents = currentPrice * quantity;
        
        // Balance is stored in cents, so compare directly
        if (!profile.hasBalance(totalCostCents)) {
            ctx.respondE(String.format("Insufficient balance. You need **$%.2f** to buy %d shares of **%s** at **$%.2f** per share, but you only have **$%.2f**.",
                    totalCostCents / 100.0, quantity, ticker, currentPrice / 100.0, profile.getBalance() / 100.0));
            return;
        }
        
        // Create transaction
        StockTransaction transaction = new StockTransaction(
            ticker,
            currentPrice,
            quantity,
            System.currentTimeMillis(),
            StockTransaction.TransactionType.BUY
        );
        
        // Update profile - balance is stored in cents
        profile.addStockTransaction(transaction);
        profile.subtractBalance(totalCostCents);
        
        EconProfileUtils.updateEconProfile(profile);
        
        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            dev.coolbot.bot.utils.EconFeedUtil.sendStockBuy(ctx.getGuild().getId(), userId, ticker, quantity, totalCostCents);
        }
        
        ctx.respondE(String.format("Successfully purchased **%d shares** of **%s** at **$%.2f** per share for a total of **$%.2f**.",
                quantity, ticker, currentPrice / 100.0, totalCostCents / 100.0));
    }
    
    @Override
    public String getName() {
        return "stock buy";
    }
    
    @Override
    public String getHelp() {
        return "Buy stocks. Usage: /stock buy ticker:<SYMBOL> quantity:<NUMBER>";
    }
    
    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.STRING, "ticker", "Stock ticker symbol (e.g., AAPL)", true),
            new OptionData(OptionType.INTEGER, "quantity", "Number of shares to buy", true)
                .setMinValue(1)
                .setMaxValue(10000)
        );
    }
}

