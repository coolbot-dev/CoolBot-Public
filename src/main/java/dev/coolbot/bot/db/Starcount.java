package dev.coolbot.bot.db;

import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.awt.*;

public enum Starcount {
    ONE(1, new Color(255, 255, 204), Emoji.fromUnicode("\u2B50")),
    THREE(2, new Color(255, 255, 153), Emoji.fromUnicode("\u2728")),
    FIVE(5, new Color(255, 255, 102), Emoji.fromUnicode("\uD83C\uDF1F")),
    TEN(10, new Color(255, 255, 50), Emoji.fromUnicode("\uD83D\uDCAB"));

    final int stars;
    final Color color;
    final Emoji emoji;

    Starcount(int stars, Color color, Emoji emoji) {
        this.stars = stars;
        this.color = color;
        this.emoji = emoji;
    }

    public static Starcount get(int i) {
        if (i >= 1 && i < 3) {
            return ONE;
        } else if (i >= 3 && i < 5) {
            return THREE;
        } else if (i >= 5 && i < 10) {
            return FIVE;
        } else if (i > 10) {
            return TEN;
        }
        return ONE;
    }

    public Color getColor() {
        return color;
    }

    public String getEmoji() {
        return emoji.getFormatted();
    }
}
