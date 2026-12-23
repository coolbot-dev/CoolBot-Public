package dev.coolbot.bot.interactions.other.handler;

public interface IGenericComponentInteraction {
    String getName();

    default boolean canDefer() {
        return true;
    }
}
