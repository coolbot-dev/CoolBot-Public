package dev.coolbot.bot.services.coordination;

import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.*;
import java.util.*;

/** Inventory is discovered from already managed applications; credentials never leave BotConfig. */
public final class VoiceIdentityRegistry {
    private static final long WORKER_PERMISSIONS = Permission.getRaw(
            Permission.VIEW_CHANNEL, Permission.NICKNAME_CHANGE,
            Permission.VOICE_CONNECT, Permission.VOICE_SPEAK, Permission.VOICE_MOVE_OTHERS,
            Permission.VOICE_MUTE_OTHERS, Permission.VOICE_DEAF_OTHERS,
            Permission.VOICE_USE_VAD, Permission.PRIORITY_SPEAKER, Permission.VOICE_STREAM,
            Permission.REQUEST_TO_SPEAK, Permission.VOICE_SET_STATUS,
            Permission.VOICE_USE_SOUNDBOARD, Permission.VOICE_USE_EXTERNAL_SOUNDS);

    public static String workerInviteUrl(String applicationId) {
        return inviteUrl(applicationId, WORKER_PERMISSIONS);
    }

    private static String inviteUrl(String applicationId, long permissions) {
        return "https://discord.com/oauth2/authorize?client_id=" + applicationId
                + "&scope=bot&permissions=" + permissions;
    }

    private VoiceIdentityRegistry() {}
    public static boolean ready(){return true;}
    public static boolean eligible(String guild,JDA identity){return identity!=null&&identity.getGuildById(guild)!=null;}
    public static void refresh(){}
    public static List<JDA> identities() {
        return configuredIdentities().stream().filter(j -> j.getStatus() != JDA.Status.SHUTDOWN).toList();
    }

    private static List<JDA> configuredIdentities() {
        Set<JDA> found=new LinkedHashSet<>();
        if(Bot.jda!=null)found.add(Bot.jda);
        found.addAll(Bot.slimJDAs);
        for(var manager:Bot.guildManagers.values())found.addAll(manager.getAudioWorkerPool());
        return found.stream().sorted(Comparator.comparing(j -> j == Bot.jda)).toList();
    }
    public static List<Map<String,Object>> view(String guild){
        List<Map<String,Object>> result=new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for(JDA j:configuredIdentities()){
            var user=j.getSelfUser();boolean installed=j.getGuildById(guild)!=null;
            if (!seen.add(user.getId())) continue;
            String application=user.getApplicationId();
            String invite = j == Bot.jda
                    ? inviteUrl(application, Permission.getRaw(Permission.VIEW_CHANNEL,
                            Permission.VOICE_CONNECT, Permission.VOICE_SPEAK,
                            Permission.VOICE_MOVE_OTHERS, Permission.PRIORITY_SPEAKER))
                    : workerInviteUrl(application);
            boolean available=j.getStatus()==JDA.Status.CONNECTED&&installed&&eligible(guild,j)&&VoiceResourcePool.available(guild,user.getId(),"")&&!j.getGuildById(guild).getAudioManager().isConnected();
            result.add(Map.of("id",user.getId(),"applicationId",application,"name",user.getName(),"installed",installed,"available",available,"eligible",eligible(guild,j),"quarantined",false,"primary",j==Bot.jda,"gatewayStatus",j.getStatus().name(),
                "inviteUrl",invite+"&guild_id="+guild+"&disable_guild_select=true"));
        }
        return result;
    }
    public static List<Map<String,Object>> view(net.dv8tion.jda.api.entities.Member viewer){
        String guild=viewer.getGuild().getId();var claims=VoiceResourcePool.claims(guild);List<Map<String,Object>> result=new ArrayList<>();
        for(var original:view(guild)){
            Map<String,Object> row=new LinkedHashMap<>(original);String bot=original.get("id").toString();
            var claim=claims.stream().filter(c->c.botId().equals(bot)).findFirst().orElse(null);
            var identity=configuredIdentities().stream().filter(j->j.getSelfUser().getId().equals(bot)).findFirst().orElse(null);var worker=identity==null?null:identity.getGuildById(guild);
            row.put("avatarUrl",identity==null?"":identity.getSelfUser().getEffectiveAvatarUrl());
            var channel=worker==null?null:worker.getAudioManager().getConnectedChannel();
            row.put("usage",claim==null?(channel==null?"":"voice"):claim.owner().startsWith("music:")?"music":claim.owner().startsWith("federation:")?"federation":"relay");
            var visible=channel==null?null:viewer.getGuild().getVoiceChannelById(channel.getId());boolean canView=visible!=null&&viewer.hasPermission(visible,Permission.VIEW_CHANNEL);
            row.put("channelId",canView?channel.getId():"");row.put("channelName",canView?channel.getName():channel==null?"":"Private channel");result.add(row);
        }return result;
    }
}
