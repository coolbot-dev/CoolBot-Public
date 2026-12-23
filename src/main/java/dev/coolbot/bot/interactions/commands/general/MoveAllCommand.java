package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.unions.AudioChannelUnion;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class MoveAllCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VoiceChannel channel = ctx.getOptions("channel").getAsChannel().asVoiceChannel();
        Member ctxMember = ctx.getMember();
        if(!ctxMember.hasPermission(channel, Permission.VOICE_MOVE_OTHERS)){
           ctx.respondE("You do not have the `VOICE_MOVE_OTHERS` permission on the target channel: " + channel.getAsMention());
           return;
        }

        if(!ctxMember.getVoiceState().inAudioChannel()){
            ctx.respondE("You must be in a voice channel to use this command.");
            return;
        }
        List<Member> members = channel.getMembers();
        Guild guild = ctx.getGuild();
        AudioChannelUnion ctxChannel = ctxMember.getVoiceState().getChannel();
        for (Member member : members) {

            guild.moveVoiceMember(member, ctxChannel).queue();
        }

        ctx.respondE("Moved / moving " + members.size() + " members from " + channel.getAsMention() + " to " + ctxChannel.getAsMention());
    }

    @Override
    public String getName() {
        return "vc-move-all";
    }

    @Override
    public String getHelp() {
        return "Move all members in a target voice channel to the channel you are currently in.\nRequires VOICE_MOVE_OTHERS permission in the target channel.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.CHANNEL, "channel", "The channel to move members from", true)
                .setChannelTypes(ChannelType.VOICE));
    }
}
