package dev.coolbot.bot.interactions.other.handler;

import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;

public class SSMInteractionContext extends GenericComponentInteractionContext {
    private final StringSelectInteractionEvent event;

    public SSMInteractionContext(StringSelectInteractionEvent event) {
        super(event);
        this.event = event;
    }

    public StringSelectInteractionEvent getEvent() {
        return event;
    }

    public String getId() {
        return getEvent().getComponentId();
    }

    public String getArg(int arg) {
        return getId().split(":")[arg];
    }

}
