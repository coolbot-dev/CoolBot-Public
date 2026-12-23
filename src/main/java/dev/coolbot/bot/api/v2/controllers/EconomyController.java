package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.StockTransaction;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.games.*;
import dev.coolbot.bot.db.objects.games.BlackjackGame;
import dev.coolbot.bot.db.objects.games.SlotsGame;
import dev.coolbot.bot.db.objects.games.CoinflipGame;
import dev.coolbot.bot.db.objects.games.RouletteGame;
import dev.coolbot.bot.db.objects.games.PokerGame;
import dev.coolbot.bot.utils.EconFeedUtil;
import dev.coolbot.bot.utils.StockApiService;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.io.IOException;
import java.util.*;
import java.util.Comparator;
import java.util.stream.Collectors;
import java.util.Random;

public class EconomyController {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = dev.coolbot.bot.utils.GsonUtils.getGson();
    
    private String path(String route) {
        return URL_SLUG + route;
    }
    
    /**
     * Check if economy feature is enabled for a guild
     */
    private boolean isEconomyEnabled(String guildId) {
        GuildManager guildManager = Bot.guildManagers.get(guildId);
        if (guildManager == null) {
            return false;
        }
        return guildManager.getConfig().getFeature(GuildFeatureType.ECONOMY).isEnabled();
    }
    
    /**
     * Resolve user ID from path parameter - converts dashboard ID to Discord ID if needed
     */
    private String resolveUserId(String userIdParam, Request req) {
        Log.format(LogLevel.DEBUG, "[EconomyController] resolveUserId called with param: %s", userIdParam);
        
        String requestingUserId = JwtUtils.extractDiscordUserId(req);
        String dashboardUserId = JwtUtils.extractUserId(req);
        
        Log.format(LogLevel.DEBUG, "[EconomyController] JWT - Dashboard ID: %s, Discord ID: %s", 
            dashboardUserId != null ? dashboardUserId : "null",
            requestingUserId != null ? requestingUserId : "null");
        
        if (requestingUserId == null) {
            Log.format(LogLevel.WARN, "[EconomyController] No Discord user ID from JWT, returning param as-is: %s", userIdParam);
            return userIdParam; // Can't resolve without JWT
        }
        
        // If the param matches the requesting user's dashboard ID or is "self", use their Discord ID
        if (userIdParam.equals(dashboardUserId) || userIdParam.equals("self")) {
            Log.format(LogLevel.DEBUG, "[EconomyController] Param matches dashboard ID or is 'self', using Discord ID: %s", requestingUserId);
            return requestingUserId;
        }
        
        // If it's already a Discord ID (snowflake), return as-is
        try {
            net.dv8tion.jda.internal.utils.Checks.isSnowflake(userIdParam);
            Log.format(LogLevel.DEBUG, "[EconomyController] Param is already a Discord ID (snowflake): %s", userIdParam);
            return userIdParam;
        } catch (Exception e) {
            // Not a snowflake, try to convert from dashboard ID
            String converted = dev.coolbot.bot.api.v1.controllers.ParamValidator.convertUserID(userIdParam);
            if (converted != null && !converted.equals("invalid")) {
                return converted;
            }
        }
        
        return userIdParam; // Return as-is if conversion fails
    }
    
    public EconomyController() {
        // Profile endpoints
        Spark.get(path("/economy/profile/:userid"), this::handleGetProfile);
        Spark.get(path("/economy/portfolio/:userid"), this::handleGetPortfolio);
        
        // Stock endpoints
        Spark.get(path("/economy/stock/quote/:ticker"), this::handleGetStockQuote);
        Spark.post(path("/economy/stock/buy"), this::handleBuyStock);
        Spark.post(path("/economy/stock/sell"), this::handleSellStock);
        
        // Game endpoints
        Spark.post(path("/economy/games/blackjack"), this::handleStartBlackjack);
        Spark.post(path("/economy/games/slots"), this::handleStartSlots);
        Spark.post(path("/economy/games/coinflip"), this::handleStartCoinflip);
        Spark.post(path("/economy/games/roulette"), this::handleStartRoulette);
        Spark.post(path("/economy/games/poker"), this::handleStartPoker);
        Spark.post(path("/economy/games/:gameId/action"), this::handleGameAction);
        Spark.get(path("/economy/games/:gameId/state"), this::handleGetGameState);
        
        // Economy actions
        Spark.post(path("/economy/daily"), this::handleDaily);
        Spark.post(path("/economy/loan"), this::handleLoan);
        Spark.post(path("/economy/repay"), this::handleRepay);
        Spark.post(path("/economy/pay"), this::handlePay);
        
        // Leaderboard
        Spark.get(path("/economy/leaderboard/:guildid"), this::handleGetLeaderboard);
        
        // Transaction history
        Spark.get(path("/economy/transactions/:userid"), this::handleGetTransactions);
        
        // Statistics
        Spark.get(path("/economy/stats/:userid"), this::handleGetStats);
        
        // Default feed server
        Spark.post(path("/economy/default-feed-server"), this::handleSetDefaultFeedServer);
    }
    
    // Profile endpoints
    
    private Object handleGetProfile(Request req, Response res) {
        res.type("application/json");
        
        String userIdParam = req.params(":userid");
        Log.format(LogLevel.INFO, "[EconomyController] GET /economy/profile/:userid - param: %s", userIdParam);
        
        String userId = resolveUserId(userIdParam, req);
        String requestingUserId = JwtUtils.extractDiscordUserId(req);
        
        Log.format(LogLevel.INFO, "[EconomyController] Resolved userId: %s, requestingUserId: %s", userId, requestingUserId);
        
        // Users can only view their own profile
        if (!userId.equals(requestingUserId)) {
            Log.format(LogLevel.WARN, "[EconomyController] Access denied - userId (%s) != requestingUserId (%s)", userId, requestingUserId);
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You can only view your own economy profile", null, req.pathInfo(), req);
        }
        
        try {
            Log.format(LogLevel.DEBUG, "[EconomyController] Looking up EconProfile for userId: %s", userId);
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            
            if (profile == null) {
                Log.format(LogLevel.WARN, "[EconomyController] No EconProfile found for userId: %s", userId);
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Economy profile not found for user", null, req.pathInfo(), req);
            }
            
            Log.format(LogLevel.DEBUG, "[EconomyController] Found profile, calculating interest and updating");
            profile.calculateInterest();
            EconProfileUtils.updateEconProfile(profile);
            
            // Calculate portfolio value for net worth
            Map<String, Integer> holdings = profile.getStockHoldings();
            StockApiService stockService = StockApiService.getInstance();
            double totalPortfolioValue = 0.0;
            
            for (Map.Entry<String, Integer> entry : holdings.entrySet()) {
                String ticker = entry.getKey();
                int quantity = entry.getValue();
                
                try {
                    long currentPrice = stockService.getCurrentPrice(ticker);
                    double currentValue = (currentPrice * quantity) / 100.0; // Convert cents to dollars
                    totalPortfolioValue += currentValue;
                } catch (IOException e) {
                    // Skip stocks that can't be fetched
                    Log.format(LogLevel.DEBUG, "[EconomyController] Failed to fetch price for %s in profile: %s", ticker, e.getMessage());
                }
            }
            
            Map<String, Object> data = new HashMap<>();
            // Convert cents to dollars for API response
            data.put("balance", profile.getBalance() / 100.0);
            data.put("totalEarned", profile.getTotalEarned() / 100.0);
            data.put("totalSpent", profile.getTotalSpent() / 100.0);
            data.put("loanAmount", profile.getLoanAmount() / 100.0);
            data.put("loanInterest", profile.getLoanInterest() / 100.0);
            data.put("hasLoan", profile.hasLoan());
            // Include portfolio value in net worth calculation (convert dollars to cents for the method)
            long portfolioValueCents = Math.round(totalPortfolioValue * 100);
            data.put("netWorth", (profile.getNetWorthWithPortfolio(portfolioValueCents)) / 100.0);
            data.put("defaultFeedServer", profile.getDefaultFeedServer());
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve profile: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleGetPortfolio(Request req, Response res) {
        res.type("application/json");
        
        String userIdParam = req.params(":userid");
        String userId = resolveUserId(userIdParam, req);
        String requestingUserId = JwtUtils.extractDiscordUserId(req);
        
        if (!userId.equals(requestingUserId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You can only view your own portfolio", null, req.pathInfo(), req);
        }
        
        try {
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            Map<String, Integer> holdings = profile.getStockHoldings();
            StockApiService stockService = StockApiService.getInstance();
            
            List<Map<String, Object>> portfolio = new ArrayList<>();
            double totalPortfolioValue = 0.0;
            double totalCostBasis = 0.0;
            
            for (Map.Entry<String, Integer> entry : holdings.entrySet()) {
                String ticker = entry.getKey();
                int quantity = entry.getValue();
                
                try {
                    long currentPrice = stockService.getCurrentPrice(ticker);
                    double currentValue = (currentPrice * quantity) / 100.0; // Convert cents to dollars with decimals
                    long avgBuyPrice = profile.getAverageBuyPrice(ticker);
                    double costBasis = (avgBuyPrice * quantity) / 100.0; // Convert cents to dollars with decimals
                    double gainLoss = currentValue - costBasis;
                    
                    Map<String, Object> holding = new HashMap<>();
                    holding.put("ticker", ticker);
                    holding.put("quantity", quantity);
                    holding.put("currentPrice", currentPrice / 100.0);
                    holding.put("currentValue", currentValue);
                    holding.put("averageBuyPrice", avgBuyPrice / 100.0);
                    holding.put("costBasis", costBasis);
                    holding.put("gainLoss", gainLoss);
                    holding.put("gainLossPercent", costBasis > 0 ? (gainLoss * 100.0 / costBasis) : 0.0);
                    
                    portfolio.add(holding);
                    totalPortfolioValue += currentValue;
                    totalCostBasis += costBasis;
                } catch (IOException e) {
                    // Skip stocks that can't be fetched
                    Log.format(LogLevel.DEBUG, "[EconomyController] Failed to fetch price for %s: %s", ticker, e.getMessage());
                }
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("holdings", portfolio);
            data.put("totalValue", totalPortfolioValue);
            data.put("totalCostBasis", totalCostBasis);
            data.put("totalGainLoss", totalPortfolioValue - totalCostBasis);
            data.put("netWorth", profile.getNetWorthWithPortfolio((long) totalPortfolioValue));
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve portfolio: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Stock endpoints
    
    private Object handleGetStockQuote(Request req, Response res) {
        res.type("application/json");
        
        String ticker = req.params(":ticker").toUpperCase().trim();
        
        try {
            StockApiService stockService = StockApiService.getInstance();
            StockApiService.QuoteData quote = stockService.getQuote(ticker);
            
            if (quote == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Stock quote not found for ticker: " + ticker, null, req.pathInfo(), req);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("ticker", ticker);
            data.put("currentPrice", quote.currentPrice / 100.0);
            data.put("change", quote.change);
            data.put("percentChange", quote.percentChange);
            data.put("high", quote.high);
            data.put("low", quote.low);
            data.put("open", quote.open);
            data.put("previousClose", quote.previousClose);
            data.put("timestamp", quote.timestamp);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to fetch stock quote: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleBuyStock(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String ticker = body.get("ticker").getAsString().toUpperCase().trim();
            int quantity = body.get("quantity").getAsInt();
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            // Validate inputs
            if (ticker.isEmpty() || ticker.length() > 10) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Invalid ticker symbol", null, req.pathInfo(), req);
            }
            
            if (quantity <= 0 || quantity > 10000) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Quantity must be between 1 and 10,000", null, req.pathInfo(), req);
            }
            
            // Use existing BuyCommand logic
            // For now, we'll replicate the logic here
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            StockApiService stockService = StockApiService.getInstance();
            long currentPrice = stockService.getCurrentPrice(ticker);
            if (currentPrice <= 0) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Failed to fetch stock price for " + ticker, null, req.pathInfo(), req);
            }
            
            long totalCostCents = currentPrice * quantity;
            
            // Debug logging
            Log.format(LogLevel.DEBUG, "[EconomyController] Buy stock - ticker: %s, quantity: %d, currentPrice (cents): %d, currentPrice (dollars): %.2f, totalCostCents: %d, totalCostDollars: %.2f, balance (cents): %d, balance (dollars): %.2f", 
                ticker, quantity, currentPrice, currentPrice / 100.0, totalCostCents, totalCostCents / 100.0, profile.getBalance(), profile.getBalance() / 100.0);
            
            // Balance is stored in cents, so compare directly
            if (!profile.hasBalance(totalCostCents)) {
                res.status(400);
                return ApiResponse.error("INSUFFICIENT_BALANCE", 
                    String.format("Insufficient balance. You need $%.2f but only have $%.2f", 
                        totalCostCents / 100.0, profile.getBalance() / 100.0), null, req.pathInfo(), req);
            }
            
            StockTransaction transaction = new StockTransaction(
                ticker, currentPrice, quantity, System.currentTimeMillis(),
                StockTransaction.TransactionType.BUY
            );
            
            profile.addStockTransaction(transaction);
            profile.subtractBalance(totalCostCents);
            EconProfileUtils.updateEconProfile(profile);
            
            // Send feed notification if guildId provided
            if (guildId != null && isEconomyEnabled(guildId)) {
                EconFeedUtil.sendStockBuy(guildId, userId, ticker, quantity, totalCostCents);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("ticker", ticker);
            data.put("quantity", quantity);
            data.put("price", currentPrice / 100.0);
            data.put("totalCost", totalCostCents / 100.0);
            data.put("newBalance", profile.getBalance() / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to buy stock: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleSellStock(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String ticker = body.get("ticker").getAsString().toUpperCase().trim();
            int quantity = body.get("quantity").getAsInt();
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            if (ticker.isEmpty() || ticker.length() > 10) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Invalid ticker symbol", null, req.pathInfo(), req);
            }
            
            if (quantity <= 0) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Quantity must be greater than 0", null, req.pathInfo(), req);
            }
            
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            int sharesOwned = profile.getSharesOwned(ticker);
            if (sharesOwned < quantity) {
                res.status(400);
                return ApiResponse.error("INSUFFICIENT_SHARES", 
                    String.format("Insufficient shares. You own %d shares but tried to sell %d", 
                        sharesOwned, quantity), null, req.pathInfo(), req);
            }
            
            StockApiService stockService = StockApiService.getInstance();
            long currentPrice = stockService.getCurrentPrice(ticker);
            if (currentPrice <= 0) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Failed to fetch stock price for " + ticker, null, req.pathInfo(), req);
            }
            
            long totalProceedsCents = currentPrice * quantity;
            long capitalGainsTaxCents = profile.calculateCapitalGainsTax(ticker, quantity, currentPrice);
            long netProceedsCents = totalProceedsCents - capitalGainsTaxCents;
            
            StockTransaction transaction = new StockTransaction(
                ticker, currentPrice, -quantity, System.currentTimeMillis(),
                StockTransaction.TransactionType.SELL
            );
            
            profile.addStockTransaction(transaction);
            profile.addBalance(netProceedsCents);
            
            if (capitalGainsTaxCents > 0) {
                profile.setTotalSpent(profile.getTotalSpent() + capitalGainsTaxCents);
            }
            
            EconProfileUtils.updateEconProfile(profile);
            
            if (guildId != null && isEconomyEnabled(guildId)) {
                EconFeedUtil.sendStockSell(guildId, userId, ticker, quantity, netProceedsCents, capitalGainsTaxCents);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("ticker", ticker);
            data.put("quantity", quantity);
            data.put("price", currentPrice / 100.0);
            data.put("totalProceeds", totalProceedsCents / 100.0);
            data.put("tax", capitalGainsTaxCents / 100.0);
            data.put("netProceeds", netProceedsCents / 100.0);
            data.put("newBalance", profile.getBalance() / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to sell stock: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Game endpoints
    
    private Object handleStartBlackjack(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            // Bet comes in as dollars, convert to cents
            double betDollars = body.get("bet").getAsDouble();
            long betCents = Math.round(betDollars * 100);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            String channelId = body.has("channelId") ? body.get("channelId").getAsString() : null;
            
            if (guildId == null || channelId == null) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "guildId and channelId are required", null, req.pathInfo(), req);
            }
            
            if (!isEconomyEnabled(guildId)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
            }
            
            BlackjackService.GameStartResult result = BlackjackService.startGame(userId, betCents, guildId, channelId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("gameId", result.game.gameID);
            data.put("bet", betCents / 100.0);
            data.put("playerHand", result.game.playerHand.stream()
                .map(card -> card.toString()).collect(Collectors.toList()));
            data.put("playerValue", result.game.calculateHandValue(result.game.playerHand));
            data.put("dealerHand", GameDisplayUtil.formatDealerHand(result.game));
            data.put("ended", result.endedImmediately);
            if (result.endedImmediately) {
                data.put("result", result.game.result.toString());
            }
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("BAD_REQUEST", e.getMessage(), null, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to start game: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleStartSlots(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            // Bet comes in as dollars, convert to cents
            double betDollars = body.get("bet").getAsDouble();
            long betCents = Math.round(betDollars * 100);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            String channelId = body.has("channelId") ? body.get("channelId").getAsString() : null;
            
            if (guildId == null || channelId == null) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "guildId and channelId are required", null, req.pathInfo(), req);
            }
            
            if (!isEconomyEnabled(guildId)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
            }
            
            SlotsGame game = SlotsService.startGame(userId, betCents, guildId, channelId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("gameId", game.gameID);
            data.put("bet", betCents / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("BAD_REQUEST", e.getMessage(), null, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to start game: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleStartCoinflip(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            // Bet comes in as dollars, convert to cents
            double betDollars = body.get("bet").getAsDouble();
            long betCents = Math.round(betDollars * 100);
            String choice = body.get("choice").getAsString().toUpperCase();
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            String channelId = body.has("channelId") ? body.get("channelId").getAsString() : null;
            
            if (guildId == null || channelId == null) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "guildId and channelId are required", null, req.pathInfo(), req);
            }
            
            if (!isEconomyEnabled(guildId)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
            }
            
            CoinflipGame game = CoinflipService.startGame(userId, betCents, choice, guildId, channelId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("gameId", game.gameID);
            data.put("bet", betCents / 100.0);
            data.put("choice", choice);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("BAD_REQUEST", e.getMessage(), null, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to start game: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleStartRoulette(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            String channelId = body.has("channelId") ? body.get("channelId").getAsString() : null;
            
            if (guildId == null || channelId == null) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "guildId and channelId are required", null, req.pathInfo(), req);
            }
            
            if (!isEconomyEnabled(guildId)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
            }
            
            RouletteGame game = RouletteService.startGame(userId, guildId, channelId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("gameId", game.gameID);
            data.put("bets", game.bets);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to start game: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleStartPoker(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            // Bet comes in as dollars, convert to cents
            double betDollars = body.get("bet").getAsDouble();
            long betCents = Math.round(betDollars * 100);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            String channelId = body.has("channelId") ? body.get("channelId").getAsString() : null;
            
            if (guildId == null || channelId == null) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "guildId and channelId are required", null, req.pathInfo(), req);
            }
            
            if (!isEconomyEnabled(guildId)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
            }
            
            PokerService.GameStartResult result = PokerService.startGame(userId, betCents, guildId, channelId);
            
            Map<String, Object> data = new HashMap<>();
            data.put("gameId", result.game.gameID);
            data.put("bet", betCents / 100.0);
            data.put("pot", result.game.pot);
            data.put("playerHand", result.game.playerHand.stream()
                .map(card -> Map.of("rank", card.rank.toString(), "suit", card.suit.toString(), "display", card.toString()))
                .collect(Collectors.toList()));
            data.put("phase", result.game.phase.toString());
            data.put("communityCards", result.game.communityCards.stream()
                .map(card -> Map.of("rank", card.rank.toString(), "suit", card.suit.toString(), "display", card.toString()))
                .collect(Collectors.toList()));
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("BAD_REQUEST", e.getMessage(), null, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to start poker game: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleGameAction(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        String gameId = req.params(":gameId");
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String action = body.get("action").getAsString();
            String gameType = body.has("gameType") ? body.get("gameType").getAsString() : null;
            
            Map<String, Object> data = new HashMap<>();
            
            switch (action.toLowerCase()) {
                case "hit":
                    if (!"blackjack".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Hit action only available for blackjack", null, req.pathInfo(), req);
                    }
                    BlackjackGame bjGame = BlackjackService.hit(gameId);
                    data.put("gameId", bjGame.gameID);
                    data.put("playerHand", bjGame.playerHand.stream()
                        .map(card -> card.toString()).collect(Collectors.toList()));
                    data.put("playerValue", bjGame.calculateHandValue(bjGame.playerHand));
                    data.put("dealerHand", GameDisplayUtil.formatDealerHand(bjGame));
                    data.put("bust", bjGame.isBust(bjGame.playerHand));
                    if (bjGame.isBust(bjGame.playerHand)) {
                        data.put("ended", true);
                        data.put("result", "LOSE");
                    }
                    break;
                    
                case "stand":
                    if (!"blackjack".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Stand action only available for blackjack", null, req.pathInfo(), req);
                    }
                    BlackjackService.GameResult standResult = BlackjackService.stand(gameId);
                    data.put("gameId", standResult.game.gameID);
                    data.put("playerHand", standResult.game.playerHand.stream()
                        .map(card -> card.toString()).collect(Collectors.toList()));
                    data.put("playerValue", standResult.game.calculateHandValue(standResult.game.playerHand));
                    data.put("dealerHand", GameDisplayUtil.formatDealerHand(standResult.game));
                    data.put("dealerValue", standResult.game.calculateHandValue(standResult.game.dealerHand));
                    data.put("result", standResult.game.result.toString());
                    data.put("payout", standResult.payout);
                    data.put("ended", true);
                    break;
                    
                case "double":
                    if (!"blackjack".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Double action only available for blackjack", null, req.pathInfo(), req);
                    }
                    BlackjackService.GameResult doubleResult = BlackjackService.doubleDown(gameId);
                    data.put("gameId", doubleResult.game.gameID);
                    data.put("playerHand", doubleResult.game.playerHand.stream()
                        .map(card -> card.toString()).collect(Collectors.toList()));
                    data.put("playerValue", doubleResult.game.calculateHandValue(doubleResult.game.playerHand));
                    data.put("dealerHand", GameDisplayUtil.formatDealerHand(doubleResult.game));
                    data.put("dealerValue", doubleResult.game.calculateHandValue(doubleResult.game.dealerHand));
                    data.put("result", doubleResult.game.result.toString());
                    data.put("payout", doubleResult.payout);
                    data.put("ended", true);
                    break;
                    
                case "spin":
                    if ("slots".equals(gameType)) {
                        SlotsService.SpinResult spinResult = SlotsService.spin(gameId);
                        data.put("gameId", spinResult.game.gameID);
                        data.put("reels", spinResult.game.reels.stream()
                            .map(symbol -> spinResult.game.getSymbolEmoji(symbol))
                            .collect(Collectors.toList()));
                        data.put("result", spinResult.game.lastResult.toString());
                        data.put("payout", spinResult.payout);
                    } else if ("roulette".equals(gameType)) {
                        RouletteService.SpinResult rouletteResult = RouletteService.spin(gameId);
                        data.put("gameId", rouletteResult.game.gameID);
                        data.put("winningNumber", rouletteResult.game.winningNumber);
                        data.put("winningColor", rouletteResult.game.winningColor);
                        data.put("totalPayout", rouletteResult.totalPayout);
                        data.put("totalBet", rouletteResult.totalBet);
                        data.put("ended", true);
                    } else {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Invalid game type for spin action", null, req.pathInfo(), req);
                    }
                    break;
                    
                case "flip":
                    if (!"coinflip".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Flip action only available for coinflip", null, req.pathInfo(), req);
                    }
                    CoinflipService.FlipResult flipResult = CoinflipService.flip(gameId);
                    data.put("gameId", flipResult.game.gameID);
                    data.put("result", flipResult.game.result);
                    data.put("won", flipResult.won);
                    data.put("payout", flipResult.payout);
                    data.put("ended", true);
                    break;
                    
                case "bet":
                    if (!"roulette".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Bet action only available for roulette", null, req.pathInfo(), req);
                    }
                    String betType = body.get("betType").getAsString();
                    Long betAmount = body.has("betAmount") ? body.get("betAmount").getAsLong() : null;
                    RouletteGame rouletteGame = RouletteService.placeBet(gameId, betType, betAmount);
                    data.put("gameId", rouletteGame.gameID);
                    data.put("bets", rouletteGame.bets);
                    break;
                    
                case "check":
                case "call":
                    if (!"poker".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Check/Call action only available for poker", null, req.pathInfo(), req);
                    }
                    PokerGame checkGame = PokerService.check(gameId);
                    data.put("gameId", checkGame.gameID);
                    data.put("phase", checkGame.phase.toString());
                    data.put("communityCards", checkGame.communityCards.stream()
                        .map(card -> Map.of("rank", card.rank.toString(), "suit", card.suit.toString(), "display", card.toString()))
                        .collect(Collectors.toList()));
                    data.put("pot", checkGame.pot);
                    data.put("ended", checkGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED);
                    if (checkGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED) {
                        data.put("result", checkGame.result != null ? checkGame.result.toString() : null);
                    }
                    break;
                    
                case "raise":
                    if (!"poker".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Raise action only available for poker", null, req.pathInfo(), req);
                    }
                    long raiseAmount = body.has("amount") ? body.get("amount").getAsLong() : 0;
                    if (raiseAmount <= 0) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Raise amount must be greater than 0", null, req.pathInfo(), req);
                    }
                    PokerGame raiseGame = PokerService.raise(gameId, raiseAmount);
                    data.put("gameId", raiseGame.gameID);
                    data.put("phase", raiseGame.phase.toString());
                    data.put("communityCards", raiseGame.communityCards.stream()
                        .map(card -> Map.of("rank", card.rank.toString(), "suit", card.suit.toString(), "display", card.toString()))
                        .collect(Collectors.toList()));
                    data.put("pot", raiseGame.pot);
                    data.put("ended", raiseGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED);
                    if (raiseGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED) {
                        data.put("result", raiseGame.result != null ? raiseGame.result.toString() : null);
                    }
                    break;
                    
                case "fold":
                    if (!"poker".equals(gameType)) {
                        res.status(400);
                        return ApiResponse.error("BAD_REQUEST", "Fold action only available for poker", null, req.pathInfo(), req);
                    }
                    PokerGame foldGame = PokerService.fold(gameId);
                    data.put("gameId", foldGame.gameID);
                    data.put("result", foldGame.result != null ? foldGame.result.toString() : null);
                    data.put("ended", true);
                    break;
                    
                default:
                    res.status(400);
                    return ApiResponse.error("BAD_REQUEST", "Unknown action: " + action, null, req.pathInfo(), req);
            }
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (IllegalArgumentException e) {
            res.status(400);
            return ApiResponse.error("BAD_REQUEST", e.getMessage(), null, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to perform game action: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleGetGameState(Request req, Response res) {
        res.type("application/json");
        
        String gameId = req.params(":gameId");
        String gameType = req.queryParams("gameType");
        
        if (gameType == null) {
            res.status(400);
            return ApiResponse.error("BAD_REQUEST", "gameType query parameter is required", null, req.pathInfo(), req);
        }
        
        try {
            Map<String, Object> data = new HashMap<>();
            
            switch (gameType.toLowerCase()) {
                case "blackjack":
                    BlackjackGame bjGame = BlackjackService.getGame(gameId);
                    if (bjGame == null) {
                        res.status(404);
                        return ApiResponse.error("NOT_FOUND", "Game not found", null, req.pathInfo(), req);
                    }
                    data.put("gameId", bjGame.gameID);
                    data.put("bet", bjGame.betAmount / 100.0); // Convert cents to dollars
                    data.put("playerHand", bjGame.playerHand.stream()
                        .map(card -> card.toString()).collect(Collectors.toList()));
                    data.put("playerValue", bjGame.calculateHandValue(bjGame.playerHand));
                    data.put("dealerHand", GameDisplayUtil.formatDealerHand(bjGame));
                    data.put("playerStand", bjGame.playerStand);
                    data.put("doubled", bjGame.doubled);
                    data.put("ended", bjGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED);
                    if (bjGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED && bjGame.result != null) {
                        data.put("result", bjGame.result.toString());
                    }
                    break;
                    
                case "slots":
                    SlotsGame slotsGame = SlotsService.getGame(gameId);
                    if (slotsGame == null) {
                        res.status(404);
                        return ApiResponse.error("NOT_FOUND", "Game not found", null, req.pathInfo(), req);
                    }
                    data.put("gameId", slotsGame.gameID);
                    data.put("bet", slotsGame.betAmount / 100.0); // Convert cents to dollars
                    if (!slotsGame.reels.isEmpty()) {
                        data.put("reels", slotsGame.reels.stream()
                            .map(symbol -> slotsGame.getSymbolEmoji(symbol))
                            .collect(Collectors.toList()));
                    }
                    break;
                    
                case "coinflip":
                    CoinflipGame coinflipGame = CoinflipService.getGame(gameId);
                    if (coinflipGame == null) {
                        res.status(404);
                        return ApiResponse.error("NOT_FOUND", "Game not found", null, req.pathInfo(), req);
                    }
                    data.put("gameId", coinflipGame.gameID);
                    data.put("bet", coinflipGame.betAmount / 100.0); // Convert cents to dollars
                    data.put("choice", coinflipGame.playerChoice);
                    data.put("flipped", coinflipGame.flipped);
                    if (coinflipGame.flipped) {
                        data.put("result", coinflipGame.result);
                        data.put("won", coinflipGame.isWin());
                    }
                    break;
                    
                case "roulette":
                    RouletteGame rouletteGame = RouletteService.getGame(gameId);
                    if (rouletteGame == null) {
                        res.status(404);
                        return ApiResponse.error("NOT_FOUND", "Game not found", null, req.pathInfo(), req);
                    }
                    data.put("gameId", rouletteGame.gameID);
                    data.put("bets", rouletteGame.bets);
                    data.put("spun", rouletteGame.spun);
                    if (rouletteGame.spun) {
                        data.put("winningNumber", rouletteGame.winningNumber);
                        data.put("winningColor", rouletteGame.winningColor);
                    }
                    break;
                    
                case "poker":
                    PokerGame pokerGame = PokerService.getGame(gameId);
                    if (pokerGame == null) {
                        res.status(404);
                        return ApiResponse.error("NOT_FOUND", "Game not found", null, req.pathInfo(), req);
                    }
                    data.put("gameId", pokerGame.gameID);
                    data.put("bet", pokerGame.betAmount / 100.0); // Convert cents to dollars
                    data.put("pot", pokerGame.pot / 100.0); // Convert cents to dollars
                    data.put("phase", pokerGame.phase.toString());
                    data.put("playerHand", pokerGame.playerHand.stream()
                        .map(card -> Map.of("rank", card.rank.toString(), "suit", card.suit.toString(), "display", card.toString()))
                        .collect(Collectors.toList()));
                    data.put("communityCards", pokerGame.communityCards.stream()
                        .map(card -> Map.of("rank", card.rank.toString(), "suit", card.suit.toString(), "display", card.toString()))
                        .collect(Collectors.toList()));
                    data.put("playerFolded", pokerGame.playerFolded);
                    data.put("ended", pokerGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED);
                    if (pokerGame.state == dev.coolbot.bot.db.objects.games.GameState.ENDED && pokerGame.result != null) {
                        data.put("result", pokerGame.result.toString());
                    }
                    break;
                    
                default:
                    res.status(400);
                    return ApiResponse.error("BAD_REQUEST", "Unknown game type: " + gameType, null, req.pathInfo(), req);
            }
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get game state: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Economy actions
    
    private Object handleDaily(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            
            long currentTime = System.currentTimeMillis();
            long timeSinceLastClaim = currentTime - profile.getLastDailyClaim();
            long DAILY_COOLDOWN = 24 * 60 * 60 * 1000; // 24 hours
            
            if (timeSinceLastClaim < DAILY_COOLDOWN && profile.getLastDailyClaim() != 0) {
                long hoursRemaining = (DAILY_COOLDOWN - timeSinceLastClaim) / (60 * 60 * 1000);
                long minutesRemaining = ((DAILY_COOLDOWN - timeSinceLastClaim) % (60 * 60 * 1000)) / (60 * 1000);
                res.status(400);
                return ApiResponse.error("COOLDOWN", 
                    String.format("You must wait %d hours and %d minutes before claiming your next daily reward.", 
                        hoursRemaining, minutesRemaining), null, req.pathInfo(), req);
            }
            
            // Reward in cents: $100-$500 = 10000-50000 cents
            long rewardCents = (100 + new Random().nextInt(401)) * 100;
            profile.addBalance(rewardCents);
            profile.setLastDailyClaim(currentTime);
            EconProfileUtils.updateEconProfile(profile);
            
            if (guildId != null && isEconomyEnabled(guildId)) {
                EconFeedUtil.sendDailyReward(guildId, userId, rewardCents);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("reward", rewardCents / 100.0);
            data.put("newBalance", profile.getBalance() / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to claim daily: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleLoan(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            // Amount comes in as dollars, convert to cents
            double amountDollars = body.get("amount").getAsDouble();
            long amountCents = Math.round(amountDollars * 100);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            if (amountCents <= 0) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Loan amount must be greater than 0", null, req.pathInfo(), req);
            }
            
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            if (profile.hasLoan()) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "You already have an active loan. Please repay it before taking a new loan.", null, req.pathInfo(), req);
            }
            
            if (!profile.canTakeLoan(amountCents)) {
                long limit = profile.getAvailableLoanLimit();
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", 
                    String.format("Loan amount exceeds your available limit of $%.2f.", limit / 100.0), null, req.pathInfo(), req);
            }
            
            double interestRate;
            if (amountCents < 100000) { // $1000 in cents
                interestRate = 0.05; // 5% daily
            } else if (amountCents < 500000) { // $5000 in cents
                interestRate = 0.07; // 7% daily
            } else {
                interestRate = 0.10; // 10% daily
            }
            
            profile.takeLoan(amountCents, interestRate);
            EconProfileUtils.updateEconProfile(profile);
            
            if (guildId != null && isEconomyEnabled(guildId)) {
                EconFeedUtil.sendLoanTaken(guildId, userId, amountCents, interestRate);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("amount", amountCents / 100.0);
            data.put("interestRate", interestRate);
            data.put("newBalance", profile.getBalance() / 100.0);
            data.put("loanAmount", profile.getLoanAmount() / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to take loan: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handleRepay(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            // Amount comes in as dollars, convert to cents
            double amountDollars = body.get("amount").getAsDouble();
            long amountCents = Math.round(amountDollars * 100);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            if (amountCents <= 0) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Repayment amount must be greater than 0", null, req.pathInfo(), req);
            }
            
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            if (!profile.hasLoan()) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "You don't have an active loan to repay.", null, req.pathInfo(), req);
            }
            
            long totalOwed = profile.getLoanAmount() + profile.getLoanInterest();
            if (profile.getBalance() < amountCents) {
                res.status(400);
                return ApiResponse.error("INSUFFICIENT_BALANCE", 
                    String.format("Insufficient balance. You have $%.2f but need $%.2f to repay.", 
                        profile.getBalance() / 100.0, amountCents / 100.0), null, req.pathInfo(), req);
            }
            
            boolean fullyRepaid = amountCents >= totalOwed;
            
            profile.repayLoan(amountCents);
            EconProfileUtils.updateEconProfile(profile);
            
            if (guildId != null && isEconomyEnabled(guildId)) {
                EconFeedUtil.sendLoanRepaid(guildId, userId, amountCents, fullyRepaid);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("amount", amountCents / 100.0);
            data.put("fullyRepaid", fullyRepaid);
            data.put("newBalance", profile.getBalance() / 100.0);
            data.put("remainingLoan", (profile.getLoanAmount() + profile.getLoanInterest()) / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to repay loan: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    private Object handlePay(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String toUserId = body.get("toUserId").getAsString();
            // Amount comes in as dollars, convert to cents
            double amountDollars = body.get("amount").getAsDouble();
            long amountCents = Math.round(amountDollars * 100);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            if (amountCents <= 0) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "Amount must be greater than 0", null, req.pathInfo(), req);
            }
            
            if (userId.equals(toUserId)) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "You cannot pay yourself.", null, req.pathInfo(), req);
            }
            
            EconProfile senderProfile = EconProfileUtils.findEconProfileByID(userId);
            EconProfile recipientProfile = EconProfileUtils.findEconProfileByID(toUserId);
            
            senderProfile.calculateInterest();
            recipientProfile.calculateInterest();
            
            if (senderProfile.getBalance() < amountCents) {
                res.status(400);
                return ApiResponse.error("INSUFFICIENT_BALANCE", 
                    String.format("Insufficient balance. You have $%.2f but need $%.2f to pay.", 
                        senderProfile.getBalance() / 100.0, amountCents / 100.0), null, req.pathInfo(), req);
            }
            
            senderProfile.subtractBalance(amountCents);
            recipientProfile.addBalance(amountCents);
            
            EconProfileUtils.updateEconProfile(senderProfile);
            EconProfileUtils.updateEconProfile(recipientProfile);
            
            if (guildId != null && isEconomyEnabled(guildId)) {
                EconFeedUtil.sendPayment(guildId, userId, toUserId, amountCents);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("toUserId", toUserId);
            data.put("amount", amountCents / 100.0);
            data.put("newBalance", senderProfile.getBalance() / 100.0);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to process payment: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Leaderboard
    
    private Object handleGetLeaderboard(Request req, Response res) {
        res.type("application/json");
        
        String guildId = req.params(":guildid");
        String type = req.queryParams("type");
        if (type == null) {
            type = "balance";
        }
        
        if (!isEconomyEnabled(guildId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
        }
        
        try {
            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) {
                res.status(404);
                return ApiResponse.error("NOT_FOUND", "Guild not found", null, req.pathInfo(), req);
            }
            
            // Get all economy profiles
            com.mongodb.client.MongoCollection<org.bson.Document> collection = Bot.database.getCollection("econprofiles");
            List<EconProfile> profiles = new ArrayList<>();
            
            for (org.bson.Document doc : collection.find()) {
                EconProfile profile = dev.coolbot.bot.utils.GsonUtils.getGson().fromJson(doc.toJson(), EconProfile.class);
                profile.calculateInterest();
                profiles.add(profile);
            }
            
            // Filter to only include users who are members of this guild
            List<EconProfile> filteredProfiles = new ArrayList<>();
            for (EconProfile profile : profiles) {
                try {
                    Member member = guild.getMemberById(profile.getSnowflakeID());
                    if (member != null) {
                        filteredProfiles.add(profile);
                    }
                } catch (Exception e) {
                    // Skip if member lookup fails
                }
            }
            
            // Sort by requested type
            List<EconProfile> sorted;
            String title;
            
            switch (type.toLowerCase()) {
                case "networth":
                    sorted = filteredProfiles.stream()
                        .sorted(Comparator.comparingLong(EconProfile::getNetWorth).reversed())
                        .limit(10)
                        .collect(Collectors.toList());
                    title = "Net Worth Leaderboard";
                    break;
                case "earned":
                    sorted = filteredProfiles.stream()
                        .sorted(Comparator.comparingLong(EconProfile::getTotalEarned).reversed())
                        .limit(10)
                        .collect(Collectors.toList());
                    title = "Lifetime Earnings Leaderboard";
                    break;
                case "spent":
                    sorted = filteredProfiles.stream()
                        .sorted(Comparator.comparingLong(EconProfile::getTotalSpent).reversed())
                        .limit(10)
                        .collect(Collectors.toList());
                    title = "Lifetime Spending Leaderboard";
                    break;
                default: // balance
                    sorted = filteredProfiles.stream()
                        .sorted(Comparator.comparingLong(EconProfile::getBalance).reversed())
                        .limit(10)
                        .collect(Collectors.toList());
                    title = "Balance Leaderboard";
                    break;
            }
            
            List<Map<String, Object>> leaderboard = new ArrayList<>();
            for (int i = 0; i < sorted.size(); i++) {
                EconProfile profile = sorted.get(i);
                long value;
                
                switch (type.toLowerCase()) {
                    case "networth":
                        value = profile.getNetWorth();
                        break;
                    case "earned":
                        value = profile.getTotalEarned();
                        break;
                    case "spent":
                        value = profile.getTotalSpent();
                        break;
                    default:
                        value = profile.getBalance();
                        break;
                }
                
                Map<String, Object> entry = new HashMap<>();
                entry.put("rank", i + 1);
                entry.put("userId", profile.getSnowflakeID());
                entry.put("value", value);
                leaderboard.add(entry);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("title", title);
            data.put("type", type);
            data.put("leaderboard", leaderboard);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to get leaderboard: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Transaction history
    
    private Object handleGetTransactions(Request req, Response res) {
        res.type("application/json");
        
        String userIdParam = req.params(":userid");
        String userId = resolveUserId(userIdParam, req);
        String requestingUserId = JwtUtils.extractDiscordUserId(req);
        
        if (!userId.equals(requestingUserId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You can only view your own transaction history", null, req.pathInfo(), req);
        }
        
        try {
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            List<StockTransaction> transactions = profile.getStockTransactions();
            if (transactions == null) {
                transactions = new ArrayList<>();
            }
            
            // Sort by date descending (most recent first)
            transactions.sort((a, b) -> Long.compare(b.getTransactionDate(), a.getTransactionDate()));
            
            // Limit to last 100 transactions
            if (transactions.size() > 100) {
                transactions = transactions.subList(0, 100);
            }
            
            List<Map<String, Object>> transactionList = new ArrayList<>();
            for (StockTransaction transaction : transactions) {
                Map<String, Object> tx = new HashMap<>();
                tx.put("ticker", transaction.getTicker());
                tx.put("type", transaction.getTransactionType().toString());
                tx.put("quantity", Math.abs(transaction.getQuantity()));
                tx.put("price", transaction.getSharePrice() / 100.0);
                tx.put("totalValue", transaction.getTotalValue() / 100.0);
                tx.put("date", transaction.getTransactionDate());
                transactionList.add(tx);
            }
            
            Map<String, Object> data = new HashMap<>();
            data.put("transactions", transactionList);
            data.put("total", transactionList.size());
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve transactions: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Statistics
    
    private Object handleGetStats(Request req, Response res) {
        res.type("application/json");
        
        String userIdParam = req.params(":userid");
        String userId = resolveUserId(userIdParam, req);
        String requestingUserId = JwtUtils.extractDiscordUserId(req);
        
        if (!userId.equals(requestingUserId)) {
            res.status(403);
            return ApiResponse.error("FORBIDDEN", "You can only view your own statistics", null, req.pathInfo(), req);
        }
        
        try {
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            
            // Calculate portfolio stats
            Map<String, Integer> holdings = profile.getStockHoldings();
            StockApiService stockService = StockApiService.getInstance();
            
            double totalPortfolioValue = 0.0;
            double totalCostBasis = 0.0;
            int totalShares = 0;
            int uniqueStocks = holdings.size();
            
            for (Map.Entry<String, Integer> entry : holdings.entrySet()) {
                String ticker = entry.getKey();
                int quantity = entry.getValue();
                
                try {
                    long currentPrice = stockService.getCurrentPrice(ticker);
                    double currentValue = (currentPrice * quantity) / 100.0; // Convert cents to dollars with decimals
                    long avgBuyPrice = profile.getAverageBuyPrice(ticker);
                    double costBasis = (avgBuyPrice * quantity) / 100.0; // Convert cents to dollars with decimals
                    
                    totalPortfolioValue += currentValue;
                    totalCostBasis += costBasis;
                    totalShares += quantity;
                } catch (Exception e) {
                    // Skip if price fetch fails
                    Log.format(LogLevel.DEBUG, "[EconomyController] Failed to fetch price for %s in stats: %s", ticker, e.getMessage());
                }
            }
            
            double totalGainLoss = totalPortfolioValue - totalCostBasis;
            double totalGainLossPercent = totalCostBasis > 0 ? (totalGainLoss * 100.0 / totalCostBasis) : 0.0;
            
            Map<String, Object> data = new HashMap<>();
            data.put("balance", profile.getBalance() / 100.0);
            data.put("netWorth", (profile.getNetWorthWithPortfolio((long) totalPortfolioValue)) / 100.0);
            data.put("totalEarned", profile.getTotalEarned() / 100.0);
            data.put("totalSpent", profile.getTotalSpent() / 100.0);
            data.put("portfolioValue", totalPortfolioValue);
            data.put("portfolioCostBasis", totalCostBasis);
            data.put("portfolioGainLoss", totalGainLoss);
            data.put("portfolioGainLossPercent", totalGainLossPercent);
            data.put("totalShares", totalShares);
            data.put("uniqueStocks", uniqueStocks);
            data.put("hasLoan", profile.hasLoan());
            data.put("loanAmount", profile.getLoanAmount() / 100.0);
            data.put("loanInterest", profile.getLoanInterest() / 100.0);
            data.put("loanCount", profile.getLoanCount());
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve statistics: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
    
    // Default feed server
    
    private Object handleSetDefaultFeedServer(Request req, Response res) {
        res.type("application/json");
        
        String userId = JwtUtils.extractDiscordUserId(req);
        if (userId == null) {
            res.status(401);
            return ApiResponse.error("UNAUTHORIZED", "Authentication required", null, req.pathInfo(), req);
        }
        
        try {
            JsonObject body = gson.fromJson(req.body(), JsonObject.class);
            String guildId = body.has("guildId") ? body.get("guildId").getAsString() : null;
            
            if (guildId == null || guildId.isEmpty()) {
                res.status(400);
                return ApiResponse.error("BAD_REQUEST", "guildId is required", null, req.pathInfo(), req);
            }
            
            // Verify economy is enabled for this guild
            if (!isEconomyEnabled(guildId)) {
                res.status(403);
                return ApiResponse.error("FORBIDDEN", "Economy feature is not enabled in this server", null, req.pathInfo(), req);
            }
            
            EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
            profile.calculateInterest();
            profile.setDefaultFeedServer(guildId);
            EconProfileUtils.updateEconProfile(profile);
            
            Map<String, Object> data = new HashMap<>();
            data.put("defaultFeedServer", guildId);
            
            return ApiResponse.success(data, req.pathInfo(), req);
        } catch (Exception e) {
            res.status(500);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to set default feed server: " + e.getMessage(), null, req.pathInfo(), req);
        }
    }
}

