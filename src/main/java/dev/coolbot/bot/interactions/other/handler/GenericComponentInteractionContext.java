package dev.coolbot.bot.interactions.other.handler;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent;

import java.util.function.Consumer;

public class GenericComponentInteractionContext extends GenericInteractionContext {
    GenericComponentInteractionCreateEvent event;

    public GenericComponentInteractionContext(GenericComponentInteractionCreateEvent event) {
        super(event);
        this.event = event;
    }

    public Message getMessage() {
        return this.event.getInteraction().getMessage();
    }

    public String getMessageId() {
        return this.event.getInteraction().getMessage().getId();
    }

    public String getContentRaw() {
        return this.event.getInteraction().getMessage().getContentRaw();
    }

    public void respond(String message) {
        respond(message, true, null);
    }

    public void respond(String message, boolean ephemeral) {
        respond(message, ephemeral, null);
    }


    public void respond(String message, boolean ephemeral, Consumer<Message> hook) {
        if(event.isAcknowledged()){
            this.event.getHook().sendMessage(message).setEphemeral(ephemeral).queue(hook);
        } else {
            event.reply(message).setEphemeral(ephemeral).queue();
        }

    }

    public void respondError(Exception e) {
        this.event.getHook().sendMessageEmbeds(EmbedUtils.error(e)).setEphemeral(true).queue();
    }

}
