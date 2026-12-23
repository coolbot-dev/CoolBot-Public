package dev.coolbot.bot.interactions.other.handler;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.UserStorage;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.interactions.InteractionType;

public class GenericInteractionContext {
    private final GenericInteractionCreateEvent event;

    public GenericInteractionContext(GenericInteractionCreateEvent event) {
        this.event = event;
    }

    public GenericInteractionCreateEvent getEvent() {
        return event;
    }

    public User getUser() {
        return this.event.getUser();
    }

    public boolean isGuild() {
        return event.isFromGuild();
    }

    public Member getMember() {
        return this.event.getMember();
    }

    public InteractionType getType() {
        return this.event.getInteraction().getType();
    }

    public UserConfig getUserConfig() {
        return UsersUtils.findUserByID(getUser().getId());
    }

    public UserStorage getUserStorage() {
        return DBUtils.findStorageById(getUser().getId());
    }

    public Guild getGuild() {
        return event.getGuild();
    }

    public GuildConfig getGuildConfig() {
        return GuildsUtils.findGuildByID(getGuild().getId());
    }

    public String getAuthorId() {
        return this.event.getUser().getId();
    }

}
