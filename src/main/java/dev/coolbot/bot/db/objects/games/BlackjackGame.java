package dev.coolbot.bot.db.objects.games;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

public class BlackjackGame extends GenericGame {
    public long betAmount;
    public List<Card> playerHand;
    public List<Card> dealerHand;
    public boolean playerStand;
    public boolean dealerRevealed;
    public BlackjackResult result;
    public String messageID;
    public boolean doubled;
    public List<Card> deck;

    public enum Suit {
        HEARTS, DIAMONDS, CLUBS, SPADES
    }

    public enum Rank {
        ACE, TWO, THREE, FOUR, FIVE, SIX, SEVEN, EIGHT, NINE, TEN, JACK, QUEEN, KING
    }

    public static class Card {
        public Suit suit;
        public Rank rank;

        public Card(Suit suit, Rank rank) {
            this.suit = suit;
            this.rank = rank;
        }

        public int getValue() {
            switch (rank) {
                case ACE:
                    return 11; // Will be handled as 1 or 11
                case JACK:
                case QUEEN:
                case KING:
                    return 10;
                default:
                    return rank.ordinal() + 1;
            }
        }

        @Override
        public String toString() {
            String rankStr = rank == Rank.ACE ? "A" :
                    rank == Rank.JACK ? "J" :
                    rank == Rank.QUEEN ? "Q" :
                    rank == Rank.KING ? "K" :
                    String.valueOf(rank.ordinal() + 1);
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
    }

    public enum BlackjackResult {
        WIN, LOSE, PUSH, BLACKJACK
    }

    public BlackjackGame(String gameID, String ownerID, String guildID, String channelID, long betAmount) {
        super(gameID, GameType.BLACKJACK, ownerID, guildID, channelID);
        this.betAmount = betAmount;
        this.playerHand = new ArrayList<>();
        this.dealerHand = new ArrayList<>();
        this.playerStand = false;
        this.dealerRevealed = false;
        this.doubled = false;
        this.deck = new ArrayList<>();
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
        playerHand.add(deck.remove(0));
        dealerHand.add(deck.remove(0));
        playerHand.add(deck.remove(0));
        dealerHand.add(deck.remove(0));
    }

    public void hit() {
        if (!playerStand && calculateHandValue(playerHand) < 21 && !deck.isEmpty()) {
            playerHand.add(deck.remove(0));
        }
    }

    public void stand() {
        this.playerStand = true;
    }

    public void doubleDown() {
        if (playerHand.size() == 2 && !doubled && !deck.isEmpty()) {
            playerHand.add(deck.remove(0));
            this.doubled = true;
            this.playerStand = true;
        }
    }

    public int calculateHandValue(List<Card> hand) {
        int value = 0;
        int aces = 0;
        
        for (Card card : hand) {
            if (card.rank == Rank.ACE) {
                aces++;
                value += 11;
            } else {
                value += card.getValue();
            }
        }
        
        // Adjust for aces
        while (value > 21 && aces > 0) {
            value -= 10;
            aces--;
        }
        
        return value;
    }

    public void dealerPlay() {
        dealerRevealed = true;
        while (calculateHandValue(dealerHand) < 17 && !deck.isEmpty()) {
            dealerHand.add(deck.remove(0));
        }
    }

    public BlackjackResult determineWinner() {
        int playerValue = calculateHandValue(playerHand);
        int dealerValue = calculateHandValue(dealerHand);
        
        if (playerValue > 21) {
            return BlackjackResult.LOSE; // Player bust
        }
        
        if (dealerValue > 21) {
            return BlackjackResult.WIN; // Dealer bust
        }
        
        if (playerHand.size() == 2 && playerValue == 21) {
            return BlackjackResult.BLACKJACK; // Natural blackjack
        }
        
        if (playerValue > dealerValue) {
            return BlackjackResult.WIN;
        } else if (playerValue < dealerValue) {
            return BlackjackResult.LOSE;
        } else {
            return BlackjackResult.PUSH; // Tie
        }
    }

    public boolean isBust(List<Card> hand) {
        return calculateHandValue(hand) > 21;
    }
}

