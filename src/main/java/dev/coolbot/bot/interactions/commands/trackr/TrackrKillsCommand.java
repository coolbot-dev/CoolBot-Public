package dev.coolbot.bot.interactions.commands.trackr;

import dev.coolbot.bot.api.v1.dataobject.SimpleTrackr;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

public class TrackrKillsCommand extends CommandBase{

    @Override
    public void handle(SlashCommandContext ctx) {
        ctx.getEvent().deferReply().queue();
        User user = ctx.getUser();
        try {
            user = ctx.getOptions("user").getAsUser();
        } catch (Exception ignored) {
        }

        SimpleTrackr simpleTrackr = new SimpleTrackr(DBUtils.findTrackrKillsByUserID(user.getId()));

        ctx.respondEmbed(simpleTrackr.asEmbed());

    }

    @Override
    public String getName() {
        return "trackr kills";
    }

    @Override
    public String category() {
        return "Trackr";
    }

    @Override
    public String getHelp() {
        return "Get kill statistics for a user\nUsage: /trackr kills user:user";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "User whose statistics you want", false));
    }
}
