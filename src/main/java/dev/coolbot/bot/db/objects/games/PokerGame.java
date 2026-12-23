package dev.coolbot.bot.db.objects.games;

import java.util.*;

/**
 * Texas Hold'em Poker Game
 * Supports single-player vs dealer or multi-player (up to 9 players)
 */
public class PokerGame extends GenericGame {
    public long betAmount;
    public List<Card> communityCards;
    public List<Card> playerHand;
    public List<Card> dealerHand;
    public List<Card> deck;
    public PokerPhase phase;
    public boolean playerFolded;
    public boolean dealerFolded;
    public PokerResult result;
    public long pot;
    public String messageID;
    
    // Multi-player support (for future expansion)
    public Map<String, PlayerState> players;
    public String currentPlayerId;
    public int dealerButton;
    
    public enum Suit {
        HEARTS, DIAMONDS, CLUBS, SPADES
    }
    
    public enum Rank {
        TWO, THREE, FOUR, FIVE, SIX, SEVEN, EIGHT, NINE, TEN, JACK, QUEEN, KING, ACE
    }
    
    public enum PokerPhase {
        PRE_FLOP,    // Initial deal, players have 2 cards
        FLOP,        // 3 community cards
        TURN,        // 4th community card
        RIVER,       // 5th community card
        SHOWDOWN     // Final comparison
    }
    
    public enum PokerResult {
        WIN, LOSE, TIE
    }
    
    public enum HandRank {
        HIGH_CARD(1),
        PAIR(2),
        TWO_PAIR(3),
        THREE_OF_A_KIND(4),
        STRAIGHT(5),
        FLUSH(6),
        FULL_HOUSE(7),
        FOUR_OF_A_KIND(8),
        STRAIGHT_FLUSH(9),
        ROYAL_FLUSH(10);
        
        private final int value;
        
        HandRank(int value) {
            this.value = value;
        }
        
        public int getValue() {
            return value;
        }
    }
    
    public static class Card {
        public Suit suit;
        public Rank rank;
        
        public Card(Suit suit, Rank rank) {
            this.suit = suit;
            this.rank = rank;
        }
        
        public int getValue() {
            return rank.ordinal() + 2; // 2-14 (Ace = 14)
        }
        
        @Override
        public String toString() {
            String rankStr = rank == Rank.ACE ? "A" :
                    rank == Rank.KING ? "K" :
                    rank == Rank.QUEEN ? "Q" :
                    rank == Rank.JACK ? "J" :
                    String.valueOf(rank.ordinal() + 2);
            return rankStr + getSuitSymbol();
        }
        
        private String getSuitSymbol() {
            switch (suit) {
                case HEARTS:
                    return "♥";
                case DIAMONDS:
                    return "♦";
                case CLUBS:
                    return "♣";
                case SPADES:
                    return "♠";
                default:
                    return "";
            }
        }
        
        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Card card = (Card) o;
            return suit == card.suit && rank == card.rank;
        }
        
        @Override
        public int hashCode() {
            return Objects.hash(suit, rank);
        }
    }
    
    public static class PlayerState {
        public String playerId;
        public List<Card> hand;
        public boolean folded;
        public boolean allIn;
        public long bet;
        public HandRank handRank;
        public List<Card> bestHand;
        
        public PlayerState(String playerId) {
            this.playerId = playerId;
            this.hand = new ArrayList<>();
            this.folded = false;
            this.allIn = false;
            this.bet = 0;
        }
    }
    
    public static class HandEvaluation {
        public HandRank rank;
        public List<Card> bestHand;
        public List<Integer> kickers; // For tie-breaking
        
        public HandEvaluation(HandRank rank, List<Card> bestHand, List<Integer> kickers) {
            this.rank = rank;
            this.bestHand = bestHand;
            this.kickers = kickers;
        }
    }
    
    public PokerGame(String gameID, String ownerID, String guildID, String channelID, long betAmount) {
        super(gameID, GameType.POKER, ownerID, guildID, channelID);
        this.betAmount = betAmount;
        this.communityCards = new ArrayList<>();
        this.playerHand = new ArrayList<>();
        this.dealerHand = new ArrayList<>();
        this.deck = new ArrayList<>();
        this.phase = PokerPhase.PRE_FLOP;
        this.playerFolded = false;
        this.dealerFolded = false;
        this.pot = betAmount * 2; // Player and dealer both bet
        this.players = new HashMap<>();
        this.state = GameState.ONGOING;
    }
    
    public static List<Card> createDeck() {
        List<Card> deck = new ArrayList<>();
        for (Suit suit : Suit.values()) {
            for (Rank rank : Rank.values()) {
                deck.add(new Card(suit, rank));
            }
        }
        Collections.shuffle(deck, new Random());
        return deck;
    }
    
    public void dealInitialCards() {
        deck = createDeck();
        
        // Deal 2 cards to player
        playerHand.add(deck.remove(0));
        playerHand.add(deck.remove(0));
        
        // Deal 2 cards to dealer
        dealerHand.add(deck.remove(0));
        dealerHand.add(deck.remove(0));
    }
    
    public void dealFlop() {
        if (phase != PokerPhase.PRE_FLOP) return;
        
        // Burn one card
        if (!deck.isEmpty()) deck.remove(0);
        
        // Deal 3 community cards
        for (int i = 0; i < 3 && !deck.isEmpty(); i++) {
            communityCards.add(deck.remove(0));
        }
        
        phase = PokerPhase.FLOP;
    }
    
    public void dealTurn() {
        if (phase != PokerPhase.FLOP) return;
        
        // Burn one card
        if (!deck.isEmpty()) deck.remove(0);
        
        // Deal 4th community card
        if (!deck.isEmpty()) {
            communityCards.add(deck.remove(0));
        }
        
        phase = PokerPhase.TURN;
    }
    
    public void dealRiver() {
        if (phase != PokerPhase.TURN) return;
        
        // Burn one card
        if (!deck.isEmpty()) deck.remove(0);
        
        // Deal 5th community card
        if (!deck.isEmpty()) {
            communityCards.add(deck.remove(0));
        }
        
        phase = PokerPhase.RIVER;
    }
    
    public void fold() {
        this.playerFolded = true;
        this.state = GameState.ENDED;
        this.result = PokerResult.LOSE;
    }
    
    public void check() {
        // In single-player, check just advances the game
        advancePhase();
    }
    
    public void call(long amount) {
        // In single-player vs dealer, calling means matching the bet
        advancePhase();
    }
    
    public void raise(long amount) {
        // Increase the bet
        pot += amount;
        advancePhase();
    }
    
    private void advancePhase() {
        switch (phase) {
            case PRE_FLOP:
                dealFlop();
                break;
            case FLOP:
                dealTurn();
                break;
            case TURN:
                dealRiver();
                break;
            case RIVER:
                phase = PokerPhase.SHOWDOWN;
                determineWinner();
                break;
        }
    }
    
    public void determineWinner() {
        if (playerFolded) {
            result = PokerResult.LOSE;
            return;
        }
        
        if (dealerFolded) {
            result = PokerResult.WIN;
            return;
        }
        
        // Evaluate both hands
        HandEvaluation playerEval = evaluateHand(playerHand, communityCards);
        HandEvaluation dealerEval = evaluateHand(dealerHand, communityCards);
        
        // Compare hands
        int comparison = compareHands(playerEval, dealerEval);
        
        if (comparison > 0) {
            result = PokerResult.WIN;
        } else if (comparison < 0) {
            result = PokerResult.LOSE;
        } else {
            result = PokerResult.TIE;
        }
        
        this.state = GameState.ENDED;
    }
    
    /**
     * Evaluate the best 5-card hand from 2 hole cards + 5 community cards
     */
    public static HandEvaluation evaluateHand(List<Card> holeCards, List<Card> communityCards) {
        List<Card> allCards = new ArrayList<>();
        allCards.addAll(holeCards);
        allCards.addAll(communityCards);
        
        // Try all combinations of 5 cards from 7
        HandEvaluation best = null;
        
        // Generate all combinations of 5 cards from 7
        List<List<Card>> combinations = generateCombinations(allCards, 5);
        
        for (List<Card> combo : combinations) {
            HandEvaluation eval = evaluateFiveCardHand(combo);
            if (best == null || compareHands(eval, best) > 0) {
                best = eval;
            }
        }
        
        return best;
    }
    
    private static List<List<Card>> generateCombinations(List<Card> cards, int k) {
        List<List<Card>> result = new ArrayList<>();
        generateCombinationsHelper(cards, k, 0, new ArrayList<>(), result);
        return result;
    }
    
    private static void generateCombinationsHelper(List<Card> cards, int k, int start, 
                                                   List<Card> current, List<List<Card>> result) {
        if (current.size() == k) {
            result.add(new ArrayList<>(current));
            return;
        }
        
        for (int i = start; i < cards.size(); i++) {
            current.add(cards.get(i));
            generateCombinationsHelper(cards, k, i + 1, current, result);
            current.remove(current.size() - 1);
        }
    }
    
    private static HandEvaluation evaluateFiveCardHand(List<Card> hand) {
        // Sort by rank descending
        hand.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        
        // Check for flush
        boolean isFlush = isFlush(hand);
        
        // Check for straight
        boolean isStraight = isStraight(hand);
        
        // Count ranks
        Map<Rank, Integer> rankCounts = new HashMap<>();
        for (Card card : hand) {
            rankCounts.put(card.rank, rankCounts.getOrDefault(card.rank, 0) + 1);
        }
        
        List<Integer> counts = new ArrayList<>(rankCounts.values());
        counts.sort(Collections.reverseOrder());
        
        // Determine hand rank
        HandRank rank;
        List<Integer> kickers = new ArrayList<>();
        
        if (isStraight && isFlush) {
            // Check for royal flush
            if (hand.get(0).rank == Rank.ACE && hand.get(1).rank == Rank.KING) {
                rank = HandRank.ROYAL_FLUSH;
            } else {
                rank = HandRank.STRAIGHT_FLUSH;
            }
            kickers.add(hand.get(0).getValue());
        } else if (counts.get(0) == 4) {
            rank = HandRank.FOUR_OF_A_KIND;
            for (Map.Entry<Rank, Integer> entry : rankCounts.entrySet()) {
                if (entry.getValue() == 4) {
                    kickers.add(entry.getKey().ordinal() + 2);
                } else {
                    kickers.add(entry.getKey().ordinal() + 2);
                }
            }
        } else if (counts.get(0) == 3 && counts.get(1) == 2) {
            rank = HandRank.FULL_HOUSE;
            for (Map.Entry<Rank, Integer> entry : rankCounts.entrySet()) {
                if (entry.getValue() == 3) {
                    kickers.add(0, entry.getKey().ordinal() + 2);
                } else {
                    kickers.add(entry.getKey().ordinal() + 2);
                }
            }
        } else if (isFlush) {
            rank = HandRank.FLUSH;
            for (Card card : hand) {
                kickers.add(card.getValue());
            }
        } else if (isStraight) {
            rank = HandRank.STRAIGHT;
            kickers.add(hand.get(0).getValue());
        } else if (counts.get(0) == 3) {
            rank = HandRank.THREE_OF_A_KIND;
            for (Map.Entry<Rank, Integer> entry : rankCounts.entrySet()) {
                if (entry.getValue() == 3) {
                    kickers.add(0, entry.getKey().ordinal() + 2);
                } else {
                    kickers.add(entry.getKey().ordinal() + 2);
                }
            }
        } else if (counts.get(0) == 2 && counts.get(1) == 2) {
            rank = HandRank.TWO_PAIR;
            List<Integer> pairRanks = new ArrayList<>();
            for (Map.Entry<Rank, Integer> entry : rankCounts.entrySet()) {
                if (entry.getValue() == 2) {
                    pairRanks.add(entry.getKey().ordinal() + 2);
                } else {
                    kickers.add(entry.getKey().ordinal() + 2);
                }
            }
            pairRanks.sort(Collections.reverseOrder());
            kickers.addAll(0, pairRanks);
        } else if (counts.get(0) == 2) {
            rank = HandRank.PAIR;
            for (Map.Entry<Rank, Integer> entry : rankCounts.entrySet()) {
                if (entry.getValue() == 2) {
                    kickers.add(0, entry.getKey().ordinal() + 2);
                } else {
                    kickers.add(entry.getKey().ordinal() + 2);
                }
            }
        } else {
            rank = HandRank.HIGH_CARD;
            for (Card card : hand) {
                kickers.add(card.getValue());
            }
        }
        
        return new HandEvaluation(rank, new ArrayList<>(hand), kickers);
    }
    
    private static boolean isFlush(List<Card> hand) {
        if (hand.size() != 5) return false;
        Suit firstSuit = hand.get(0).suit;
        return hand.stream().allMatch(card -> card.suit == firstSuit);
    }
    
    private static boolean isStraight(List<Card> hand) {
        if (hand.size() != 5) return false;
        
        List<Integer> values = new ArrayList<>();
        for (Card card : hand) {
            values.add(card.getValue());
        }
        values.sort(Integer::compareTo);
        
        // Check for regular straight
        boolean isRegularStraight = true;
        for (int i = 1; i < values.size(); i++) {
            if (values.get(i) != values.get(i - 1) + 1) {
                isRegularStraight = false;
                break;
            }
        }
        
        // Check for A-2-3-4-5 straight (wheel)
        boolean isWheel = values.get(0) == 2 && values.get(1) == 3 && 
                          values.get(2) == 4 && values.get(3) == 5 && values.get(4) == 14;
        
        return isRegularStraight || isWheel;
    }
    
    public static int compareHands(HandEvaluation hand1, HandEvaluation hand2) {
        // Compare by rank first
        int rankCompare = Integer.compare(hand1.rank.getValue(), hand2.rank.getValue());
        if (rankCompare != 0) {
            return rankCompare;
        }
        
        // Same rank, compare kickers
        int minKickers = Math.min(hand1.kickers.size(), hand2.kickers.size());
        for (int i = 0; i < minKickers; i++) {
            int kickerCompare = Integer.compare(hand1.kickers.get(i), hand2.kickers.get(i));
            if (kickerCompare != 0) {
                return kickerCompare;
            }
        }
        
        return 0; // Tie
    }
}


