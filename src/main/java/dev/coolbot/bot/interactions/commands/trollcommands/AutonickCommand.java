package dev.coolbot.bot.interactions.commands.trollcommands;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;

public class AutonickCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        GuildConfig guildConfig = ctx.getGuildConfig();
        Member user1 = ctx.getOptions("user").getAsMember();
        String user = user1.getId();
        String nick = null;
        try {
            nick = ctx.getOptions("nick").getAsString();
        } catch (NullPointerException e) {
        }

        if (nick == null) {
            guildConfig.autoNick.remove(user);
            ctx.respondE("Removed user for autonick");
        }

        guildConfig.autoNick.put(user, nick);
        ctx.respondE("User " + user1.getAsMention() + " added for autonick with nick `" + nick + "`");
        user1.modifyNickname(nick).queue();

        GuildsUtils.updateGuildByConfigObject(guildConfig);
    }

    @Override
    public String getName() {
        return "autonick";
    }

    @Override
    public String getHelp() {
        return "Automatically applies a nickname to the user whenever their nickname is update to something else.\nUsage: /autonick user:@user nick:\"nick\"";
    }

    @Override
    public List<OptionData> getOptions() {
        List<OptionData> options = new ArrayList<>();
        options.add(new OptionData(OptionType.USER, "user", "The user to apply the nickname to"));
        options.add(new OptionData(OptionType.STRING, "nick", "The nickname to apply to the user, or nothing to disable for that user", false)
                .setMaxLength(32));
        return options;
    }
}
