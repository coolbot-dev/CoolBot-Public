package dev.coolbot.bot.interactions.commands.trollcommands;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class MoveCommand extends CommandBase {
    public static void moveMember(Guild guild, Member member) {
        VoiceChannel start = null;
        for (VoiceChannel v : guild.getVoiceChannels()) {
            if (v.getMembers().contains(member)) {
                start = v;
            }
        }
        List<VoiceChannel> voiceChannels = guild.getVoiceChannels();
        for (int i = 0; i < 5; i++) {
            for (VoiceChannel v : voiceChannels) {
                if (!v.getMembers().contains(member)) {
                    guild.moveVoiceMember(member, v).queue();
                }
            }
        }
        guild.moveVoiceMember(member, start).queue();
    }

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        Member member = ctx.getOptions("user").getAsMember();


        GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        if (TrollPolicy.allowed(gc != null && gc.isTrollCommands(), ctx.getMember(), member, net.dv8tion.jda.api.Permission.VOICE_MOVE_OTHERS)) {
            ctx.respondE("Starting move!");
            moveMember(ctx.getGuild(), member);
        } else {
            ctx.respondE("Move is disabled or this user is protected!");
        }
    }

    @Override
    public String getName() {
        return "move";
    }

    @Override
    public String getHelp() {
        return "Moves the user around in voice channels\nUsage: /move <discordID>";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.USER, "user", "The user to move", true));
    }
}
