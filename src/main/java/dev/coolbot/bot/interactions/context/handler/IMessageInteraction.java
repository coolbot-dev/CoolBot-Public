package dev.coolbot.bot.interactions.context.handler;

public interface IMessageInteraction {
    void handle(MessageInteractionContext ctx);

    String getName();

    default boolean isGuildInteraction() {
        return true;
    }
}
