package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.unions.GuildChannelUnion;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class TimelineIgnoreCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        GuildConfig guildConfig = ctx.getGuildConfig();
        if (guildConfig.getFeature(GuildFeatureType.VOICETIMELINE).isEnabled()) {
            VoiceChannel channel = null;
            Map<String, Object> timeline = guildConfig.getStorage("timeline-ignored");
            try {
                channel = ctx.getOptions("channel").getAsChannel().asVoiceChannel();
            } catch (Exception ignored){}
            if(channel != null){
                boolean removed = false;
                if(timeline.containsKey(channel.getId())){
                    timeline.remove(channel.getId());
                    removed = true;
                } else {
                    timeline.put(channel.getId(), channel.getName());
                }

                StringBuilder builder = new StringBuilder();
                builder.append("### Timeline Ignored Channels\n").append(removed ? "Removed" : "Added")
                        .append(channel.getAsMention()).append(" name: (").append(channel.getName())
                        .append(")\nAll Ignored Channels: \n").append(getTimelineMessage(timeline));
                guildConfig.setStorage("timeline-ignored", timeline).updateSelf();
                ctx.respondE(builder.toString());
            } else {
                StringBuilder builder = new StringBuilder();
                builder.append("All Ignored Channels: \n").append(getTimelineMessage(timeline));
                ctx.respondE(builder.toString());
            }



        }
    }


    private String getTimelineMessage(Map<String, Object> map){
        StringBuilder builder = new StringBuilder();
        for (String key : map.keySet()) {
            builder.append("- <#" + key + "> name: (").append(map.get(key)).append(")\n");
        }

        return builder.toString();
    }

    @Override
    public String getName() {
        return "timeline ignore";
    }

    @Override
    public String getHelp() {
        return "Ignore channels when generating voice timelines";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.CHANNEL, "channel", "The channel to add or remove from the ignore list", false).setChannelTypes(ChannelType.VOICE));
    }
}
