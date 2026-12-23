package dev.coolbot.bot.db.objects.games;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public class RouletteGame extends GenericGame {
    public Map<String, Long> bets;
    public int winningNumber;
    public String winningColor;
    public boolean spun;
    public String messageID;

    public RouletteGame(String gameID, String ownerID, String guildID, String channelID) {
        super(gameID, GameType.ROULETTE, ownerID, guildID, channelID);
        this.bets = new HashMap<>();
        this.spun = false;
        this.state = GameState.ONGOING;
    }

    public void spin() {
        if (spun) {
            return;
        }
        
        Random random = new Random();
        winningNumber = random.nextInt(37); // 0-36
        
        if (winningNumber == 0) {
            winningColor = "GREEN";
        } else {
            // Red numbers: 1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36
            int[] redNumbers = {1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36};
            boolean isRed = false;
            for (int red : redNumbers) {
                if (winningNumber == red) {
                    isRed = true;
                    break;
                }
            }
            winningColor = isRed ? "RED" : "BLACK";
        }
        
        this.spun = true;
    }

    public long calculatePayout(String betType, long betAmount) {
        if (!spun) {
            return 0;
        }
        
        // Handle number bets (format: "number:17")
        if (betType.startsWith("number:")) {
            String[] parts = betType.split(":");
            if (parts.length == 2) {
                try {
                    int betNumber = Integer.parseInt(parts[1]);
                    if (betNumber == winningNumber) {
                        return betAmount * 35; // 35:1 payout
                    }
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
            return 0;
        }
        
        switch (betType) {
            case "red":
                return winningColor.equals("RED") ? betAmount * 2 : 0; // 1:1 payout
            case "black":
                return winningColor.equals("BLACK") ? betAmount * 2 : 0; // 1:1 payout
            case "even":
                return (winningNumber > 0 && winningNumber % 2 == 0) ? betAmount * 2 : 0; // 1:1 payout
            case "odd":
                return (winningNumber > 0 && winningNumber % 2 == 1) ? betAmount * 2 : 0; // 1:1 payout
            case "high":
                return (winningNumber >= 19 && winningNumber <= 36) ? betAmount * 2 : 0; // 1:1 payout
            case "low":
                return (winningNumber >= 1 && winningNumber <= 18) ? betAmount * 2 : 0; // 1:1 payout
            case "dozen1":
                return (winningNumber >= 1 && winningNumber <= 12) ? betAmount * 3 : 0; // 2:1 payout
            case "dozen2":
                return (winningNumber >= 13 && winningNumber <= 24) ? betAmount * 3 : 0; // 2:1 payout
            case "dozen3":
                return (winningNumber >= 25 && winningNumber <= 36) ? betAmount * 3 : 0; // 2:1 payout
            default:
                return 0;
        }
    }

    public long calculateTotalPayout() {
        long total = 0;
        for (Map.Entry<String, Long> bet : bets.entrySet()) {
            total += calculatePayout(bet.getKey(), bet.getValue());
        }
        return total;
    }
}

