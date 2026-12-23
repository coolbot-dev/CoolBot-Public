package dev.coolbot.bot.services.games;

import dev.coolbot.bot.db.objects.games.BlackjackGame;

import java.util.List;

/**
 * Utility class for formatting game displays consistently.
 * Handles proper dealer hand hiding in blackjack.
 */
public class GameDisplayUtil {
    
    /**
     * Formats a blackjack hand for display
     */
    public static String formatHand(List<BlackjackGame.Card> hand) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hand.size(); i++) {
            if (i > 0) sb.append(" ");
            sb.append(hand.get(i).toString());
        }
        return sb.toString();
    }
    
    /**
     * Formats the dealer hand for display, respecting the dealerRevealed flag.
     * When dealerRevealed is false, only shows the first card and "?".
     * When dealerRevealed is true, shows the full hand with value.
     * 
     * @param game The blackjack game
     * @return Formatted dealer hand string
     */
    public static String formatDealerHand(BlackjackGame game) {
        if (game.dealerRevealed) {
            int dealerValue = game.calculateHandValue(game.dealerHand);
            return formatHand(game.dealerHand) + " (" + dealerValue + ")";
        } else {
            // Only show first card, hide the rest
            if (game.dealerHand.isEmpty()) {
                return "?";
            }
            return game.dealerHand.get(0).toString() + " ?";
        }
    }
    
    /**
     * Formats a complete blackjack game display string.
     * 
     * @param game The blackjack game
     * @return Formatted display string
     */
    public static String formatBlackjackDisplay(BlackjackGame game) {
        StringBuilder sb = new StringBuilder();
        sb.append("## Blackjack\n\n");
        sb.append("**Bet:** $").append(String.format("%,.2f", game.betAmount / 100.0));
        if (game.doubled) {
            sb.append(" (doubled)");
        }
        sb.append("\n");
        
        int playerValue = game.calculateHandValue(game.playerHand);
        sb.append("**Your Hand:** ").append(formatHand(game.playerHand)).append(" (").append(playerValue).append(")\n");
        sb.append("**Dealer Hand:** ").append(formatDealerHand(game)).append("\n");
        
        return sb.toString();
    }
}

