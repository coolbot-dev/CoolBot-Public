package dev.coolbot.bot.services.games;

import dev.coolbot.bot.db.dbutils.BlackjackUtils;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.db.objects.games.BlackjackGame;
import dev.coolbot.bot.db.objects.games.GameState;
import dev.coolbot.bot.utils.EconFeedUtil;

import java.util.UUID;

/**
 * Service class for blackjack game logic.
 * Handles all game state management and business logic.
 */
public class BlackjackService {
    
    // Bet amounts in cents: $10 = 1000 cents, $10000 = 1000000 cents
    private static final long MIN_BET = 1000; // $10.00
    private static final long MAX_BET = 1000000; // $10,000.00
    
    /**
     * Start a new blackjack game.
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
        
        // Deduct bet
        profile.subtractBalance(bet);
        EconProfileUtils.updateEconProfile(profile);
        
        // Create game
        String gameID = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
        BlackjackGame game = new BlackjackGame(gameID, userId, guildId, channelId, bet);
        game.deck = BlackjackGame.createDeck();
        game.dealInitialCards();
        
        // Check for natural blackjack
        int playerValue = game.calculateHandValue(game.playerHand);
        int dealerValue = game.calculateHandValue(game.dealerHand);
        boolean playerBlackjack = game.playerHand.size() == 2 && playerValue == 21;
        boolean dealerBlackjack = game.dealerHand.size() == 2 && dealerValue == 21;
        
        if (playerBlackjack || dealerBlackjack) {
            // Natural blackjack - end game immediately
            game.dealerRevealed = true;
            if (playerBlackjack && dealerBlackjack) {
                game.result = BlackjackGame.BlackjackResult.PUSH;
            } else if (playerBlackjack) {
                game.result = BlackjackGame.BlackjackResult.BLACKJACK;
            } else {
                game.result = BlackjackGame.BlackjackResult.LOSE;
            }
            
            long payout = calculatePayout(game);
            if (payout > 0) {
                profile.addBalance(payout);
                // Send feed notification for win (total amount returned, not net win)
                EconFeedUtil.sendGameWin(guildId, userId, "Blackjack", payout);
            } else {
                EconFeedUtil.sendGameLoss(guildId, userId, "Blackjack", bet);
            }
            
            EconProfileUtils.updateEconProfile(profile);
            game.state = GameState.ENDED;
        }
        
        BlackjackUtils.addBlackjackToDB(game);
        
        return new GameStartResult(game, playerBlackjack || dealerBlackjack);
    }
    
    /**
     * Player hits (takes another card).
     * 
     * @param gameId Game ID
     * @return Updated game
     * @throws IllegalArgumentException if game not found or invalid state
     */
    public static BlackjackGame hit(String gameId) {
        BlackjackGame game = BlackjackUtils.findBlackjackByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.playerStand || game.state == GameState.ENDED) {
            throw new IllegalArgumentException("Game has ended.");
        }
        
        game.hit();
        BlackjackUtils.addBlackjackToDB(game);
        
        return game;
    }
    
    /**
     * Player stands. Dealer plays automatically and winner is determined.
     * 
     * @param gameId Game ID
     * @return Game result with payout information
     * @throws IllegalArgumentException if game not found or invalid state
     */
    public static GameResult stand(String gameId) {
        BlackjackGame game = BlackjackUtils.findBlackjackByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.state == GameState.ENDED) {
            throw new IllegalArgumentException("Game has ended.");
        }
        
        game.stand();
        game.dealerPlay();
        game.result = game.determineWinner();
        
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        long payout = calculatePayout(game);
        
        if (payout > 0) {
            profile.addBalance(payout);
            // Send feed notification for win (total amount returned, not net win)
            EconFeedUtil.sendGameWin(game.guildID, userId, "Blackjack", payout);
        } else {
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Blackjack", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        
        game.state = GameState.ENDED;
        BlackjackUtils.addBlackjackToDB(game);
        
        return new GameResult(game, payout);
    }
    
    /**
     * Player doubles down.
     * 
     * @param gameId Game ID
     * @return Game result with payout information
     * @throws IllegalArgumentException if game not found, invalid state, or insufficient balance
     */
    public static GameResult doubleDown(String gameId) {
        BlackjackGame game = BlackjackUtils.findBlackjackByID(gameId);
        if (game == null) {
            throw new IllegalArgumentException("Game not found.");
        }
        
        if (game.state == GameState.ENDED || game.doubled) {
            throw new IllegalArgumentException("Cannot double down.");
        }
        
        String userId = game.ownerID;
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        // Check if user has sufficient balance to double down
        if (profile.getBalance() < game.betAmount) {
            throw new IllegalArgumentException(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to double down.", 
                    profile.getBalance() / 100.0, game.betAmount / 100.0));
        }
        
        // Deduct additional bet
        profile.subtractBalance(game.betAmount);
        game.betAmount *= 2;
        game.doubleDown();
        
        BlackjackUtils.addBlackjackToDB(game);
        
        // Automatically play dealer and determine winner
        game.dealerPlay();
        game.result = game.determineWinner();
        
        long payout = calculatePayout(game);
        
        if (payout > 0) {
            profile.addBalance(payout);
            // Send feed notification for win (total amount returned, not net win)
            EconFeedUtil.sendGameWin(game.guildID, userId, "Blackjack", payout);
        } else {
            EconFeedUtil.sendGameLoss(game.guildID, userId, "Blackjack", game.betAmount);
        }
        
        EconProfileUtils.updateEconProfile(profile);
        
        game.state = GameState.ENDED;
        BlackjackUtils.addBlackjackToDB(game);
        
        return new GameResult(game, payout);
    }
    
    /**
     * Calculate payout for a completed game.
     */
    private static long calculatePayout(BlackjackGame game) {
        switch (game.result) {
            case BLACKJACK:
                return (long) (game.betAmount * 2.5);
            case WIN:
                return game.betAmount * 2;
            case PUSH:
                return game.betAmount; // Return bet
            case LOSE:
            default:
                return 0;
        }
    }
    
    /**
     * Get current game state.
     * 
     * @param gameId Game ID
     * @return Game or null if not found
     */
    public static BlackjackGame getGame(String gameId) {
        return BlackjackUtils.findBlackjackByID(gameId);
    }
    
    /**
     * Result class for game start operations.
     */
    public static class GameStartResult {
        public final BlackjackGame game;
        public final boolean endedImmediately;
        
        public GameStartResult(BlackjackGame game, boolean endedImmediately) {
            this.game = game;
            this.endedImmediately = endedImmediately;
        }
    }
    
    /**
     * Result class for game completion operations.
     */
    public static class GameResult {
        public final BlackjackGame game;
        public final long payout;
        
        public GameResult(BlackjackGame game, long payout) {
            this.game = game;
            this.payout = payout;
        }
    }
}

