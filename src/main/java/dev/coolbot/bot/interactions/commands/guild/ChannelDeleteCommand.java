package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class ChannelDeleteCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.respondE("Channel deletion queued!");
        for (int i = 1; i < 7; i++) {
            try {
                ctx.getOptions(String.format("channel_%s", i)).getAsChannel().delete().queue();
            } catch (Exception e) {
                if (!(e instanceof NullPointerException)) {
                    Log.logStackTrace(e, ctx.getGuild(), "Channel Delete Command");
                }

            }
        }

    }

    @Override
    public String getName() {
        return "channel delete";
    }

    @Override
    public String getHelp() {
        return "Delete the specified channel(s)";
    }

    @Override
    public DefaultMemberPermissions getPerms() {
        return DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER);
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.CHANNEL, "channel_1", "The first channel", true),
                new OptionData(OptionType.CHANNEL, "channel_2", "The second channel", false),
                new OptionData(OptionType.CHANNEL, "channel_3", "The third channel", false),
                new OptionData(OptionType.CHANNEL, "channel_4", "The fourth channel", false),
                new OptionData(OptionType.CHANNEL, "channel_5", "The fifth channel", false),
                new OptionData(OptionType.CHANNEL, "channel_6", "The sixth channel", false));
    }
}
