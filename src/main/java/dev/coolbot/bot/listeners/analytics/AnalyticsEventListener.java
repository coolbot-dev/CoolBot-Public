package dev.coolbot.bot.listeners.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.services.analytics.UserAnalyticsService;
import dev.coolbot.bot.utils.InviteJoinTracker;
import dev.coolbot.bot.db.objects.UserActivitySession;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.entities.channel.unions.AudioChannelUnion;
import net.dv8tion.jda.api.events.guild.member.GuildMemberJoinEvent;
import net.dv8tion.jda.api.events.guild.member.GuildMemberRemoveEvent;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.react.MessageReactionAddEvent;
import net.dv8tion.jda.api.events.user.update.UserUpdateActivitiesEvent;
import net.dv8tion.jda.api.events.user.update.UserUpdateOnlineStatusEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.List;

public class AnalyticsEventListener extends ListenerAdapter {

    private final UserAnalyticsService userService;

    public AnalyticsEventListener(UserAnalyticsService userService) {
        this.userService = userService;
    }

    @Override
    public void onMessageReceived(@NotNull MessageReceivedEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (!event.isFromGuild()) return;
        if (event.getAuthor().isBot()) return;
        Message m = event.getMessage();
        String type = classifyMessage(m);
        if (type == null) return;
        userService.enqueueEvent(event.getAuthor().getId(), event.getGuild().getId(), event.getChannel().getId(), type, Instant.now());
    }

    @Override
    public void onMessageReactionAdd(@NotNull MessageReactionAddEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (!event.isFromGuild()) return;
        if (event.getUser() == null || event.getUser().isBot()) return;
        userService.enqueueEvent(event.getUserId(), event.getGuild().getId(), event.getChannel().getId(), "ReactionAdd", Instant.now());
    }

    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getMember().getUser().isBot()) return;
        net.dv8tion.jda.api.entities.Guild guild = event.getGuild();
        String guildId = guild.getId();
        Member member = event.getMember();

        AudioChannelUnion oldCh = event.getChannelLeft();
        AudioChannelUnion newCh = event.getChannelJoined();
        Instant now = Instant.now();

        GuildManager guildManager = Bot.guildManagers.get(guildId);

        if (oldCh == null && newCh != null) {
            if (isAfkChannel(event, newCh)) {
                return;
            }
            boolean roster = guildManager != null && guildManager.isRosterChannel(newCh.getId());
            AudioChannel joined = newCh;
            if (roster) {
                userService.enqueueRosterVoiceJoin(member, guildId, joined, now);
            } else {
                userService.enqueueStandardVoiceJoin(member, guildId, joined, now);
            }
            userService.recheckAloneForChannel(guild, joined, now);
            return;
        }
        if (oldCh != null && newCh == null) {
            boolean roster = userService.isLiveRosterVoiceSession(member.getId(), guildId, oldCh.getId())
                    || (guildManager != null && guildManager.isRosterChannel(oldCh.getId()));
            if (roster) {
                userService.enqueueRosterVoiceLeave(member.getId(), guildId, oldCh.getId(), now);
            } else {
                userService.enqueueStandardVoiceLeave(member.getId(), guildId, oldCh.getId(), now);
            }
            userService.recheckAloneForChannel(guild, oldCh, now);
            return;
        }
        if (oldCh != null && newCh != null && !oldCh.getId().equals(newCh.getId())) {
            boolean oldRoster = userService.isLiveRosterVoiceSession(member.getId(), guildId, oldCh.getId())
                    || (guildManager != null && guildManager.isRosterChannel(oldCh.getId()));
            boolean newRoster = guildManager != null && guildManager.isRosterChannel(newCh.getId());
            if (oldRoster) {
                userService.enqueueRosterVoiceLeave(member.getId(), guildId, oldCh.getId(), now);
            } else {
                userService.enqueueStandardVoiceLeave(member.getId(), guildId, oldCh.getId(), now);
            }
            userService.recheckAloneForChannel(guild, oldCh, now);
            if (!isAfkChannel(event, newCh)) {
                AudioChannel joined = newCh;
                if (newRoster) {
                    userService.enqueueRosterVoiceJoin(member, guildId, joined, now);
                } else {
                    userService.enqueueStandardVoiceJoin(member, guildId, joined, now);
                }
                userService.recheckAloneForChannel(guild, joined, now);
            }
            return;
        }
        // Same channel: mute/deafen (or alone already updated by another member's event)
        if (oldCh != null) {
            userService.recordVoiceStateChange(member, guild, oldCh.getId(), now);
            userService.recheckAloneForChannel(guild, oldCh, now);
        }
    }

    @Override
    public void onUserUpdateActivities(@NotNull UserUpdateActivitiesEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getGuild() == null) return;
        if (event.getUser().isBot()) return;
        
        String guildId = event.getGuild().getId();
        String userId = event.getUser().getId();
        
        List<net.dv8tion.jda.api.entities.Activity> oldActivities = event.getOldValue();
        List<net.dv8tion.jda.api.entities.Activity> newActivities = event.getNewValue();
        
        
        // Track ended activity sessions
        if (oldActivities != null) {
            for (net.dv8tion.jda.api.entities.Activity oldActivity : oldActivities) {
                // Skip Spotify listening activities and custom status
                if (isSpotifyListeningActivity(oldActivity) || isCustomStatusActivity(oldActivity)) {
                    continue;
                }
                
                boolean stillPresent = newActivities != null && newActivities.stream()
                    .anyMatch(activity -> activity.getName().equals(oldActivity.getName()) && 
                                        activity.getType() == oldActivity.getType());
                
                if (!stillPresent) {
                    // End the activity session
                    userService.endActivitySession(userId, guildId, oldActivity.getName(), oldActivity.getType().name());
                }
            }
        }
        
        // Track started activity sessions
        if (newActivities != null) {
            for (net.dv8tion.jda.api.entities.Activity newActivity : newActivities) {
                // Skip Spotify listening activities and custom status
                if (isSpotifyListeningActivity(newActivity) || isCustomStatusActivity(newActivity)) {
                    continue;
                }
                
                boolean wasPresent = oldActivities != null && oldActivities.stream()
                    .anyMatch(activity -> activity.getName().equals(newActivity.getName()) && 
                                        activity.getType() == newActivity.getType());
                
                if (!wasPresent) {
                    // Start a new activity session
                    UserActivitySession session = UserActivitySession.fromActivity(userId, guildId, newActivity);
                    userService.startActivitySession(session);
                }
            }
        }
    }

    @Override
    public void onUserUpdateOnlineStatus(@NotNull UserUpdateOnlineStatusEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getGuild() == null) return;
        if (event.getUser().isBot()) return;
        
        String guildId = event.getGuild().getId();
        String userId = event.getUser().getId();
        
        // If user goes offline, end all their active activity sessions
        if (event.getNewValue() == net.dv8tion.jda.api.OnlineStatus.OFFLINE) {
            userService.endAllActiveSessions(userId, guildId);
        }
    }

    @Override
    public void onGuildMemberJoin(@NotNull GuildMemberJoinEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getMember().getUser().isBot()) return;
        String guildId = event.getGuild().getId();
        String userId = event.getMember().getId();
        String userName = event.getMember().getEffectiveName();
        Instant now = Instant.now();

        InviteJoinTracker.resolveJoinInvite(event.getGuild(), resolved -> {
            userService.trackGuildMemberJoin(guildId, userId, userName, now, resolved);
            InviteJoinTracker.cacheInvites(event.getGuild());
        });
    }

    @Override
    public void onGuildMemberRemove(@NotNull GuildMemberRemoveEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady) {
            return;
        }
        
        if (event.getMember().getUser().isBot()) return;
        String guildId = event.getGuild().getId();
        String userId = event.getMember().getId();
        String userName = event.getMember().getEffectiveName(); // Get username at time of leave
        Instant now = Instant.now();
        
        // Track member leave for guild analytics
        userService.trackGuildMemberLeave(guildId, userId, userName, now);
    }

    private String classifyMessage(Message m) {
        String content = m.getContentRaw();
        boolean hasAttachment = !m.getAttachments().isEmpty();
        boolean hasMention = !m.getMentions().getUsers().isEmpty() || !m.getMentions().getRoles().isEmpty() || !m.getMentions().getChannels().isEmpty();
        boolean hasLink = content.contains("http://") || content.contains("https://");
        if (hasAttachment || hasMention || hasLink) return "RichMessage";
        if (content.length() >= 20) return "Message";
        if (content.length() > 0) return "BasicMessage";
        return null;
    }
    
    private boolean isSpotifyListeningActivity(net.dv8tion.jda.api.entities.Activity activity) {
        return activity.getType() == net.dv8tion.jda.api.entities.Activity.ActivityType.LISTENING && 
               "Spotify".equalsIgnoreCase(activity.getName());
    }
    
    private boolean isCustomStatusActivity(net.dv8tion.jda.api.entities.Activity activity) {
        return activity.getType() == net.dv8tion.jda.api.entities.Activity.ActivityType.CUSTOM_STATUS;
    }

    private boolean isAfkChannel(GuildVoiceUpdateEvent event, AudioChannelUnion channel) {
        VoiceChannel afkChannel = event.getGuild().getAfkChannel();
        return afkChannel != null && afkChannel.getId().equals(channel.getId());
    }
}

