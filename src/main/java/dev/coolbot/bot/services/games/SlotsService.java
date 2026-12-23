package dev.coolbot.bot.services.games;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.SlotsUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.SlotsGame;

import java.util.UUID;

/**
 * Service class for slots game logic.
 */
public class SlotsService {
    
    // Bet amounts in cents: $10 = 1000 cents, $10000 = 1000000 cents
    private static final long MIN_BET = 1000; // $10.00
    private static final long MAX_BET = 1000000; // $10,000.00
    
    /**
     * Start a new slots game.
     */
    public static SlotsGame startGame(String userId, long bet, String guildId, String channelId) {
        // Validate bet
        if (bet < MIN_BET || bet > MAX_BET) {
            throw new IllegalArgumentException(String.format("Bet amount must be between $%.2f and $%.2f.", MIN_BET / 100.0, MAX_BET / 100.0));
        }
        
        // Check balance
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        if (profile.getBalance() < bet) {
            throw new IllegalArgumentException(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to bet.", 
                    profile.getBalance() / 100.0, bet / 100.0));
        }
        
        // Create game (bet is deducted on spin, not on start)
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        SlotsGame game = new SlotsGame(gameID, userId, guildId, channelId, bet);
        SlotsUtils.addSlotsToDB(game);
        
        return game;
    }
    
    /**
     * Spin the slots.
     */
    public static SpinResult spin(String gameId) {
        SlotsGame game = SlotsUtils.findSlotsByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance
        if (profile.getBalance() < game.betAmount) {
            throw new IllegalArgumentException(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to spin.", 
                    profile.getBalance() / 100.0, game.betAmount / 100.0));
        }
        
        // Deduct bet for this spin
        profile.subtractBalance(game.betAmount);
        
        game.spin();
        long payout = game.calculatePayout();
        
        if (payout > 0) {
            profile.addBalance(payout);
            // Send feed notification for win (total amount returned, not net win)
            dev.coolbot.bot.utils.EconFeedUtil.sendGameWin(game.guildID, userId, "Slots", payout);
        } else {
            dev.coolbot.bot.utils.EconFeedUtil.sendGameLoss(game.guildID, userId, "Slots", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        SlotsUtils.addSlotsToDB(game);
        
        return new SpinResult(game, payout);
    }
    
    /**
     * Get current game state.
     */
    public static SlotsGame getGame(String gameId) {
        return SlotsUtils.findSlotsByID(gameId);
    }
    
    /**
     * Result class for spin operations.
     */
    public static class SpinResult {
        public final SlotsGame game;
        public final long payout;
        
        public SpinResult(SlotsGame game, long payout) {
            this.game = game;
            this.payout = payout;
        }
    }
}

