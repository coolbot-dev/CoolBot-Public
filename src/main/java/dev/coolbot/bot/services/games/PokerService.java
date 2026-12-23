package dev.coolbot.bot.services.games;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.dbutils.PokerUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.db.objects.games.PokerGame;
import dev.coolbot.bot.utils.EconFeedUtil;

import java.util.UUID;

/**
 * Service class for Texas Hold'em Poker game logic.
 * Handles all game state management and business logic.
 */
public class PokerService {
    
    // Bet amounts in cents: $50 = 5000 cents, $50000 = 5000000 cents
    private static final long MIN_BET = 5000; // $50.00
    private static final long MAX_BET = 5000000; // $50,000.00
    
    /**
     * Start a new poker game.
     * Validates bet, deducts from balance, creates game, and deals initial cards.
     * 
     * @param userId User ID
     * @param bet Bet amount
     * @param guildId Guild ID for feed notifications
     * @param channelId Channel ID
     * @return Game result with game ID and initial state
     * @throws IllegalArgumentException if bet is invalid or insufficient balance
     */
    public static GameStartResult startGame(String userId, long bet, String guildId, String channelId) {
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
        
        // Deduct bet (both player and dealer bet)
        profile.subtractBalance(bet);
        EconProfileUtils.updateEconProfile(profile);
        
        // Create game
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        PokerGame game = new PokerGame(gameID, userId, guildId, channelId, bet);
        game.dealInitialCards();
        
        PokerUtils.addPokerToDB(game);
        
        return new GameStartResult(game, false);
    }
    
    /**
     * Player checks or calls (advances to next phase).
     * 
     * @param gameId Game ID
     * @return Updated game
     * @throws IllegalArgumentException if game not found or invalid state
     */
    public static PokerGame check(String gameId) {
        PokerGame game = PokerUtils.findPokerByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.state == GameState.ENDED || game.playerFolded) {
            throw new IllegalArgumentException("Game has ended.");
        }
        
        game.check();
        PokerUtils.addPokerToDB(game);
        
        // If we reached showdown, determine winner
        if (game.phase == PokerGame.PokerPhase.SHOWDOWN) {
            game.determineWinner();
            processGameEnd(game);
        }
        
        return game;
    }
    
    /**
     * Player raises the bet.
     * 
     * @param gameId Game ID
     * @param raiseAmount Additional amount to raise
     * @return Updated game
     * @throws IllegalArgumentException if game not found, invalid state, or insufficient balance
     */
    public static PokerGame raise(String gameId, long raiseAmount) {
        PokerGame game = PokerUtils.findPokerByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.state == GameState.ENDED || game.playerFolded) {
            throw new IllegalArgumentException("Game has ended.");
        }
        
        // Check balance
        EconProfile profile = EconProfileUtils.findEconProfileByID(game.ownerID);
        profile.calculateInterest();
        
        if (profile.getBalance() < raiseAmount) {
            throw new IllegalArgumentException(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to raise.", 
                    profile.getBalance() / 100.0, raiseAmount / 100.0));
        }
        
        // Deduct raise amount
        profile.subtractBalance(raiseAmount);
        EconProfileUtils.updateEconProfile(profile);
        
        game.raise(raiseAmount);
        PokerUtils.addPokerToDB(game);
        
        // If we reached showdown, determine winner
        if (game.phase == PokerGame.PokerPhase.SHOWDOWN) {
            game.determineWinner();
            processGameEnd(game);
        }
        
        return game;
    }
    
    /**
     * Player folds (forfeits the hand).
     * 
     * @param gameId Game ID
     * @return Updated game
     * @throws IllegalArgumentException if game not found or invalid state
     */
    public static PokerGame fold(String gameId) {
        PokerGame game = PokerUtils.findPokerByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.state == GameState.ENDED) {
            throw new IllegalArgumentException("Game has ended.");
        }
        
        game.fold();
        processGameEnd(game);
        PokerUtils.addPokerToDB(game);
        
        return game;
    }
    
    /**
     * Process game end and distribute winnings.
     */
    private static void processGameEnd(PokerGame game) {
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        long payout = calculatePayout(game);
        
        if (payout > 0) {
            profile.addBalance(payout);
            // Send feed notification for win (total amount returned, not net win)
            EconFeedUtil.sendGameWin(game.guildID, userId, "Poker", payout);
        } else {
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Poker", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
    }
    
    /**
     * Calculate payout for a completed game.
     */
    private static long calculatePayout(PokerGame game) {
        switch (game.result) {
            case WIN:
                return game.pot; // Win the entire pot
            case TIE:
                return game.betAmount; // Return bet on tie
            case LOSE:
            default:
                return 0; // Lose everything
        }
    }
    
    /**
     * Get current game state.
     * 
     * @param gameId Game ID
     * @return Game or null if not found
     */
    public static PokerGame getGame(String gameId) {
        return PokerUtils.findPokerByID(gameId);
    }
    
    /**
     * Result class for game start operations.
     */
    public static class GameStartResult {
        public final PokerGame game;
        public final boolean endedImmediately;
        
        public GameStartResult(PokerGame game, boolean endedImmediately) {
            this.game = game;
            this.endedImmediately = endedImmediately;
        }
    }
}

