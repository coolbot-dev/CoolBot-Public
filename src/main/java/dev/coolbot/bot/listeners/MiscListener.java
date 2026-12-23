package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.guild.member.update.GuildMemberUpdateNicknameEvent;
import org.jetbrains.annotations.NotNull;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class MiscListener extends CBGenericListener {

    public MiscListener() {
        super();
    }

    @Override
    public void onGuildMemberUpdateNickname(@NotNull GuildMemberUpdateNicknameEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        try {
            GuildConfig guildConfig = GuildsUtils.findGuildByID(event.getGuild().getId());
            Member member = event.getMember();
            if (guildConfig.autoNick.get(member.getId()) != null) {
                member.modifyNickname(guildConfig.autoNick.get(member.getId())).queue();
            }
        } catch (Exception e) {
            logStackTrace(e, event.getGuild(), getClass().getSimpleName() + " Autonick");
        }


    }
}
