package dev.coolbot.bot.db.objects.games;

import dev.coolbot.bot.db.objects.DBObject;
import net.dv8tion.jda.api.entities.Member;

import java.util.ArrayList;
import java.util.List;

public class UnoPlayer extends DBObject {
    List<UnoGame.UnoCard> cards;
    private final String name;

    public UnoPlayer(Member member) {
        super(member.getId());
        name = member.getEffectiveName();
        cards = new ArrayList<>();
    }

    public boolean hasCardOfType(UnoGame.UnoCardType type) {
        return cards.stream().anyMatch(card -> card.type.equals(type));
    }

    public boolean hasCards() {
        return !cards.isEmpty();

    }

    public UnoPlayer addCard(UnoGame.UnoCard card) {
        cards.add(card);
        return this;
    }

    public UnoPlayer addCards(List<UnoGame.UnoCard> cardList) {
        for (UnoGame.UnoCard unoCard : cardList) {
            addCard(unoCard);
        }
        return this;
    }

    public UnoPlayer removeCard(UnoGame.UnoCard card) {
        cards.removeIf(c -> c.cardID.equals(card.cardID));
        return this;
    }

    public List<UnoGame.UnoCard> getCards() {
        return cards;
    }

    public UnoGame.UnoCard getCard(String cardID) {

        return cards.stream().filter(c -> c.cardID.equals(cardID)).findFirst().get();
    }

    @Override
    public String toString() {
        return snowflakeID + " cards " + cards;
    }

    public String getName() {
        return name;
    }
}
