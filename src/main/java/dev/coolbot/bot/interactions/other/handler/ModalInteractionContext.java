package dev.coolbot.bot.interactions.other.handler;

import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.interactions.modals.ModalInteraction;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;

import java.util.Optional;

public class ModalInteractionContext extends GenericInteractionContext {
    ModalInteractionEvent event;

    public ModalInteractionContext(ModalInteractionEvent event) {
        super(event);
        this.event = event;
    }

    public ModalInteraction getModalInteraction() {
        return event.getInteraction();
    }

    public Optional<String> getValue(String id) {
        try {
            return Optional.of(getModalInteraction().getValue(id).getAsString());
        } catch (Exception e) {
            Log.logStackTrace(e);
            return Optional.empty();
        }
    }

    public ModalMapping getRawValue(String id) {

        return getModalInteraction().getValue(id);

    }

    public String getId() {
        return getModalInteraction().getModalId();
    }

    public void respond(String message) {
        event.reply(message).setEphemeral(true).queue();
    }

    public void respondEmbed(MessageEmbed embed) {
        event.replyEmbeds(embed).setEphemeral(true).queue();
    }

    public void respondError(Exception e) {
        event.replyEmbeds(EmbedUtils.error(e)).setEphemeral(true).queue();
    }

    public String getArg(int arg) {
        return getId().split(":")[arg];
    }

    public ModalInteractionEvent getEvent() {
        return event;
    }

}
