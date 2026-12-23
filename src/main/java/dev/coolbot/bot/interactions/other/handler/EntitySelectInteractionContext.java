package dev.coolbot.bot.interactions.other.handler;

import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent;

public class EntitySelectInteractionContext extends GenericComponentInteractionContext {
    private final EntitySelectInteractionEvent event;

    public EntitySelectInteractionContext(EntitySelectInteractionEvent event) {
        super(event);
        this.event = event;
    }

    public EntitySelectInteractionEvent getEvent() {
        return event;
    }

    public String getId() {
        return getEvent().getComponentId();
    }

    public String getArg(int arg) {
        return getId().split("_")[arg];
    }
}


