package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.ReactionRoleUtils;
import dev.coolbot.bot.db.objects.ReactionRole;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.UserSnowflake;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.events.message.react.MessageReactionRemoveEvent;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

import java.util.Map;

import static dev.coolbot.bot.utils.Log.error;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class ReactionRoleListener extends CBGenericListener {

    public ReactionRoleListener() {
        super();
    }

    @Override
    public void onMessageReactionAdd(MessageReactionAddEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getUser().isBot()) {
            return;
        }
        try {
            if (event.isFromGuild() && ReactionRoleUtils.isReactionRoleInDB(event.getMessageId())) {
                ReactionRole reactionRole = ReactionRoleUtils.findReactionRoleByID(event.getMessageId());
                String emoteString = event.getReaction().getEmoji().toString();
                Map<String, String> roles = reactionRole.getRolesInMessage();

                if (roles.containsKey(emoteString)) {
                    Role role = event.getGuild().getRoleById(roles.get(emoteString));
                    try {
                        event.getGuild().addRoleToMember(UserSnowflake.fromId(event.getMember().getId()), role).queue();
                    } catch (InsufficientPermissionException e) {
                        logStackTrace(e, event.getGuild(), getClass().getName());
                    }

                }
            }
        } catch (Exception e) {
            error("This is from ReactionRoles, probably doesn't matter");
            logStackTrace(e, event.getGuild(), getClass().getName() + " Reaction Roles - On Reaction");
        }
    }

    @Override
    public void onMessageReactionRemove(MessageReactionRemoveEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getUser().isBot()) {
            return;
        }
        try {
            if (event.isFromGuild() && ReactionRoleUtils.isReactionRoleInDB(event.getMessageId())) {
                ReactionRole reactionRole = ReactionRoleUtils.findReactionRoleByID(event.getMessageId());
                String emoteString = event.getReaction().getEmoji().toString();
                Map<String, String> roles = reactionRole.getRolesInMessage();

                if (roles.containsKey(emoteString)) {
                    Role role = event.getGuild().getRoleById(roles.get(emoteString));
                    event.getGuild().removeRoleFromMember(UserSnowflake.fromId(event.getMember().getId()), role).queue();
                }
            }
        } catch (Exception e) {
            error("This is from ReactionRoles, probably doesn't matter");
            logStackTrace(e, event.getGuild(), getClass().getName() + " Reaction Roles - On Reaction Remove");
        }
    }
}
