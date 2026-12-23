package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildBasicUserStatsUtils;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.Collections;
import java.util.List;

public class AltsCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {


        Guild guild = ctx.getGuild();
        StringBuilder msg = new StringBuilder();
        String type = ctx.getOptions("type") == null ? "both" : ctx.getOptions("type").getAsString();


        msg.append("# Users with no ");
        msg.append(type.equals("both") ? "message or voice" : type);
        msg.append("\n");
        List<Member> members = guild.getMembers();
        for (Member member : members) {
            if(member.getUser().isBot()){
                continue;
            }
            if(member.getTimeJoined().isBefore(ctx.getSelfMember().getTimeJoined())){
                continue;
            }
            int messageCount = GuildBasicUserStatsUtils.getMessagesSent(guild.getId(), member.getId());
            long vcTime = GuildBasicUserStatsUtils.getTimeInVC(guild.getId(), member.getId());
            boolean doMsg = messageCount == 0 && (type.equals("both") || type.equals("message"));
            boolean doVoice = vcTime == 0 && (type.equals("both") || type.equals("voice"));
            if((doMsg || doVoice)){
                msg.append(member.getAsMention()).append(" - ");
            } else {
                continue;
            }

            if(doMsg){
                msg.append("**").append(messageCount);
                msg.append("** messages");
            }
            if(type.equals("both")){
                msg.append(" ");
            }
            if(doVoice){
                msg.append("**").append(vcTime);
                msg.append("** voice minutes");
            }

            msg.append("\n");
        }

        ctx.respondE(msg.toString());

    }

    @Override
    public String getName() {
        return "alts";
    }

    @Override
    public String getHelp() {
        return "Returns information about any users with 0 messages or 0 time spent in VC";
    }

    @Override
    public DefaultMemberPermissions getPerms(){
        return DefaultMemberPermissions.enabledFor(net.dv8tion.jda.api.Permission.MANAGE_SERVER);
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "type", "Message or Voice", false)
                .addChoice("Message", "message")
                .addChoice("Voice", "voice"));
    }

    @Override
    public String category() {
        return "Management";
    }

}