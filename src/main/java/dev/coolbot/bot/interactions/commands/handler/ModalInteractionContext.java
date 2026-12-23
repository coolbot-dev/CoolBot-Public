package dev.coolbot.bot.interactions.commands.handler;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import org.jetbrains.annotations.Nullable;


import java.util.function.Consumer;

public class ModalInteractionContext {
    private final ModalInteractionEvent event;

    public ModalInteractionContext(ModalInteractionEvent event) {
        this.event = event;
    }

    public boolean idEquals(String id) {
        return this.event.getModalId().startsWith(id);
    }

    public String getParam(int pos) {
        return this.event.getModalId().split(":")[pos];
    }

    @Nullable
    public String getValue(String id) {
        return this.event.getValue(id).getAsString().trim();
    }

    public Guild getGuild() {
        return this.event.getGuild();
    }

    public GuildConfig getGuildConfig() {
        return GuildsUtils.findGuildByID(this.event.getGuild().getId());
    }

    public void reply(String message) {
        reply(message, false);
    }

    public void reply(String message, boolean ephemeral) {
        event.reply(message).setEphemeral(ephemeral).queue();
    }

    public void reply(String message, boolean ephemeral, Consumer<InteractionHook> hook) {
        event.reply(message).setEphemeral(ephemeral).queue(hook);
    }

    public String getAuthorId() {
        return event.getUser().getId();
    }

    public void updateGuildConfig(GuildConfig guildConfig) {
        GuildsUtils.updateGuildByConfigObject(guildConfig);
    }

    public Member getMember() {
        return event.getMember();
    }


}
