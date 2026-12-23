package dev.coolbot.bot.db.objects.games;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class SlotsGame extends GenericGame {
    public long betAmount;
    public List<SlotSymbol> reels;
    public SlotResult lastResult;
    public String messageID;

    public enum SlotSymbol {
        CHERRY, LEMON, ORANGE, PLUM, BELL, BAR, SEVEN
    }

    public enum SlotResult {
        LOSS, SMALL_WIN, MEDIUM_WIN, BIG_WIN, JACKPOT
    }

    public SlotsGame(String gameID, String ownerID, String guildID, String channelID, long betAmount) {
        super(gameID, GameType.SLOTS, ownerID, guildID, channelID);
        this.betAmount = betAmount;
        this.reels = new ArrayList<>();
        this.state = GameState.ONGOING;
    }

    public void spin() {
        Random random = new Random();
        reels.clear();
        for (int i = 0; i < 3; i++) {
            reels.add(SlotSymbol.values()[random.nextInt(SlotSymbol.values().length)]);
        }
        
        // Determine result
        if (reels.get(0) == reels.get(1) && reels.get(1) == reels.get(2)) {
            if (reels.get(0) == SlotSymbol.SEVEN) {
                lastResult = SlotResult.JACKPOT;
            } else if (reels.get(0) == SlotSymbol.BAR) {
                lastResult = SlotResult.BIG_WIN;
            } else if (reels.get(0) == SlotSymbol.BELL) {
                lastResult = SlotResult.MEDIUM_WIN;
            } else {
                lastResult = SlotResult.SMALL_WIN;
            }
        } else if (reels.get(0) == reels.get(1) || reels.get(1) == reels.get(2) || reels.get(0) == reels.get(2)) {
            lastResult = SlotResult.SMALL_WIN;
        } else {
            lastResult = SlotResult.LOSS;
        }
    }

    public long calculatePayout() {
        switch (lastResult) {
            case JACKPOT:
                return betAmount * 100;
            case BIG_WIN:
                return betAmount * 10;
            case MEDIUM_WIN:
                return betAmount * 5;
            case SMALL_WIN:
                return betAmount * 2;
            default:
                return 0;
        }
    }

    public String getSymbolEmoji(SlotSymbol symbol) {
        switch (symbol) {
            case CHERRY:
                return "🍒";
            case LEMON:
                return "🍋";
            case ORANGE:
                return "🍊";
            case PLUM:
                return "🟣";
            case BELL:
                return "🔔";
            case BAR:
                return "📊";
            case SEVEN:
                return "7️⃣";
            default:
                return "❓";
        }
    }
}



