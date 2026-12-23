package dev.coolbot.bot.services.games;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.RouletteUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.RouletteGame;
import dev.coolbot.bot.utils.EconFeedUtil;

import java.util.UUID;

/**
 * Service class for roulette game logic.
 */
public class RouletteService {
    
    // Bet amounts in cents: $100 = 10000 cents
    private static final long DEFAULT_BET_AMOUNT = 10000; // $100.00
    
    /**
     * Start a new roulette game.
     */
    public static RouletteGame startGame(String userId, String guildId, String channelId) {
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        RouletteGame game = new RouletteGame(gameID, userId, guildId, channelId);
        RouletteUtils.addRouletteToDB(game);
        return game;
    }
    
    /**
     * Place a bet on the roulette table.
     * 
     * @param gameId Game ID
     * @param betType Bet type (e.g., "red", "black", "number:17", etc.)
     * @param betAmount Bet amount (optional, defaults to DEFAULT_BET_AMOUNT)
     * @return Updated game
     * @throws IllegalArgumentException if game not found, invalid state, or insufficient balance
     */
    public static RouletteGame placeBet(String gameId, String betType, Long betAmount) {
        RouletteGame game = RouletteUtils.findRouletteByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.spun) {
            throw new IllegalArgumentException("Wheel has already been spun.");
        }
        
        long amount = betAmount != null ? betAmount : DEFAULT_BET_AMOUNT;
        
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance
        if (profile.getBalance() < amount) {
            throw new IllegalArgumentException(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to bet.", 
                    profile.getBalance() / 100.0, amount / 100.0));
        }
        
        // Deduct bet
        profile.subtractBalance(amount);
        EconProfileUtils.updateEconProfile(profile);
        
        // Add bet to game (if bet already exists, add to it)
        game.bets.put(betType, game.bets.getOrDefault(betType, 0L) + amount);
        RouletteUtils.addRouletteToDB(game);
        
        return game;
    }
    
    /**
     * Spin the roulette wheel and determine winners.
     * 
     * @param gameId Game ID
     * @return Spin result with payout information
     * @throws IllegalArgumentException if game not found, invalid state, or no bets placed
     */
    public static SpinResult spin(String gameId) {
        RouletteGame game = RouletteUtils.findRouletteByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.spun) {
            throw new IllegalArgumentException("Wheel has already been spun.");
        }
        
        if (game.bets.isEmpty()) {
            throw new IllegalArgumentException("You must place at least one bet before spinning.");
        }
        
        game.spin();
        long totalPayout = game.calculateTotalPayout();
        
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Calculate total bet for feed notification
        long totalBetAmount = game.bets.values().stream().mapToLong(Long::longValue).sum();
        
        if (totalPayout > 0) {
            profile.addBalance(totalPayout);
            // Send feed notification for win (total amount returned, not net win)
            EconFeedUtil.sendGameWin(game.guildID, userId, "Roulette", totalPayout);
        } else {
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Roulette", totalBetAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        game.state = GameState.ENDED;
        RouletteUtils.addRouletteToDB(game);
        
        return new SpinResult(game, totalPayout, totalBetAmount);
    }
    
    /**
     * Get current game state.
     */
    public static RouletteGame getGame(String gameId) {
        return RouletteUtils.findRouletteByID(gameId);
    }
    
    /**
     * Result class for spin operations.
     */
    public static class SpinResult {
        public final RouletteGame game;
        public final long totalPayout;
        public final long totalBet;
        
        public SpinResult(RouletteGame game, long totalPayout, long totalBet) {
            this.game = game;
            this.totalPayout = totalPayout;
            this.totalBet = totalBet;
        }
    }
}

