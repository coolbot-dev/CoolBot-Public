package dev.coolbot.bot.interactions.context.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.context.handler.IMessageInteraction;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionContext;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Icon;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.emoji.CustomEmoji;

import java.io.File;
import java.io.IOException;
import java.util.List;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class StealInteraction implements IMessageInteraction {
    @Override
    public void handle(MessageInteractionContext ctx) {

        if(!ctx.getMember().hasPermission(Permission.MANAGE_SERVER)){
            ctx.respond("You do not have permission to manage this server!");
            return;
        }
        if(!ctx.getSelfMember().hasPermission(Permission.MANAGE_SERVER)){
            ctx.respond("The bot does not have permission to manage this server!");
            return;
        }
        Guild g = ctx.getGuild();
        String emotePath = Bot.config.getDirectory() + Bot.fileSep + "Emotes" + Bot.fileSep;
        Message m = ctx.getMessage();

        List<CustomEmoji> emotes = m.getMentions().getCustomEmojis();
        if (emotes.isEmpty()) {
            ctx.respond("There are no custom emotes to steal!");
            return;
        }
        Log.debug(emotes.size());
        StringBuilder response = new StringBuilder();
        File ico;
        for (CustomEmoji e : emotes) {
            GeneralUtils.saveEmote(e);
            if (!e.isAnimated()) {
                ico = new File(emotePath + e.getName() + e.getId() + ".png");

            } else {
                ico = new File(emotePath + e.getName() + e.getId() + ".gif");
            }
            try {
                boolean createEmote = true;
                for (CustomEmoji emote : g.getEmojis()) {
                    if (emote.getName().equalsIgnoreCase(e.getName())) {
                        createEmote = false;
                    }
                }
                if (createEmote) {
                    g.createEmoji(e.getName(), Icon.from(ico)).queue((emote) -> response.append(emote.getAsMention()).append(" - stolen!\n"));
                } else {
                    response.append(e.getName()).append(" - an emote with that name already exists!\n");
                }
            } catch (IOException ex) {
                logStackTrace(ex);
            }
        }
        if(response.isEmpty()){
            response.append("No emotes in that message!");
        }
        ctx.respond(response.toString());
    }

    @Override
    public String getName() {
        return "Emote steal";
    }
}
