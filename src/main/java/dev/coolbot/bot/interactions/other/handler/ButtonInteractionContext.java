package dev.coolbot.bot.interactions.other.handler;

import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;

public class ButtonInteractionContext extends GenericComponentInteractionContext {
    private final ButtonInteractionEvent event;

    public ButtonInteractionContext(ButtonInteractionEvent event) {
        super(event);
        this.event = event;
    }

    public ButtonInteractionEvent getEvent() {
        return event;
    }

    public String getId() {
        return event.getButton().getCustomId();
    }

    public String getArg(int arg) {
        return getId().split(":")[arg];
    }

    public Button getButton() {
        return this.event.getButton();
    }
}
