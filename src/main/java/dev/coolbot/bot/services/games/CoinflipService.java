package dev.coolbot.bot.services.games;

import dev.coolbot.bot.db.dbutils.CoinflipUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.CoinflipGame;
import dev.coolbot.bot.db.objects.games.GameState;

import java.util.UUID;

/**
 * Service class for coinflip game logic.
 */
public class CoinflipService {
    
    // Bet amounts in cents: $10 = 1000 cents, $10000 = 1000000 cents
    private static final long MIN_BET = 1000; // $10.00
    private static final long MAX_BET = 1000000; // $10,000.00
    
    /**
     * Start a new coinflip game.
     */
    public static CoinflipGame startGame(String userId, long bet, String choice, String guildId, String channelId) {
        // Validate bet
        if (bet < MIN_BET || bet > MAX_BET) {
            throw new IllegalArgumentException(String.format("Bet amount must be between $%.2f and $%.2f.", MIN_BET / 100.0, MAX_BET / 100.0));
        }
        
        if (!choice.equals("HEADS") && !choice.equals("TAILS")) {
            throw new IllegalArgumentException("Choice must be either HEADS or TAILS.");
        }
        
        // Check balance
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        if (profile.getBalance() < bet) {
            throw new IllegalArgumentException(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to bet.", 
                    profile.getBalance() / 100.0, bet / 100.0));
        }
        
        // Deduct bet
        profile.subtractBalance(bet);
        EconProfileUtils.updateEconProfile(profile);
        
        // Create game
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        CoinflipGame game = new CoinflipGame(gameID, userId, guildId, channelId, bet, choice);
        CoinflipUtils.addCoinflipToDB(game);
        
        return game;
    }
    
    /**
     * Flip the coin and determine winner.
     */
    public static FlipResult flip(String gameId) {
        CoinflipGame game = CoinflipUtils.findCoinflipByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.flipped) {
            throw new IllegalArgumentException("Coin has already been flipped.");
        }
        
        game.flip();
        
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        boolean won = game.isWin();
        long payout = 0;
        
        if (won) {
            payout = game.betAmount * 2; // Return bet + winnings
            profile.addBalance(payout);
            // Send feed notification for win (total amount returned)
            dev.coolbot.bot.utils.EconFeedUtil.sendGameWin(game.guildID, userId, "Coinflip", payout);
        } else {
            // Send feed notification for loss
            dev.coolbot.bot.utils.EconFeedUtil.sendGameLoss(game.guildID, userId, "Coinflip", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        game.state = GameState.ENDED;
        CoinflipUtils.addCoinflipToDB(game);
        
        return new FlipResult(game, won, payout);
    }
    
    /**
     * Get current game state.
     */
    public static CoinflipGame getGame(String gameId) {
        return CoinflipUtils.findCoinflipByID(gameId);
    }
    
    /**
     * Result class for flip operations.
     */
    public static class FlipResult {
        public final CoinflipGame game;
        public final boolean won;
        public final long payout;
        
        public FlipResult(CoinflipGame game, boolean won, long payout) {
            this.game = game;
            this.won = won;
            this.payout = payout;
        }
    }
}

