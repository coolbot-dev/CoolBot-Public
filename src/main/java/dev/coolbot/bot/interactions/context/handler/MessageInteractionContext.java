package dev.coolbot.bot.interactions.context.handler;

import dev.coolbot.bot.db.objects.GuildConfig;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;

public class MessageInteractionContext {
    private final MessageContextInteractionEvent event;

    public MessageInteractionContext(MessageContextInteractionEvent event) {
        this.event = event;
    }

    public MessageContextInteractionEvent getEvent() {
        return event;
    }

    public Member getMember() {
        return this.event.getMember();
    }

    public Message getMessage() {
        return this.event.getInteraction().getTarget();
    }

    public String getContentRaw() {
        return this.event.getInteraction().getTarget().getContentRaw();
    }

    public Guild getGuild() {
        return this.event.getGuild();
    }

    public void respond(String message) {
        respond(message, true);
    }

    public void respond(String message, boolean ephemeral) {
        this.event.getHook().sendMessage(message).setEphemeral(ephemeral).queue();
    }

    public Member getSelfMember() {
        return this.event.getGuild().getSelfMember();
    }

    public MessageChannelUnion getChannel() {
        return this.event.getChannel();
    }

    public GuildConfig getGuildConfig() {
        return findGuildByID(getGuild().getId());
    }

}
