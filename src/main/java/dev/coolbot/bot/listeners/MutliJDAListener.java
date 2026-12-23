package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.guild.GuildJoinEvent;
import net.dv8tion.jda.api.events.guild.GuildLeaveEvent;
import net.dv8tion.jda.api.events.guild.GuildReadyEvent;
import net.dv8tion.jda.api.events.session.ShutdownEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

public class MutliJDAListener extends ListenerAdapter {
    private final java.util.concurrent.ConcurrentHashMap<String,Integer> pending = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public void onShutdown(@NotNull ShutdownEvent event) {
        Log.info("Secondary JDA " + event.getJDA().hashCode() + " shut down ("
                + event.getCode() + ", " + event.getCloseCode() + ")");
    }

    @Override
    public void onGuildLeave(@NotNull GuildLeaveEvent event) {
        GuildManager gm=Bot.guildManagers.get(event.getGuild().getId());
        if(gm!=null)gm.availableJDAs.remove(event.getJDA());
        pending.remove(event.getGuild().getId());
    }

    @Override
    public void onGuildReady(@NotNull GuildReadyEvent event) {
        Guild guild = event.getGuild();
        boolean b = addToGuild(guild, event.getJDA());
        if(b){
            Log.format(LogLevel.INFO, "Successfully added secondary JDA (%s) to guild %s (%s)",
                    guild.getSelfMember().getEffectiveName(),
                    guild.getName(), guild.getId());
        } else {
            Log.format(LogLevel.ERROR, "Failed adding secondary JDA (%s) to guild %s (%s)",
                    guild.getSelfMember().getEffectiveName(),
                    guild.getName(), guild.getId());
        }
    }

    @Override
    public void onGuildJoin(@NotNull GuildJoinEvent event) {
        Guild guild = event.getGuild();
        boolean b = addToGuild(guild, event.getJDA());
        if(b){
            Log.format(LogLevel.INFO, "Successfully added secondary JDA (%s) to guild %s (%s)",
                    guild.getSelfMember().getEffectiveName(),
                    guild.getName(), guild.getId());
        } else {
            Log.format(LogLevel.ERROR, "Failed adding secondary JDA (%s) to guild %s (%s)",
                    guild.getSelfMember().getEffectiveName(),
                    guild.getName(), guild.getId());
        }
    }

    public boolean addToGuild(Guild guild, JDA jda){
        String id = guild.getId();
        if(!Bot.guildManagers.containsKey(id)){
            if(Bot.scheduler!=null && (!Bot.isReady || (Bot.jda!=null&&Bot.jda.getGuildById(id)!=null)) && pending.merge(id,1,Integer::sum)<=30){
                Bot.scheduler.schedule(()->addToGuild(guild,jda),2,java.util.concurrent.TimeUnit.SECONDS);
                return false;
            }
            try{
                jda.getGuildById(id).leave().queue();
            } catch (Exception e){
                Log.error("Encountered an exception when trying to leave a server that does not have the primary JDA");
                Log.logStackTrace(e);
            }
        }
        GuildManager guildManager = Bot.guildManagers.get(id);
        if(guildManager == null){
            return false;
        }
        guildManager.availableJDAs.add(jda);
        pending.remove(id);
        Bot.guildManagers.put(id, guildManager);
        return true;
    }
}
