package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.dbutils.VCManUserDefaultsUtils;
import dev.coolbot.bot.db.dbutils.VoiceChannelUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.db.objects.VCManChannel;
import dev.coolbot.bot.db.objects.VCManUserDefaults;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.managers.GuildDebouncedEmbeds;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.interactions.commands.vc.VCCommandSupport;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.VCManagerRouteSupport;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.GuildVoiceState;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.unions.AudioChannelUnion;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import org.jetbrains.annotations.NotNull;

import java.awt.*;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.*;
import java.util.stream.Collectors;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class VoiceChannelListener extends CBGenericListener {

    private static final List<String> ignoredActivities = List.of("Custom Status", "Spotify", "Hang Status", "/help");

    public static void updateActivityList(Guild guild, String channelID) {
        try {
            VCManChannel vcManChannel = VoiceChannelUtils.findVoiceChannelByID(channelID);
            if (vcManChannel == null || vcManChannel.isCustomName()) {
                return;
            }
            String currentActivity = vcManChannel.getActivity();

            List<Member> memberList = new ArrayList<>();
            for (String userID : vcManChannel.getUserList()) {
                Member member = guild.getMemberById(userID);
                if (member != null) {
                    memberList.add(member);
                }
            }
            if (memberList.isEmpty()) {
                return;
            }

            Map<String, Integer> activityMap = new HashMap<>();

            for (Member member : memberList) {
                if (member.getUser().isBot()) {
                    continue;
                }
                List<Activity> activityList = member.getActivities();
                if (activityList.isEmpty()) {
                } else {
                    for (Activity activity : activityList) {

                        if (ignoredActivities.contains(activity.getName()) || activity.getType() != Activity.ActivityType.PLAYING) {
                            continue;
                        }
                        if (!activityMap.containsKey(activity.getName())) {
                            activityMap.put(activity.getName(), 1);
                        } else {
                            activityMap.put(activity.getName(), activityMap.get(activity.getName()) + 1);
                        }
                    }
                }
            }

            String highestActivity = null;
            int highestActivityCount = 0;
            for (String activity : activityMap.keySet()) {
                if (activityMap.get(activity) >= highestActivityCount) {
                    highestActivity = activity;
                    highestActivityCount = activityMap.get(activity);
                }
            }
            if (currentActivity == null) {
                currentActivity = "null";
            }
            if (!currentActivity.equalsIgnoreCase(highestActivity)) {
                vcManChannel.setActivity(highestActivity);

                String newName = "";
                if (highestActivity != null) {
                    newName = "Playing " + highestActivity;
                } else {
                    newName = memberList.get(0).getEffectiveName();
                }

                vcManChannel.setName(newName).updateSelf();
            }
        } catch (Exception e) {
            logStackTrace(e, guild, "VCMan - Activity Update Check");
        }
    }

    public static void updateChannelName(Guild guild, String channelID) {
        VCManChannel channel = VoiceChannelUtils.findVoiceChannelByID(channelID);
        if (channel == null) {
            return;
        }
        VoiceChannel voiceChannel = guild.getVoiceChannelById(channel.getSnowflakeID());
        if (voiceChannel == null) {
            return;
        }
        if (!voiceChannel.getName().equals(channel.getName())) {
            voiceChannel.getManager().setName(channel.getName())
                    .queue(complete -> Log.info(String.format("Updated voice channel %s, new name: %s | %s",
                            channel.getSnowflakeID(), channel.getName(), Log.guildContext(guild))));
        }
    }


    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        try {
            Guild guild = event.getGuild();
            AudioChannelUnion channelJoined = event.getChannelJoined();
            AudioChannelUnion channelLeft = event.getChannelLeft();
            Member member = event.getMember();

            String guildID = guild.getId();
            GuildConfig gc = GuildsUtils.findGuildByID(guildID);
            String memberID = member.getId();
            // Relay helpers must not pin a managed temporary channel after the last human leaves.
            if(channelLeft!=null && !member.getUser().isBot() && channelLeft.getMembers().stream().noneMatch(m->!m.getUser().isBot())
                    && VoiceChannelUtils.isVoiceChannelInDBByID(channelLeft.getId())) {
                dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.channelVacated(guildID,channelLeft.getId());
            }
            Set<String> configChannelIds = new HashSet<>(VCManagerRouteSupport.getManagedJoinChannelIds(gc));

            // If we left a channel
            if (event.getChannelLeft() != null) {

                if (gc.getFeature(GuildFeatureType.VOICETIMELINE).isEnabled() && !configChannelIds.contains(channelLeft.getId())) {
                    Optional<VCTimelineChannel> timelineByID = DBUtils.findTimelineByID(channelLeft.getId());
                    VCTimelineChannel timeline;
                    Map<String, Object> storage = gc.getStorage("timeline-ignored");
                    boolean ignored = false;
                    try {
                        Object o = storage.get(channelLeft.getId());
                        if(o != null){
                            ignored = true;
                        }
                    } catch (Exception ignored1){}
                    if(!ignored){
                        timeline = timelineByID.orElseGet(() -> new VCTimelineChannel(channelLeft.getId(), channelLeft.getName(), guildID));
                        if(!channelLeft.getName().equals(timeline.getName())){
                            timeline.updateName(channelLeft.getName());
                        }
                        timeline.addEvent("leave", event.getMember(), ZonedDateTime.now()).updateSelf();
                    }

                }

                // If the bot was the one to leave the channel
                Member selfMember = guild.getSelfMember();
                if(member.getId().equals(selfMember.getId())){
                    if(dev.coolbot.bot.services.coordination.VoiceResourcePool.claims(guild.getId()).stream().noneMatch(c->c.botId().equals(member.getId())&&!c.owner().startsWith("music:")))guild.getAudioManager().setReceivingHandler(null);
                }


                UsersUtils.setTimeLeftVCNowByID(guildID, memberID);
                if (gc.getFeature(GuildFeatureType.VOICELOGGING).isEnabled() && !configChannelIds.contains(channelLeft.getId())) {
                    EmbedBuilder eb = getDefaultLogEB();
                    eb.setTitle(String.format("%s left channel %s (`%s`)", member.getEffectiveName(), channelLeft.getAsMention(), channelLeft.getName()));
                    Long timeJoined = UsersUtils.timeJoinedVCByID(guildID, memberID);
                    Long timeLeft = UsersUtils.timeLeftVCByID(guildID, memberID);
                    eb.setDescription(String.format("Channel ID: `%s`", channelLeft.getId()));
                    eb.addField("Joined at:", String.format("<t:%s:R>", timeJoined / 1000), true);
                    eb.addField("Left at:", String.format("<t:%s:R>", timeLeft / 1000), true);
                    eb.addField("Elapsed time:", GeneralUtils.getUptime(timeLeft - timeJoined), true);
                    eb.setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());
                    String logChannel = gc.getFeature(GuildFeatureType.VOICELOGGING).getOption("channel").getValue();

                    try {
                        if(!logChannel.equals("unknown")){
                            GuildDebouncedEmbeds.enqueue(guild, logChannel, eb.build());
                        }

                    } catch (NullPointerException e) {
                        logStackTrace(e, guild, "Voice Logging");
                    }
                }




                String leftCategoryId = channelLeft.getParentCategoryId();
                if (gc.isVcMan() && VCManagerRouteSupport.isManagedCategory(gc, leftCategoryId)) {


                    if (VoiceChannelUtils.isVoiceChannelInDB(channelLeft.getId())) {
                        VCManChannel vcManChannel = VoiceChannelUtils.findVoiceChannelByID(channelLeft.getId());
                        Set<String> userList = vcManChannel.getUserList();
                        userList.removeIf(userID -> userID.equals(memberID));
                        vcManChannel.setUserList(userList);

                        if (memberID.equals(vcManChannel.getOwnerId())) {
                            Member nextOwner = firstNonBotMember(channelLeft.getMembers());
                            vcManChannel.setOwnerId(nextOwner != null ? nextOwner.getId() : null);
                            if (!vcManChannel.isCustomName() && nextOwner != null && (vcManChannel.getActivity() == null || vcManChannel.getActivity().isBlank())) {
                                vcManChannel.setName(nextOwner.getEffectiveName());
                            }
                        } else if (!vcManChannel.isCustomName() && vcManChannel.getName().equals(member.getEffectiveName()) && !channelLeft.getMembers().isEmpty()) {
                            Member firstRemaining = firstNonBotMember(channelLeft.getMembers());
                            if (firstRemaining != null) {
                                vcManChannel.setName(firstRemaining.getEffectiveName());
                            }
                        }
                        vcManChannel.updateSelf();

                        PlayerManager.getInstance().cleanupChannelIfBotAlone(event.getGuild(), channelLeft.getId());

                        if (event.getChannelLeft().getMembers().isEmpty()) {

                            event.getChannelLeft().delete().queue();
                            VoiceChannelUtils.removeVoiceChannelByID(channelLeft.getId());
                            GuildLogListener.logVCManEvent(guild, channelLeft.getName(), "voice channel deletion", channelLeft.getId());
                            logInfo("[VCManager] Deleting : " + channelLeft.getName() + " in " + guild.getName());
                        }
                    }
                }

                PlayerManager.getInstance().cleanupChannelIfBotAlone(guild, channelLeft.getId());
            }

            // if we joined a channel
            if (channelJoined != null) {

                if (gc.getFeature(GuildFeatureType.VOICETIMELINE).isEnabled() && !configChannelIds.contains(channelJoined.getId())) {
                    Optional<VCTimelineChannel> timelineByID = DBUtils.findTimelineByID(channelJoined.getId());
                    VCTimelineChannel timeline;
                    boolean ignored = false;
                    Map<String, Object> storage = gc.getStorage("timeline-ignored");
                    try {
                        Object o = storage.get(channelJoined.getId());
                        if(o != null){
                            ignored = true;
                        }
                    } catch (Exception ignored1){}
                    if(!ignored){
                        timeline = timelineByID.orElseGet(() -> new VCTimelineChannel(channelJoined.getId(), channelJoined.getName(), guildID));
                        if(!channelJoined.getName().equals(timeline.getName())){
                            timeline.updateName(channelJoined.getName());
                        }
                        timeline.addEvent("join", event.getMember(), ZonedDateTime.now()).updateSelf();
                    }

                }




                UsersUtils.setTimeJoinedVCNowByID(guildID, memberID);
                if (gc.getFeature(GuildFeatureType.VOICELOGGING).isEnabled() && !configChannelIds.contains(channelJoined.getId())) {
                    EmbedBuilder eb = getDefaultLogEB();
                    eb.setTitle(String.format("%s joined channel %s (`%s`)", member.getEffectiveName(), channelJoined.getAsMention(), channelJoined.getName()));
                    Long timeJoined = UsersUtils.timeJoinedVCByID(guildID, memberID);
                    Long timeLeft = UsersUtils.timeLeftVCByID(guildID, memberID);
                    eb.setDescription(String.format("Channel ID: `%s`", channelJoined.getId()));
                    eb.addField("Joined at:", String.format("<t:%s:R>", timeJoined / 1000), true);
                    eb.setAuthor(member.getEffectiveName(), null, member.getEffectiveAvatarUrl());

                    String logChannel = gc.getFeature(GuildFeatureType.VOICELOGGING).getOption("channel").getValue();
                    if(logChannel != null){
                        if(!logChannel.equals("unknown")){
                            try {
                                GuildDebouncedEmbeds.enqueue(guild, logChannel, eb.build());
                            } catch (NullPointerException e) {
                                logStackTrace(e, guild, "Voice Logging");
                            }
                        }

                    }

                }


                String joinedCategoryId = channelJoined.getParentCategoryId();
                if (gc.isVcMan() && VCManagerRouteSupport.isManagedCategory(gc, joinedCategoryId)) {
                    if (VoiceChannelUtils.isVoiceChannelInDB(channelJoined.getId())) {
                        if(member.getUser().isBot())return;
                        VoiceChannelUtils.addUserToVoiceChannelByID(channelJoined.getId(), memberID, parseActivity(member));
                        VCManChannel vcManChannel = VoiceChannelUtils.findVoiceChannelByID(channelJoined.getId());
                        if (vcManChannel != null && (vcManChannel.getOwnerId() == null || vcManChannel.getOwnerId().isBlank())) {
                            vcManChannel.setOwnerId(memberID).updateSelf();
                        }
                        return;
                    }

                    Optional<VCManagerRouteSupport.Route> routeOptional = VCManagerRouteSupport.findRouteByJoinChannel(gc, channelJoined.getId());
                    if (routeOptional.isPresent()) {
                        // Create a new Join to Create
                        VCManagerRouteSupport.Route route = routeOptional.get();
                        Optional<VCManUserDefaults> defaultsOptional = VCManUserDefaultsUtils.findDefaults(guildID, memberID);
                        String activity = parseActivity(member);
                        String vcName = defaultsOptional
                                .filter(VCManUserDefaults::hasDefaultName)
                                .map(defaults -> resolveDefaultName(defaults.getDefaultName(), member, activity))
                                .orElseGet(() -> getVCName(member));
                        Integer userLimit = defaultsOptional
                                .filter(VCManUserDefaults::hasDefaultLimit)
                                .map(VCManUserDefaults::getDefaultLimit)
                                .orElse(null);
                        guild.createVoiceChannel(vcName, guild.getCategoryById(route.categoryId())).queue((e) -> {
                            if (userLimit != null) {
                                e.getManager().setUserLimit(userLimit).queue();
                            }
                            VCCommandSupport.applyManagerRolePermissions(gc, e);
                            guild.moveVoiceMember(member, guild.getVoiceChannelById(e.getId())).queue();
                            GuildLogListener.logVCManEvent(guild, vcName, "voice channel creation", e.getId());
                            VCManChannel managedChannel = new VCManChannel(e.getId(), memberID, vcName, activity, route.joinChannelId(), route.categoryId());
                            if (defaultsOptional.map(VCManUserDefaults::hasDefaultName).orElse(false)) {
                                managedChannel.setCustomName(true);
                            }
                            VoiceChannelUtils.addVoiceChannelToDB(managedChannel);
                        });

                        logInfo("[VCManager] Creating new voice channel named : " + vcName);
                    }
                }

            }
        } catch (Exception e) {
            logStackTrace(e, event.getGuild(), getClass().getSimpleName());
        }
    }

    private String parseActivity(Member member) {
        List<Activity> activityList = member.getActivities();
        if (activityList.isEmpty()) {
            return null;
        }
        for (Activity activity : activityList) {
            if (ignoredActivities.contains(activity.getName()) || activity.getType() != Activity.ActivityType.PLAYING) {
                continue;
            }
            return activity.getName();
        }
        return null;
    }

    private String getVCName(Member member) {
        String activity = parseActivity(member);
        if (activity != null) {
            return "Playing " + activity;
        } else {
            return member.getEffectiveName();
        }
    }

    private String resolveDefaultName(String defaultName, Member member, String activity) {
        String resolvedName = defaultName
                .replace("{user}", member.getEffectiveName())
                .replace("{activity}", activity != null ? activity : member.getEffectiveName());
        return resolvedName.length() > 100 ? resolvedName.substring(0, 100) : resolvedName;
    }

    private static Member firstNonBotMember(List<Member> members) {
        if (members == null) {
            return null;
        }
        return members.stream()
            .filter(Objects::nonNull)
            .filter(currentMember -> !currentMember.getUser().isBot())
            .findFirst()
            .orElse(members.stream().filter(Objects::nonNull).filter(currentMember -> {
                var manager=Bot.guildManagers.get(currentMember.getGuild().getId());
                return manager==null||manager.getAudioWorkerPool().stream().noneMatch(jda->jda.getSelfUser().getId().equals(currentMember.getId()));
            }).findFirst().orElse(null));
    }


    private EmbedBuilder getDefaultLogEB() {
        EmbedBuilder embedBuilder = EmbedUtils.getBuilder();
        embedBuilder.setColor(new Color(80, 150, 80, 255));
        embedBuilder.setTimestamp(ZonedDateTime.now());
        embedBuilder.setFooter("Voice Logging - CoolBot " + dev.coolbot.bot.utils.VersionUtils.getDisplayVersion());
        return embedBuilder;
    }
}
