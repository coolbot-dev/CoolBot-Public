package dev.coolbot.bot.db.objects.games;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.util.*;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;

public class UnoGame extends GenericGame {

    public Queue<UnoPlayer> players;
    public Queue<UnoCard> deck;
    public Stack<UnoCard> discard;
    public String messageID;
    public UnoCard lastPlayed;
    public int curPlusStack;
    public boolean hasPlusBeenDrawn;
    public boolean stopQueued;
    public Map<String, Long> playerBets; // playerID -> bet amount
    public long betAmount; // bet amount for this game (all players bet the same)

    public UnoGame(String gameID, UnoPlayer player, String guildID, String channelID, long betAmount) {
        super(gameID, GameType.UNO, player.snowflakeID, guildID, channelID);
        this.players = new LinkedList<>();
        this.players.add(player);
        this.deck = getStartingDeck();
        this.discard = new Stack<>();
        this.curPlusStack = 0;
        this.hasPlusBeenDrawn = true;
        this.stopQueued = false;
        this.playerBets = new HashMap<>();
        this.betAmount = betAmount;
    }

    public static UnoCard getCardByID(String cardID) {
        return getStartingDeck().stream().filter(card -> card.cardID.equals(cardID)).findFirst().get();
    }

    public static Queue<UnoCard> getStartingDeck() {
        Queue<UnoCard> deck = new LinkedList<>();
        int cardID = 0;
        for (int i = 0; i < 2; i++) {
            for (UnoCardColor color : UnoCardColor.values()) {
                for (UnoCardType type : UnoCardType.values()) {
                    if (!color.equals(UnoCardColor.BLACK) && !type.equals(UnoCardType.WILD) && !type.equals(UnoCardType.WILD_DRAW)) {
                        deck.add(new UnoCard(color, type, String.valueOf(cardID)));
                        cardID++;
                    }
                }
            }
        }
        for (int i = 0; i < 4; i++) {
            deck.add(new UnoCard(UnoCardColor.BLACK, UnoCardType.WILD, String.valueOf(cardID)));
            cardID++;
        }
        for (int i = 0; i < 4; i++) {
            deck.add(new UnoCard(UnoCardColor.BLACK, UnoCardType.WILD_DRAW, String.valueOf(cardID)));
            cardID++;
        }

        return deck;
    }

    public Queue<UnoPlayer> getPlayers() {
        return players;
    }

    public UnoGame setPlayer(UnoPlayer player) {

        if (players.stream().filter(p -> p.snowflakeID.equals(player.snowflakeID)).findAny().isEmpty()) {
            players.add(player);
        } else {
            players.removeIf(p -> p.snowflakeID.equals(player.snowflakeID));
            players.add(player);
        }

        return this;
    }

    public void cyclePlayerQueue() {

    }

    public UnoPlayer getPlayer(String playerID) {
        Optional<UnoPlayer> playerOptional = players.stream().filter(p -> p.snowflakeID.equals(playerID)).findFirst();
        return playerOptional.orElse(null);
    }

    public UnoCard lastPlayed() {
        return lastPlayed;
    }

    public void setLastPlayed(UnoCard card) {
        this.lastPlayed = card;
    }

    public UnoPlayer getNextPlayer() {
        UnoPlayer player = players.poll();
        setPlayer(player);
        return player;
    }

    public UnoGame updateMessageForNextTurn() {
        Guild guild = Bot.jda.getGuildById(guildID);
        if (guild == null || messageID == null || messageID.isEmpty()) {
            return this;
        }
        TextChannel channel = guild.getTextChannelById(channelID);
        if (channel == null) {
            return this;
        }

        channel.retrieveMessageById(messageID).queue(message -> {
            if (message == null) {
                return;
            }

            // End the game if a game end has been queued
            if (stopQueued) {
                List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
                children.add(TextDisplay.of("## Uno\n\nThe game has been ended!"));
                Container container = Container.of(children);
                message.editMessage("").useComponentsV2().setComponents(container).queue();
                state = GameState.ENDED;
                updateSelf();
                return;
            }

            String nextPlayerSnowflake = players.peek().snowflakeID;
            Member playerMember = guild.getMemberById(nextPlayerSnowflake);

            String playerString = nextPlayerSnowflake;
            if (playerMember != null) {
                playerString = playerMember.getEffectiveName();
            }

            // Build game state display
            StringBuilder gameState = new StringBuilder();
            gameState.append("## Uno\n\n");
            gameState.append("**Top Card:** ").append(lastPlayed.toString()).append("\n\n");
            gameState.append("**Players:**\n");
            for (UnoPlayer p : players) {
                Member m = guild.getMemberById(p.snowflakeID);
                String name = m != null ? m.getEffectiveName() : p.snowflakeID;
                gameState.append("- ").append(name).append(" (").append(p.getCards().size()).append(" cards)\n");
            }
            gameState.append("\n**Current Turn:** ").append(playerString);

            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of(gameState.toString()));
            children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
            children.add(ActionRow.of(
                Button.primary("uno:startTurn:" + gameID + ":" + nextPlayerSnowflake, playerString + "'s Turn")
            ));

            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
        return this;
    }

    public void cycleDiscard() {
        List<UnoGame.UnoCard> tempDeck = new ArrayList<>();
        for (int i = 0; i < discard.size(); i++) {
            tempDeck.add(discard.pop());
        }
        Collections.shuffle(tempDeck);
        deck = new LinkedList<>(tempDeck);
    }

    public UnoGame startGame() {
        List<UnoGame.UnoCard> tempDeck = new ArrayList<>(deck.stream().toList());
        Collections.shuffle(tempDeck);
        deck = new LinkedList<>(tempDeck);

        players.forEach(player -> {
            for (int i = 0; i < 7; i++) {
                player.addCard(deck.poll());
            }
            Log.info(player.snowflakeID + " has cards " + player.getCards());
        });

        discard.push(deck.poll());
        while (discard.peek().type.equals(UnoGame.UnoCardType.PLUS2) || discard.peek().type.equals(UnoGame.UnoCardType.WILD_DRAW)) {
            discard.push(deck.poll());
        }
        setLastPlayed(discard.peek());

        Log.info("Deck has cards " + deck);
        Log.info("Discard has cards " + discard);
        state = GameState.ONGOING;
        updateSelf();
        updateGameMessage("Game started! All players have been dealt 7 cards.", true);
        return this;
    }

    public List<UnoGame.UnoCard> getValidCardsToPlay(UnoPlayer player) {
        List<UnoGame.UnoCard> validCards = new ArrayList<>();
        if (hasPlusBeenDrawn) {
            for (UnoGame.UnoCard card : player.getCards()) {
                if (lastPlayed.color.equals(card.color) || lastPlayed.type.equals(card.type) || card.color.equals(UnoGame.UnoCardColor.BLACK)) {
                    validCards.add(card);
                }
            }
        } else {
            for (UnoGame.UnoCard card : player.getCards()) {
                if (lastPlayed.type.equals(card.type)) {
                    validCards.add(card);
                }
            }
        }

        return validCards;
    }

    public UnoPlayer drawCard(UnoPlayer player) {
        while (getValidCardsToPlay(player).isEmpty()) {
            if (deck.isEmpty()) {
                cycleDiscard();
            }
            player.addCard(deck.poll());
        }
        return player;
    }

    public UnoPlayer drawCard(UnoPlayer player, int count) {
        for (int i = 0; i < count; i++) {
            if (deck.isEmpty()) {
                cycleDiscard();
            }
            player.addCard(deck.poll());
        }
        return player;
    }

    public void updateGameMessage(String logEntry, boolean updateTurn) {
        Guild guild = Bot.jda.getGuildById(guildID);
        if (guild == null || messageID == null || messageID.isEmpty()) {
            return;
        }
        TextChannel channel = guild.getTextChannelById(channelID);
        if (channel == null) {
            return;
        }
        
        channel.retrieveMessageById(messageID).queue(message -> {
            if (message == null) {
                return;
            }

            // Build game state display
            StringBuilder gameState = new StringBuilder();
            gameState.append("## Uno\n\n");
            gameState.append("**Top Card:** ").append(lastPlayed.toString()).append("\n\n");
            gameState.append("**Players:**\n");
            for (UnoPlayer p : players) {
                Member m = guild.getMemberById(p.snowflakeID);
                String name = m != null ? m.getEffectiveName() : p.snowflakeID;
                gameState.append("- ").append(name).append(" (").append(p.getCards().size()).append(" cards)\n");
            }
            if (logEntry != null && !logEntry.isEmpty()) {
                gameState.append("\n**Log:** ").append(logEntry);
            }

            List<net.dv8tion.jda.api.components.container.ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of(gameState.toString()));
            
            if (updateTurn && !stopQueued && state == GameState.ONGOING) {
                String nextPlayerSnowflake = players.peek().snowflakeID;
                Member playerMember = guild.getMemberById(nextPlayerSnowflake);
                String playerString = playerMember != null ? playerMember.getEffectiveName() : nextPlayerSnowflake;
                children.add(Separator.createDivider(net.dv8tion.jda.api.components.separator.Separator.Spacing.SMALL));
                children.add(ActionRow.of(
                    Button.primary("uno:startTurn:" + gameID + ":" + nextPlayerSnowflake, playerString + "'s Turn")
                ));
            }

            Container container = Container.of(children);
            message.editMessage("").useComponentsV2().setComponents(container).queue();
        });
    }

    public long getTotalPot() {
        return playerBets.values().stream().mapToLong(Long::longValue).sum();
    }

    public void addPlayerBet(String playerID, long bet) {
        playerBets.put(playerID, bet);
    }

    public UnoPlayer playCard(UnoPlayer player, UnoGame.UnoCard unoCard, UnoGame.UnoCard customCard) {
        if (unoCard.type.equals(UnoGame.UnoCardType.PLUS2)) {
            curPlusStack += 2;
            hasPlusBeenDrawn = false;
        }
        if (unoCard.type.equals(UnoGame.UnoCardType.WILD_DRAW)) {
            curPlusStack += 4;
            hasPlusBeenDrawn = false;
        }
        setPlayer(player.removeCard(unoCard));
        discard.push(unoCard);
        if (customCard != null) {
            setLastPlayed(customCard);
        } else {
            setLastPlayed(unoCard);
        }
        
        UnoPlayer returnCard;
        if (unoCard.type.equals(UnoGame.UnoCardType.REVERSE)) {
            // For reverse: the current player is already at the end of the queue (from setPlayer above)
            // We need to reverse only the players who haven't played yet (all except the last one)
            // Example: [B, C, A] -> reverse [B, C] to [C, B], keep A at end -> [C, B, A]
            List<UnoPlayer> playerList = new ArrayList<>(players);
            if (playerList.size() > 1) {
                // Remove the last player (current player who just played)
                UnoPlayer currentPlayer = playerList.remove(playerList.size() - 1);
                // Reverse the remaining players
                Collections.reverse(playerList);
                // Put current player back at the end
                playerList.add(currentPlayer);
                // Rebuild the queue
                players = new LinkedList<>(playerList);
            }
            returnCard = players.peek(); // Get the new next player (after reverse)
        } else if (unoCard.type.equals(UnoGame.UnoCardType.SKIP)) {
            // Skip the next player
            UnoPlayer skipped = players.poll();
            setPlayer(skipped); // Put them back at the end
            returnCard = players.peek(); // Get the new next player
        } else {
            returnCard = players.peek(); // Normal case - just get next player
        }
        updateSelf();
        return returnCard;
    }


    public UnoPlayer playCard(UnoPlayer player, String cardID) {
        UnoGame.UnoCard unoCard = player.getCards().stream().filter(card -> card.cardID.equals(cardID)).findFirst().get();
        return playCard(player, unoCard, null);
    }


    public enum UnoCardColor {
        RED,
        YELLOW,
        BLUE,
        GREEN,
        BLACK;

        @Override
        public String toString() {
            return capitalizeString(name().toLowerCase());
        }
    }

    public enum UnoCardType {
        ZERO("0"),
        ONE("1"),
        TWO("2"),
        THREE("3"),
        FOUR("4"),
        FIVE("5"),
        SIX("6"),
        SEVEN("7"),
        EIGHT("8"),
        NINE("9"),
        SKIP("Skip"),
        REVERSE("Reverse"),
        PLUS2("+2"),
        WILD("Wild"),
        WILD_DRAW("Wild +4");

        final String value;

        UnoCardType(String value) {
            this.value = value;
        }

        String value() {
            return value;
        }
    }

    public static class UnoCard {
        public UnoCardColor color;
        public UnoCardType type;
        public String cardID;

        public UnoCard(UnoCardColor color, UnoCardType type, String cardID) {
            this.color = color;
            this.type = type;
            this.cardID = cardID;
        }

        public String toString() {
            return color.toString() + " " + type.value();
        }
    }
}

