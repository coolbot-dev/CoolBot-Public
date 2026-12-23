package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.AnalyticsConfig;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.UserActivitySession;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.utils.InviteJoinTracker;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static dev.coolbot.bot.services.analytics.AnalyticsRepository.BucketDelta;

/**
 * Aggregates per-user analytics using per-user queues and periodic flushes.
 */
public class UserAnalyticsService {

    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter HOUR_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH'Z'").withZone(ZoneOffset.UTC);

    private final Map<String, ConcurrentLinkedQueue<Event>> queues = new ConcurrentHashMap<>();
    private final Map<String, ConcurrentLinkedQueue<UserActivitySession>> activitySessionQueues = new ConcurrentHashMap<>();
    private final Map<String, Map<String, UserActivitySession>> activeSessions = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> draining = new ConcurrentHashMap<>();
    /** Current open voice segment per user:guild (standard or roster). */
    private final Map<String, VoiceLiveState> voiceLiveStates = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler;
    private final int flushIntervalSeconds;
    private final int eventsSliceCap;
    private final AnalyticsConfigService configService;

    public UserAnalyticsService(ScheduledExecutorService scheduler, int flushIntervalSeconds, int eventsSliceCap) {
        this(scheduler, flushIntervalSeconds, eventsSliceCap, new AnalyticsConfigService());
    }

    public UserAnalyticsService(ScheduledExecutorService scheduler, int flushIntervalSeconds, int eventsSliceCap, AnalyticsConfigService configService) {
        this.scheduler = scheduler;
        this.flushIntervalSeconds = flushIntervalSeconds;
        this.eventsSliceCap = eventsSliceCap;
        this.configService = configService;
        scheduler.scheduleAtFixedRate(this::flushAll, flushIntervalSeconds, flushIntervalSeconds, TimeUnit.SECONDS);
        
        // Schedule cleanup for stale activity sessions every hour
        scheduler.scheduleAtFixedRate(() -> {
            try {
                cleanupStaleSessions();
                Log.debug("Stale activity sessions cleanup completed");
            } catch (Exception e) {
                Log.error("Error during stale activity sessions cleanup: " + e.getMessage(), e);
            }
        }, 1, 1, TimeUnit.HOURS);
        
        Log.info("UserAnalyticsService initialized with stale sessions cleanup scheduled every hour");
    }

    public void enqueueEvent(String userId, String guildId, String channelId, String type, Instant tsUtc) {
        String key = userId + ":" + guildId;
        // Observability: count incoming events
        try { dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.events", java.util.Map.of("type", type)); } catch (Exception ignored) {}

        // Synthetic / test voice events (no Member): treat entire session as active voice
        if ("VoiceJoin".equals(type)) {
            Instant now = tsUtc.atZone(ZoneOffset.UTC).toInstant();
            String nowIso = now.toString();
            voiceLiveStates.put(key, new VoiceLiveState(channelId, nowIso, false, null, VoicePartition.ACTIVE));
            queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).add(new Event(userId, guildId, channelId, type, tsUtc));
            return;
        }
        if ("VoiceLeave".equals(type)) {
            queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).add(new Event(userId, guildId, channelId, type, tsUtc));
            return;
        }
        if ("RosterVoiceJoin".equals(type)) {
            Instant now = tsUtc.atZone(ZoneOffset.UTC).toInstant();
            String nowIso = now.toString();
            GuildManager gm = dev.coolbot.bot.Bot.guildManagers.get(guildId);
            String rosterId = gm != null ? gm.getRosterIdForChannel(channelId) : null;
            voiceLiveStates.put(key, new VoiceLiveState(channelId, nowIso, true, rosterId, VoicePartition.ACTIVE));
            queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).add(new Event(userId, guildId, channelId, type, tsUtc));
            return;
        }
        if ("RosterVoiceLeave".equals(type)) {
            queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).add(new Event(userId, guildId, channelId, type, tsUtc));
            return;
        }
        queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>())
                .add(new Event(userId, guildId, channelId, type, tsUtc));
        // Optional: trigger immediate flush on large queue
        int queueSize = queues.get(key).size();
        if (queueSize >= 25) {
            flushKeyAsync(key);
        } else if (queueSize > 0) {
        }
    }

    public static int countHumanMembers(AudioChannel channel) {
        if (channel == null) {
            return 0;
        }
        int n = 0;
        for (Member m : channel.getMembers()) {
            if (!m.getUser().isBot()) {
                n++;
            }
        }
        return n;
    }

    public static VoicePartition voicePartitionFor(Member member, AudioChannel channel) {
        if (member == null || channel == null) {
            return VoicePartition.ACTIVE;
        }
        var vs = member.getVoiceState();
        boolean deafMuted = vs != null && (vs.isMuted() || vs.isDeafened());
        boolean alone = countHumanMembers(channel) <= 1;
        return VoicePartition.classify(deafMuted, alone);
    }

    public void enqueueStandardVoiceJoin(Member member, String guildId, AudioChannel channel, Instant tsUtc) {
        if (member == null || member.getUser().isBot() || channel == null) {
            return;
        }
        String userId = member.getId();
        String key = userId + ":" + guildId;
        Instant now = tsUtc.atZone(ZoneOffset.UTC).toInstant();
        String nowIso = now.toString();
        VoicePartition p = voicePartitionFor(member, channel);
        voiceLiveStates.put(key, new VoiceLiveState(channel.getId(), nowIso, false, null, p));
        try {
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.events", java.util.Map.of("type", "VoiceJoin"));
        } catch (Exception ignored) {}
        queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>())
                .add(new Event(userId, guildId, channel.getId(), "VoiceJoin", tsUtc));
    }

    public void enqueueStandardVoiceLeave(String userId, String guildId, String channelId, Instant tsUtc) {
        String key = userId + ":" + guildId;
        try {
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.events", java.util.Map.of("type", "VoiceLeave"));
        } catch (Exception ignored) {}
        VoiceCloseSnapshot closeSnap = captureVoiceCloseSnapshotForLeave(key, channelId);
        queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>())
                .add(new Event(userId, guildId, channelId, "VoiceLeave", tsUtc, null, null, false, closeSnap));
    }

    public void enqueueRosterVoiceJoin(Member member, String guildId, AudioChannel channel, Instant tsUtc) {
        if (member == null || member.getUser().isBot() || channel == null) {
            return;
        }
        String userId = member.getId();
        String key = userId + ":" + guildId;
        Instant now = tsUtc.atZone(ZoneOffset.UTC).toInstant();
        String nowIso = now.toString();
        GuildManager gm = Bot.guildManagers.get(guildId);
        String rosterId = gm != null ? gm.getRosterIdForChannel(channel.getId()) : null;
        VoicePartition p = voicePartitionFor(member, channel);
        voiceLiveStates.put(key, new VoiceLiveState(channel.getId(), nowIso, true, rosterId, p));
        try {
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.events", java.util.Map.of("type", "RosterVoiceJoin"));
        } catch (Exception ignored) {}
        queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>())
                .add(new Event(userId, guildId, channel.getId(), "RosterVoiceJoin", tsUtc));
    }

    public void enqueueRosterVoiceLeave(String userId, String guildId, String channelId, Instant tsUtc) {
        String key = userId + ":" + guildId;
        try {
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.events", java.util.Map.of("type", "RosterVoiceLeave"));
        } catch (Exception ignored) {}
        VoiceCloseSnapshot closeSnap = captureVoiceCloseSnapshotForLeave(key, channelId);
        queues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>())
                .add(new Event(userId, guildId, channelId, "RosterVoiceLeave", tsUtc, null, null, false, closeSnap));
    }

    /**
     * Captures the open voice segment at leave time so a queued join in the same
     * {@link net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent} cannot overwrite
     * {@link #voiceLiveStates} before flush runs.
     */
    private VoiceCloseSnapshot captureVoiceCloseSnapshotForLeave(String queueKey, String channelLeftId) {
        if (channelLeftId == null) {
            return null;
        }
        VoiceLiveState st = voiceLiveStates.get(queueKey);
        if (st == null || !channelLeftId.equals(st.channelId)) {
            return null;
        }
        return new VoiceCloseSnapshot(st.segmentStartIso, st.currentPartition, st.roster, st.rosterId);
    }

    /**
     * After closing a segment using a snapshot, drop {@link #voiceLiveStates} only if it still
     * describes that same segment (disconnect). If a join in the same JDA event already replaced
     * the map, leave it unchanged.
     */
    private void maybeRemoveVoiceLiveStateAfterClose(String queueKey, String closedChannelId, String closedSegmentStartIso) {
        VoiceLiveState cur = voiceLiveStates.get(queueKey);
        if (cur != null
                && closedChannelId != null
                && closedChannelId.equals(cur.channelId)
                && closedSegmentStartIso != null
                && closedSegmentStartIso.equals(cur.segmentStartIso)) {
            voiceLiveStates.remove(queueKey);
        }
    }

    /**
     * Returns true when we have an open roster voice session for this user/channel.
     * This allows leave/move handling to follow live session state even if roster
     * channel registration is temporarily stale.
     */
    public boolean isLiveRosterVoiceSession(String userId, String guildId, String channelId) {
        if (userId == null || guildId == null || channelId == null) {
            return false;
        }
        VoiceLiveState st = voiceLiveStates.get(userId + ":" + guildId);
        return st != null && st.roster && channelId.equals(st.channelId);
    }

    /**
     * Close current segment and open a new one when mute/deaf/alone classification changes (same channel).
     */
    public void recordVoiceStateChange(Member member, Guild guild, String channelId, Instant now) {
        if (member == null || guild == null || member.getUser().isBot()) {
            return;
        }
        String key = member.getId() + ":" + guild.getId();
        VoiceLiveState st = voiceLiveStates.get(key);
        if (st == null || !channelId.equals(st.channelId)) {
            return;
        }
        var guildChannel = guild.getGuildChannelById(channelId);
        if (!(guildChannel instanceof AudioChannel)) {
            return;
        }
        AudioChannel ac = (AudioChannel) guildChannel;
        VoicePartition newP = voicePartitionFor(member, ac);
        if (newP == st.currentPartition) {
            return;
        }
        try {
            Instant segStart = Instant.parse(st.segmentStartIso);
            enqueueVoiceSlice(key, member.getId(), guild.getId(), channelId, segStart, now, st.currentPartition, st.roster);
        } catch (Exception ex) {
            Log.debug("recordVoiceStateChange slice failed: " + ex.getMessage());
        }
        st.segmentStartIso = now.toString();
        st.currentPartition = newP;
        flushKeyAsync(key);
    }

    /**
     * Re-evaluate alone vs active for all humans in a voice channel (e.g. someone else joined).
     */
    public void recheckAloneForChannel(Guild guild, AudioChannel channel, Instant now) {
        if (guild == null || channel == null) {
            return;
        }
        for (Member m : channel.getMembers()) {
            if (m.getUser().isBot()) {
                continue;
            }
            recordVoiceStateChange(m, guild, channel.getId(), now);
        }
    }

    private void enqueueVoiceSlice(String queueKey, String userId, String guildId, String channelId,
            Instant sliceStart, Instant sliceEnd, VoicePartition partition, boolean roster) {
        if (!sliceEnd.isAfter(sliceStart)) {
            return;
        }
        try {
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.events", java.util.Map.of("type", "VoiceSlice"));
        } catch (Exception ignored) {}
        queues.computeIfAbsent(queueKey, k -> new ConcurrentLinkedQueue<>())
                .add(Event.voiceSlice(userId, guildId, channelId, sliceStart, sliceEnd, partition, roster));
    }

    public void startActivitySession(UserActivitySession session) {
        String key = session.getUserId() + ":" + session.getGuildId();
        String sessionKey = session.getActivityName() + ":" + session.getActivityType();
        
        // Store in active sessions map (don't queue yet - wait until it ends)
        activeSessions.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(sessionKey, session);
        
        // Observability: count incoming activity sessions
        try { 
            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.activity_sessions", 
                java.util.Map.of("action", "start", "activity", session.getActivityName())); 
        } catch (Exception ignored) {}
    }

    public void endActivitySession(String userId, String guildId, String activityName, String activityType) {
        String key = userId + ":" + guildId;
        String sessionKey = activityName + ":" + activityType;
        
        Map<String, UserActivitySession> userSessions = activeSessions.get(key);
        if (userSessions != null) {
            UserActivitySession session = userSessions.remove(sessionKey);
            if (session != null) {
                // End the session
                session.endSession();
                
                // Add to queue for processing
                activitySessionQueues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).offer(session);
                
                // Observability: count ended activity sessions
                try { 
                    dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.activity_sessions", 
                        java.util.Map.of("action", "end", "activity", activityName)); 
                } catch (Exception ignored) {}
            }
        }
    }
    
    public void endAllActiveSessions(String userId, String guildId) {
        String key = userId + ":" + guildId;
        Map<String, UserActivitySession> userSessions = activeSessions.get(key);
        if (userSessions != null) {
            // End all active sessions for this user
            for (UserActivitySession session : userSessions.values()) {
                session.endSession();
                // Add to queue for processing
                activitySessionQueues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).offer(session);
                
                // Observability: count ended activity sessions
                try { 
                    dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.activity_sessions", 
                        java.util.Map.of("action", "end_offline", "activity", session.getActivityName())); 
                } catch (Exception ignored) {}
            }
            // Clear all active sessions for this user
            userSessions.clear();
        }
    }

    /**
     * Tracks a member join event for guild analytics (retained after the member leaves).
     */
    public void trackGuildMemberJoin(
            String guildId,
            String userId,
            String userName,
            Instant timestamp,
            InviteJoinTracker.ResolvedInvite invite
    ) {
        try {
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                return;
            }

            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                guildAnalytics = new GuildAnalytics(guildId);
                guildManager.setGuildAnalytics(guildAnalytics);
            }

            GuildAnalytics.MemberEvent joinEvent = memberEventFromInvite(
                    userId,
                    userName,
                    timestamp.toString(),
                    invite
            );

            java.util.concurrent.locks.Lock lock = GuildManager.getAnalyticsLock(guildId);
            lock.lock();
            try {
                java.util.List<GuildAnalytics.MemberEvent> joinEvents = guildAnalytics.getJoinEvents();
                if (joinEvents == null) {
                    joinEvents = new java.util.ArrayList<>();
                    guildAnalytics.setJoinEvents(joinEvents);
                }
                joinEvents.add(joinEvent);

                java.util.Map<String, GuildAnalytics.MemberEvent> attributionByUser =
                        guildAnalytics.getMemberJoinAttributionByUserId();
                if (attributionByUser == null) {
                    attributionByUser = new java.util.HashMap<>();
                    guildAnalytics.setMemberJoinAttributionByUserId(attributionByUser);
                }
                attributionByUser.put(userId, joinEvent);

                guildManager.markGuildDirty();
            } finally {
                lock.unlock();
            }
        } catch (Exception e) {
            Log.error("Failed to track member join for guild " + guildId + ": " + e.getMessage(), e);
        }
    }

    public static GuildAnalytics.MemberEvent memberEventFromInvite(
            String userId,
            String userName,
            String timestamp,
            InviteJoinTracker.ResolvedInvite invite
    ) {
        if (invite == null) {
            return new GuildAnalytics.MemberEvent(userId, userName, timestamp);
        }
        return GuildAnalytics.MemberEvent.forJoin(
                userId,
                userName,
                timestamp,
                invite.code(),
                invite.channelId(),
                invite.channelName(),
                invite.inviterId(),
                invite.inviterName()
        );
    }

    public static GuildAnalytics.MemberEvent getMemberJoinAttribution(GuildManager guildManager, String userId) {
        if (guildManager == null || userId == null) {
            return null;
        }
        GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
        if (guildAnalytics == null || guildAnalytics.getMemberJoinAttributionByUserId() == null) {
            return null;
        }
        return guildAnalytics.getMemberJoinAttributionByUserId().get(userId);
    }

    /**
     * Tracks a member leave event for guild analytics.
     */
    public void trackGuildMemberLeave(String guildId, String userId, String userName, Instant timestamp) {
        try {
            GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) return;
            
            GuildAnalytics guildAnalytics = guildManager.getGuildAnalytics();
            if (guildAnalytics == null) {
                guildAnalytics = new GuildAnalytics(guildId);
                guildManager.setGuildAnalytics(guildAnalytics);
            }
            
            java.util.concurrent.locks.Lock lock = GuildManager.getAnalyticsLock(guildId);
            lock.lock();
            try {
                // Add leave event to list
                java.util.List<GuildAnalytics.MemberEvent> leaveEvents = guildAnalytics.getLeaveEvents();
                if (leaveEvents == null) {
                    leaveEvents = new java.util.ArrayList<>();
                    guildAnalytics.setLeaveEvents(leaveEvents);
                }
                leaveEvents.add(new GuildAnalytics.MemberEvent(userId, userName, timestamp.toString()));
                guildManager.markGuildDirty();
            } finally {
                lock.unlock();
            }
        } catch (Exception e) {
            Log.error("Failed to track member leave for guild " + guildId + ": " + e.getMessage(), e);
        }
    }

    /**
     * Restores voice session state for a guild from cached analytics.
     * Called on startup to rebuild voiceLiveStates from persisted currentVoiceSession.
     * Only restores sessions that started within the last 24 hours to avoid restoring stale sessions.
     */
    public void restoreVoiceSessionStateForGuild(String guildId, Map<String, UserAnalytics> userAnalyticsCache) {
        if (userAnalyticsCache == null || Bot.userAnalyticsService == null) return;
        
        int restoredCount = 0;
        int rosterRestoredCount = 0;
        int skippedStaleCount = 0;
        Instant now = Instant.now();
        Instant cutoff = now.minus(24, ChronoUnit.HOURS);
        
        for (Map.Entry<String, UserAnalytics> entry : userAnalyticsCache.entrySet()) {
            String key = entry.getKey();
            UserAnalytics ua = entry.getValue();
            
            // Restore voice session (regular or roster)
            if (ua.getCurrentVoiceSession() != null) {
                UserAnalytics.VoiceSession vs = ua.getCurrentVoiceSession();
                
                // Check if session is stale (older than 24 hours)
                try {
                    Instant sessionStart = Instant.parse(vs.getStartedAt());
                    if (sessionStart.isBefore(cutoff)) {
                        // Session is stale, skip it
                        skippedStaleCount++;
                        Log.debug("Skipped stale voice session for " + key + " from " + vs.getStartedAt() + " (older than 24 hours)");
                        continue;
                    }
                } catch (Exception e) {
                    // Invalid timestamp, skip this session
                    Log.debug("Skipped voice session with invalid timestamp for " + key + ": " + e.getMessage());
                    skippedStaleCount++;
                    continue;
                }
                
                net.dv8tion.jda.api.entities.Guild jdaGuild = Bot.jda != null ? Bot.jda.getGuildById(guildId) : null;
                Member member = jdaGuild != null ? jdaGuild.getMemberById(ua.getUserId()) : null;
                var gch = jdaGuild != null ? jdaGuild.getGuildChannelById(vs.getChannelId()) : null;
                VoicePartition partition = VoicePartition.ACTIVE;
                if (member != null && gch instanceof AudioChannel) {
                    partition = voicePartitionFor(member, (AudioChannel) gch);
                }
                boolean roster = vs.getRosterId() != null && !vs.getRosterId().isEmpty();
                String rosterId = roster ? vs.getRosterId() : null;
                voiceLiveStates.put(key, new VoiceLiveState(vs.getChannelId(), vs.getStartedAt(), roster, rosterId, partition));
                if (roster) {
                    rosterRestoredCount++;
                    Log.debug("Restored roster voice session for " + key + " from " + vs.getStartedAt());
                } else {
                    restoredCount++;
                    Log.debug("Restored regular voice session for " + key + " from " + vs.getStartedAt());
                }
            }
        }
        
        if (restoredCount > 0 || rosterRestoredCount > 0 || skippedStaleCount > 0) {
            Log.info("Restored " + restoredCount + " regular and " + rosterRestoredCount + " roster voice sessions for guild " + guildId + 
                     (skippedStaleCount > 0 ? " (skipped " + skippedStaleCount + " stale sessions)" : ""));
        }
    }

    public void flushAllNow() {
        flushAll();
    }
    
    public void cleanupStaleSessions() {
        // Clean up sessions that have been active for more than 24 hours
        // This is a safety net in case we miss some end events
        java.time.Instant cutoff = java.time.Instant.now().minus(24, java.time.temporal.ChronoUnit.HOURS);
        
        for (Map.Entry<String, Map<String, UserActivitySession>> userEntry : activeSessions.entrySet()) {
            String key = userEntry.getKey();
            Map<String, UserActivitySession> userSessions = userEntry.getValue();
            
            List<String> sessionsToRemove = new ArrayList<>();
            for (Map.Entry<String, UserActivitySession> sessionEntry : userSessions.entrySet()) {
                UserActivitySession session = sessionEntry.getValue();
                try {
                    java.time.Instant startTime = java.time.Instant.parse(session.getStartTime());
                    if (startTime.isBefore(cutoff)) {
                        // Session has been active too long, end it
                        session.endSession();
                        activitySessionQueues.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>()).offer(session);
                        sessionsToRemove.add(sessionEntry.getKey());
                        
                        // Observability: count stale sessions
                        try { 
                            dev.coolbot.bot.managers.MetricsManager.incrementCounter("analytics.activity_sessions", 
                                java.util.Map.of("action", "end_stale", "activity", session.getActivityName())); 
                        } catch (Exception ignored) {}
                    }
                } catch (Exception e) {
                    // Invalid timestamp, remove the session
                    sessionsToRemove.add(sessionEntry.getKey());
                }
            }
            
            // Remove stale sessions
            for (String sessionKey : sessionsToRemove) {
                userSessions.remove(sessionKey);
            }
        }
    }

    private void flushAll() {
        for (String key : queues.keySet()) {
            int queueSize = queues.get(key).size();
            if (queueSize > 0) {
            }
            flushKeyAsync(key);
        }
        for (String key : activitySessionQueues.keySet()) {
            flushActivitySessionsAsync(key);
        }
    }

    private void flushKeyAsync(String key) {
        draining.computeIfAbsent(key, k -> new AtomicBoolean(false));
        if (!draining.get(key).compareAndSet(false, true)) return; // already draining
        scheduler.execute(() -> {
            try {
                flushKey(key);
            } catch (Exception e) {
                Log.error("Flush failed for " + key + ": " + e.getMessage(), e);
            } finally {
                draining.get(key).set(false);
            }
        });
    }

    private void flushActivitySessionsAsync(String key) {
        draining.computeIfAbsent(key, k -> new AtomicBoolean(false));
        if (!draining.get(key).compareAndSet(false, true)) return; // already draining
        scheduler.execute(() -> {
            try {
                flushActivitySessions(key);
            } catch (Exception e) {
                Log.error("Activity sessions flush failed for " + key + ": " + e.getMessage(), e);
            } finally {
                draining.get(key).set(false);
            }
        });
    }

    private void flushKey(String key) {
        ConcurrentLinkedQueue<Event> q = queues.get(key);
        if (q == null || q.isEmpty()) return;

        long tStart = System.nanoTime();
        List<Event> batch = new ArrayList<>();
        Event e;
        while ((e = q.poll()) != null && batch.size() < 200) {
            batch.add(e);
        }
        if (batch.isEmpty()) return;


        // Consolidate batch into deltas
        String userId = batch.get(0).userId;
        String guildId = batch.get(0).guildId;
        Instant now = Instant.now();
        String nowIso = now.toString();
        AnalyticsConfig cfg = configService.get(guildId);
        String eventsCutoffIso = now.minusSeconds(3600L * cfg.getRetentionRawEventHours()).toString();

        Map<String, BucketDelta> dayIncs = new ConcurrentHashMap<>();
        Map<String, BucketDelta> hourIncs = new ConcurrentHashMap<>();
        
        // Calculate cutoff date for engagement score calculation using configured retention window
        java.time.LocalDate cutoffDate = java.time.ZonedDateTime.ofInstant(now, ZoneOffset.UTC).toLocalDate().minusDays(cfg.getRetentionWindowDays());
        
        // SPARSE BUCKETS: No pre-population of empty buckets
        // Buckets are created on-demand via computeIfAbsent() when events occur
        // Voice sessions work correctly because incVoice() creates BucketDelta entries
        
        int[] histogram = null;
        Integer mostActiveHour = null;
        List<UserAnalytics.EventEntry> newEvents = new ArrayList<>();
        
        // Track voice session state changes
        UserAnalytics.VoiceSession newVoiceSession = null;
        boolean clearVoiceSession = false;
        
        // Track roster sessions for attendedRosters list
        List<UserAnalytics.RosterSessionEntry> newRosterSessions = new ArrayList<>();

        for (Event ev : batch) {
            String evDay = DAY_FMT.format(ev.ts);
            String evHour = HOUR_FMT.format(ev.ts);

            if (ev.isRecent(now) && !"__VoiceSlice__".equals(ev.type)) {
                newEvents.add(new UserAnalytics.EventEntry(ev.type, ev.channelId, ev.ts.toString()));
            } else {
                // if not recent, use hourly/day increments only
            }

            switch (ev.type) {
                case "BasicMessage": inc(dayIncs, evDay, b -> b.basic++); inc(hourIncs, evHour, b -> b.basic++); break;
                case "Message":      inc(dayIncs, evDay, b -> b.msg++);   inc(hourIncs, evHour, b -> b.msg++);   break;
                case "RichMessage":  inc(dayIncs, evDay, b -> b.rich++);  inc(hourIncs, evHour, b -> b.rich++);  break;
                case "ReactionAdd":  inc(dayIncs, evDay, b -> b.reactions++); inc(hourIncs, evHour, b -> b.reactions++); break;
                case "VoiceJoin":
                    VoiceLiveState liveJoin = voiceLiveStates.get(key);
                    if (liveJoin != null && !liveJoin.roster) {
                        newVoiceSession = new UserAnalytics.VoiceSession(ev.channelId, ev.ts.toString());
                        clearVoiceSession = false;
                    }
                    break;
                case "VoiceLeave": {
                    if (ev.voiceCloseSnapshot != null) {
                        VoiceCloseSnapshot snap = ev.voiceCloseSnapshot;
                        try {
                            addVoiceSliceToBucketMaps(hourIncs, dayIncs, Instant.parse(snap.segmentStartIso), ev.ts,
                                    snap.partition, snap.roster);
                        } catch (Exception ex) {
                            Log.debug("Failed to calculate voice duration: " + ex.getMessage());
                        }
                        maybeRemoveVoiceLiveStateAfterClose(key, ev.channelId, snap.segmentStartIso);
                    } else {
                        VoiceLiveState stdLeave = voiceLiveStates.remove(key);
                        if (stdLeave != null) {
                            try {
                                addVoiceSliceToBucketMaps(hourIncs, dayIncs, Instant.parse(stdLeave.segmentStartIso), ev.ts,
                                        stdLeave.currentPartition, stdLeave.roster);
                            } catch (Exception ex) {
                                Log.debug("Failed to calculate voice duration: " + ex.getMessage());
                            }
                        }
                    }
                    newVoiceSession = null;
                    clearVoiceSession = true;
                    break;
                }
                case "RosterVoiceJoin": {
                    VoiceLiveState rj = voiceLiveStates.get(key);
                    if (rj != null && rj.roster) {
                        String rid = rj.rosterId;
                        newVoiceSession = new UserAnalytics.VoiceSession(ev.channelId, ev.ts.toString(),
                                (rid != null && !rid.isEmpty()) ? rid : null);
                        clearVoiceSession = false;
                    }
                    break;
                }
                case "RosterVoiceLeave": {
                    if (ev.voiceCloseSnapshot != null) {
                        VoiceCloseSnapshot snap = ev.voiceCloseSnapshot;
                        try {
                            Instant startTime = Instant.parse(snap.segmentStartIso);
                            long durationSeconds = Duration.between(startTime, ev.ts).getSeconds();
                            if (durationSeconds > 0) {
                                addVoiceSliceToBucketMaps(hourIncs, dayIncs, startTime, ev.ts,
                                        snap.partition, snap.roster);
                            }
                            String rosterIdForEntry = snap.rosterId != null ? snap.rosterId : "";
                            if (snap.roster && !rosterIdForEntry.isEmpty()) {
                                String rosterStartTimeIso = null;
                                String rosterEndTimeIso = null;
                                java.util.Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterIdForEntry)
                                        .or(() -> DBUtils.findArchiveRosterByID(rosterIdForEntry));
                                if (rosterOpt.isPresent()) {
                                    long startMs = rosterOpt.get().getStartTimeMs();
                                    rosterStartTimeIso = Instant.ofEpochMilli(startMs).toString();
                                }
                                newRosterSessions.add(new UserAnalytics.RosterSessionEntry(
                                        rosterIdForEntry,
                                        rosterStartTimeIso,
                                        rosterEndTimeIso,
                                        snap.segmentStartIso,
                                        ev.ts.toString(),
                                        durationSeconds
                                ));
                            }
                        } catch (Exception ex) {
                            Log.debug("Failed to calculate roster voice duration: " + ex.getMessage());
                        }
                        maybeRemoveVoiceLiveStateAfterClose(key, ev.channelId, snap.segmentStartIso);
                    } else {
                        VoiceLiveState rosterLeave = voiceLiveStates.remove(key);
                        if (rosterLeave != null) {
                            try {
                                Instant startTime = Instant.parse(rosterLeave.segmentStartIso);
                                long durationSeconds = Duration.between(startTime, ev.ts).getSeconds();
                                if (durationSeconds > 0) {
                                    addVoiceSliceToBucketMaps(hourIncs, dayIncs, startTime, ev.ts,
                                            rosterLeave.currentPartition, rosterLeave.roster);
                                }
                                String rosterIdForEntry = rosterLeave.rosterId != null ? rosterLeave.rosterId : "";
                                if (rosterLeave.roster && !rosterIdForEntry.isEmpty()) {
                                    String rosterStartTimeIso = null;
                                    String rosterEndTimeIso = null;
                                    java.util.Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterIdForEntry)
                                            .or(() -> DBUtils.findArchiveRosterByID(rosterIdForEntry));
                                    if (rosterOpt.isPresent()) {
                                        long startMs = rosterOpt.get().getStartTimeMs();
                                        rosterStartTimeIso = Instant.ofEpochMilli(startMs).toString();
                                    }
                                    newRosterSessions.add(new UserAnalytics.RosterSessionEntry(
                                            rosterIdForEntry,
                                            rosterStartTimeIso,
                                            rosterEndTimeIso,
                                            rosterLeave.segmentStartIso,
                                            ev.ts.toString(),
                                            durationSeconds
                                    ));
                                }
                            } catch (Exception ex) {
                                Log.debug("Failed to calculate roster voice duration: " + ex.getMessage());
                            }
                        }
                    }
                    newVoiceSession = null;
                    clearVoiceSession = true;
                    break;
                }
                case "__VoiceSlice__":
                    if (ev.sliceStart != null && ev.slicePartition != null) {
                        addVoiceSliceToBucketMaps(hourIncs, dayIncs, ev.sliceStart, ev.ts,
                                ev.slicePartition, ev.sliceRoster);
                    }
                    break;
                default: break;
            }
        }

        // Get cached UserAnalytics to compute histogram and derived metrics
        dev.coolbot.bot.db.objects.UserAnalytics cachedUa = null;
        dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
        if (guildManager != null) {
            cachedUa = guildManager.getUserAnalytics(userId);
        }
        
        Map<Integer, Integer> currentHistogram = new HashMap<>();
        
        // Initialize with zeros for all hours
        for (int i = 0; i < 24; i++) {
            currentHistogram.put(i, 0);
        }
        
        // Load existing histogram from cache
        if (cachedUa != null) {
            int[] existingHistogram = cachedUa.getHourHistogram();
            if (existingHistogram != null && existingHistogram.length == 24) {
                for (int i = 0; i < 24; i++) {
                    currentHistogram.put(i, existingHistogram[i]);
                }
            }
        }
        
        // Add batch contributions to histogram
        for (Event ev : batch) {
            String t = ev.type;
            if ("__VoiceSlice__".equals(t)) {
                continue;
            }
            if ("BasicMessage".equals(t) || "Message".equals(t) || "RichMessage".equals(t)) {
                int hour = java.time.ZonedDateTime.ofInstant(ev.ts, ZoneOffset.UTC).getHour();
                currentHistogram.put(hour, currentHistogram.get(hour) + 1);
            }
        }
        
        // Convert Map to int[] for compatibility with existing code
        int[] histogramArray = new int[24];
        for (int i = 0; i < 24; i++) {
            histogramArray[i] = currentHistogram.get(i);
        }
        histogram = histogramArray;
        // mostActiveHour
        int maxIdx = 0; int maxVal = 0;
        for (int i = 0; i < 24; i++) { if (histogram[i] > maxVal) { maxVal = histogram[i]; maxIdx = i; } }
        mostActiveHour = maxIdx;

        // Compute raw totals for configured retention window (no recency weighting, no active day thresholds)
        // cutoffDate and today are already defined above
        long totalBasic = 0, totalMsg = 0, totalRich = 0, totalReactions = 0;
        long totalConnectedVoiceSeconds = 0;
        AnalyticsCalculator.VoiceScoreTotals voiceTotals = new AnalyticsCalculator.VoiceScoreTotals();
        int daysWithData = 0;
        
        // SPARSE BUCKETS: No longer ensuring all time periods have buckets
        // Buckets are created on-demand when events occur
        
        // Process daily buckets for messages and reactions from cache
        if (cachedUa != null) {
            Map<String, UserAnalytics.BucketCounts> daily = cachedUa.getDailyBuckets();
            if (daily != null) {
                for (Map.Entry<String, UserAnalytics.BucketCounts> entry : daily.entrySet()) {
                    String k = entry.getKey();
                    UserAnalytics.BucketCounts counts = entry.getValue();
                    if (counts == null) continue;
                    
                    try {
                        java.time.LocalDate d = java.time.LocalDate.parse(k);
                        if (d.isBefore(cutoffDate)) continue;
                        totalBasic += counts.getBasic();
                        totalMsg += counts.getMsg();
                        totalRich += counts.getRich();
                        totalReactions += counts.getReactions();
                        // Voice seconds from daily buckets are used for totals, but hourly is more accurate
                        if (counts.getBasic() > 0 || counts.getMsg() > 0 || counts.getRich() > 0 || counts.getReactions() > 0
                                || counts.getTotalStandardVoiceSeconds() > 0 || counts.getTotalRosterVoiceSeconds() > 0) {
                            daysWithData++;
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        
        // Add current batch contributions to totals from daily buckets
        for (Map.Entry<String, BucketDelta> entry : dayIncs.entrySet()) {
            String dayKey = entry.getKey();
            BucketDelta delta = entry.getValue();
            
            try {
                java.time.LocalDate d = java.time.LocalDate.parse(dayKey);
                if (d.isBefore(cutoffDate)) continue;
                
                totalBasic += delta.basic;
                totalMsg += delta.msg;
                totalRich += delta.rich;
                totalReactions += delta.reactions;
                // Voice seconds are processed from hourly buckets only (more accurate) - do NOT add here
                if (delta.basic > 0 || delta.msg > 0 || delta.rich > 0 || delta.reactions > 0 || voiceDeltaNonZero(delta)) {
                    daysWithData++;
                }
            } catch (Exception ignored) {}
        }
        
        // Process hourly buckets for voice seconds (more accurate than daily buckets) from cache
        if (cachedUa != null) {
            Map<String, UserAnalytics.BucketCounts> hourly = cachedUa.getHourlyBuckets();
            if (hourly != null) {
                for (Map.Entry<String, UserAnalytics.BucketCounts> entry : hourly.entrySet()) {
                    String hk = entry.getKey();
                    UserAnalytics.BucketCounts counts = entry.getValue();
                    if (counts == null) continue;
                    
                    try {
                        java.time.ZonedDateTime h = java.time.ZonedDateTime.parse(hk.replace("Z", ":00Z"));
                        java.time.LocalDate hDate = h.toLocalDate();
                        if (hDate.isBefore(cutoffDate)) continue;
                        
                        AnalyticsCalculator.accumulateVoiceTotalsForScore(counts, voiceTotals);
                        totalConnectedVoiceSeconds += counts.getTotalStandardVoiceSeconds() + counts.getTotalRosterVoiceSeconds();
                    } catch (Exception ignored) {}
                }
            }
        }
        
        // Add current batch voice seconds from hourly increments
        for (Map.Entry<String, BucketDelta> entry : hourIncs.entrySet()) {
            String hourKey = entry.getKey();
            BucketDelta delta = entry.getValue();
            if (!voiceDeltaNonZero(delta)) continue;
            
            try {
                java.time.ZonedDateTime h = java.time.ZonedDateTime.parse(hourKey.replace("Z", ":00Z"));
                java.time.LocalDate hDate = h.toLocalDate();
                if (hDate.isBefore(cutoffDate)) continue;
                
                UserAnalytics.BucketCounts synth = deltaToBucketCounts(delta);
                AnalyticsCalculator.accumulateVoiceTotalsForScore(synth, voiceTotals);
                totalConnectedVoiceSeconds += synth.getTotalStandardVoiceSeconds() + synth.getTotalRosterVoiceSeconds();
            } catch (Exception ignored) {}
        }
        
        // Calculate simple averages
        int actualDays = Math.max(daysWithData, 1);
        double avgMessagesPerDay = (totalBasic + totalMsg + totalRich) / (double) actualDays;
        double avgVoiceMinutesPerDay = (totalConnectedVoiceSeconds / 60.0) / (double) actualDays;
        double consistencyPercent = 0.0; // No longer calculating this

        
        // Calculate total points using raw counts
        double totalPoints = AnalyticsCalculator.computeEngagementScoreRaw(
                cfg, totalBasic, totalMsg, totalRich, totalReactions, voiceTotals, consistencyPercent, 0.0, null, null);

        
        // Update cached UserAnalytics instead of calling AnalyticsRepository
        updateCachedUserAnalytics(key, userId, guildId, nowIso, dayIncs, hourIncs, newEvents, 
            eventsCutoffIso, eventsSliceCap, histogram, mostActiveHour, avgMessagesPerDay, 
            avgVoiceMinutesPerDay, consistencyPercent, totalPoints, newVoiceSession, clearVoiceSession, 
            newRosterSessions);


        long durMs = (System.nanoTime() - tStart) / 1_000_000;
        try {
            dev.coolbot.bot.managers.MetricsManager.recordTimer("analytics.flush_time_ms", java.util.Map.of("status", "ok"), durMs);
            dev.coolbot.bot.managers.MetricsManager.setGauge("analytics.queue.size", queues.getOrDefault(key, new java.util.concurrent.ConcurrentLinkedQueue<>()).size());
        } catch (Exception ignored) {}
    }

    /**
     * Updates cached UserAnalytics instead of calling AnalyticsRepository.
     * This is the new path that modifies cached objects in GuildManager.
     */
    private void updateCachedUserAnalytics(String key, String userId, String guildId, String nowIso,
            Map<String, BucketDelta> dayIncs, Map<String, BucketDelta> hourIncs, List<UserAnalytics.EventEntry> newEvents,
            String eventsCutoffIso, int eventsSliceCap, int[] histogram, Integer mostActiveHour,
            Double avgMessagesPerDay, Double avgVoiceMinutesPerDay, Double consistencyPercent, Double score,
            UserAnalytics.VoiceSession newVoiceSession, boolean clearVoiceSession,
            List<UserAnalytics.RosterSessionEntry> newRosterSessions) {
        try {
            // Get GuildManager for this guild
            if (Bot.guildManagers == null) {
                Log.error("Bot.guildManagers is null");
                return;
            }
            
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                Log.error("GuildManager not found for guild " + guildId);
                return;
            }
            
            // Get or create UserAnalytics from cache
            dev.coolbot.bot.db.objects.UserAnalytics ua = guildManager.getOrCreateUserAnalytics(userId);
            
            // Acquire lock for this user
            java.util.concurrent.locks.Lock lock = dev.coolbot.bot.managers.GuildManager.getAnalyticsLock(key);
            lock.lock();
            try {
                // Apply daily bucket increments
                for (Map.Entry<String, BucketDelta> entry : dayIncs.entrySet()) {
                    String dayKey = entry.getKey();
                    BucketDelta delta = entry.getValue();
                    UserAnalytics.BucketCounts counts = ua.getDailyBuckets().computeIfAbsent(dayKey, 
                        k -> new UserAnalytics.BucketCounts());
                    counts.setBasic(counts.getBasic() + delta.basic);
                    counts.setMsg(counts.getMsg() + delta.msg);
                    counts.setRich(counts.getRich() + delta.rich);
                    counts.setReactions(counts.getReactions() + delta.reactions);
                    counts.setVoiceSeconds(counts.getVoiceSeconds() + delta.voiceSeconds);
                    counts.setRosterVoiceSeconds(counts.getRosterVoiceSeconds() + delta.rosterVoiceSeconds);
                    counts.setVoiceDeafMutedSeconds(counts.getVoiceDeafMutedSeconds() + delta.voiceDeafMutedSeconds);
                    counts.setVoiceAloneSeconds(counts.getVoiceAloneSeconds() + delta.voiceAloneSeconds);
                    counts.setRosterVoiceDeafMutedSeconds(counts.getRosterVoiceDeafMutedSeconds() + delta.rosterVoiceDeafMutedSeconds);
                    counts.setRosterVoiceAloneSeconds(counts.getRosterVoiceAloneSeconds() + delta.rosterVoiceAloneSeconds);
                }
                
                // Apply hourly bucket increments
                for (Map.Entry<String, BucketDelta> entry : hourIncs.entrySet()) {
                    String hourKey = entry.getKey();
                    BucketDelta delta = entry.getValue();
                    UserAnalytics.BucketCounts counts = ua.getHourlyBuckets().computeIfAbsent(hourKey, 
                        k -> new UserAnalytics.BucketCounts());
                    counts.setBasic(counts.getBasic() + delta.basic);
                    counts.setMsg(counts.getMsg() + delta.msg);
                    counts.setRich(counts.getRich() + delta.rich);
                    counts.setReactions(counts.getReactions() + delta.reactions);
                    counts.setVoiceSeconds(counts.getVoiceSeconds() + delta.voiceSeconds);
                    counts.setRosterVoiceSeconds(counts.getRosterVoiceSeconds() + delta.rosterVoiceSeconds);
                    counts.setVoiceDeafMutedSeconds(counts.getVoiceDeafMutedSeconds() + delta.voiceDeafMutedSeconds);
                    counts.setVoiceAloneSeconds(counts.getVoiceAloneSeconds() + delta.voiceAloneSeconds);
                    counts.setRosterVoiceDeafMutedSeconds(counts.getRosterVoiceDeafMutedSeconds() + delta.rosterVoiceDeafMutedSeconds);
                    counts.setRosterVoiceAloneSeconds(counts.getRosterVoiceAloneSeconds() + delta.rosterVoiceAloneSeconds);
                }
                
                // Add new events
                if (newEvents != null && !newEvents.isEmpty()) {
                    List<UserAnalytics.EventEntry> eventsRecent = ua.getEventsRecent();
                    if (eventsRecent == null) {
                        eventsRecent = new java.util.ArrayList<>();
                        ua.setEventsRecent(eventsRecent);
                    }
                    eventsRecent.addAll(newEvents);
                    // Keep only recent events (cap)
                    if (eventsRecent.size() > eventsSliceCap) {
                        eventsRecent.subList(0, eventsRecent.size() - eventsSliceCap).clear();
                    }
                }
                
                // Apply derived metrics
                if (histogram != null) {
                    ua.setHourHistogram(histogram);
                }
                if (mostActiveHour != null) {
                    ua.setMostActiveHour(mostActiveHour);
                }
                if (avgMessagesPerDay != null) {
                    ua.setAvgMessagesPerDay(avgMessagesPerDay);
                }
                if (avgVoiceMinutesPerDay != null) {
                    ua.setAvgVoiceMinutesPerDay(avgVoiceMinutesPerDay);
                }
                if (consistencyPercent != null) {
                    ua.setConsistencyPercent(consistencyPercent);
                }
                if (score != null) {
                    ua.setEngagementScore(score);
                }
                
                // Update voice session state
                if (clearVoiceSession) {
                    ua.setCurrentVoiceSession(null);
                } else if (newVoiceSession != null) {
                    ua.setCurrentVoiceSession(newVoiceSession);
                }
                
                // Add roster sessions
                if (newRosterSessions != null && !newRosterSessions.isEmpty()) {
                    if (ua.getAttendedRosters() == null) {
                        ua.setAttendedRosters(new java.util.ArrayList<>());
                    }
                    ua.getAttendedRosters().addAll(newRosterSessions);
                }
                
                // Update lastUpdated
                ua.setLastUpdated(nowIso);
                
                // Purge old events
                if (eventsCutoffIso != null) {
                    ua.getEventsRecent().removeIf(event -> event.getTimestamp().compareTo(eventsCutoffIso) < 0);
                }
                
                // Mark as dirty for flush scheduler
                guildManager.markUserDirty(userId);
                
            } finally {
                lock.unlock();
            }
            
        } catch (Exception e) {
            Log.error("Failed to update cached UserAnalytics for " + key + ": " + e.getMessage(), e);
        }
    }

    private static void inc(Map<String, BucketDelta> map, String key, Consumer<BucketDelta> mut) {
        BucketDelta b = map.get(key);
        if (b == null) { b = new BucketDelta(); map.put(key, b); }
        mut.accept(b);
    }

    private static boolean voiceDeltaNonZero(BucketDelta d) {
        return d.voiceSeconds != 0 || d.rosterVoiceSeconds != 0
                || d.voiceDeafMutedSeconds != 0 || d.voiceAloneSeconds != 0
                || d.rosterVoiceDeafMutedSeconds != 0 || d.rosterVoiceAloneSeconds != 0;
    }

    private static UserAnalytics.BucketCounts deltaToBucketCounts(BucketDelta d) {
        UserAnalytics.BucketCounts c = new UserAnalytics.BucketCounts();
        c.setVoiceSeconds(d.voiceSeconds);
        c.setRosterVoiceSeconds(d.rosterVoiceSeconds);
        c.setVoiceDeafMutedSeconds(d.voiceDeafMutedSeconds);
        c.setVoiceAloneSeconds(d.voiceAloneSeconds);
        c.setRosterVoiceDeafMutedSeconds(d.rosterVoiceDeafMutedSeconds);
        c.setRosterVoiceAloneSeconds(d.rosterVoiceAloneSeconds);
        return c;
    }

    private static void addVoiceSliceToBucketMaps(Map<String, BucketDelta> hourIncs, Map<String, BucketDelta> dayIncs,
            Instant start, Instant end, VoicePartition partition, boolean roster) {
        if (!end.isAfter(start)) {
            return;
        }
        Instant cursor = start;
        while (cursor.isBefore(end)) {
            Instant nextHour = cursor.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
            Instant sliceEnd = nextHour.isBefore(end) ? nextHour : end;
            long seconds = Duration.between(cursor, sliceEnd).getSeconds();
            if (seconds > 0) {
                String hk = HOUR_FMT.format(cursor);
                String dk = DAY_FMT.format(cursor);
                incVoicePartition(hourIncs, hk, seconds, partition, roster);
                incVoicePartition(dayIncs, dk, seconds, partition, roster);
            }
            cursor = sliceEnd;
        }
    }

    private static void incVoicePartition(Map<String, BucketDelta> map, String key, long seconds,
            VoicePartition partition, boolean roster) {
        BucketDelta b = map.get(key);
        if (b == null) {
            b = new BucketDelta();
            map.put(key, b);
        }
        if (roster) {
            switch (partition) {
                case ACTIVE:
                    b.rosterVoiceSeconds += seconds;
                    break;
                case DEAF_MUTED:
                    b.rosterVoiceDeafMutedSeconds += seconds;
                    break;
                case ALONE:
                    b.rosterVoiceAloneSeconds += seconds;
                    break;
            }
        } else {
            switch (partition) {
                case ACTIVE:
                    b.voiceSeconds += seconds;
                    break;
                case DEAF_MUTED:
                    b.voiceDeafMutedSeconds += seconds;
                    break;
                case ALONE:
                    b.voiceAloneSeconds += seconds;
                    break;
            }
        }
    }

    /** Immutable copy of {@link VoiceLiveState} at voice-leave enqueue time. */
    private static final class VoiceCloseSnapshot {
        final String segmentStartIso;
        final VoicePartition partition;
        final boolean roster;
        final String rosterId;

        VoiceCloseSnapshot(String segmentStartIso, VoicePartition partition, boolean roster, String rosterId) {
            this.segmentStartIso = segmentStartIso;
            this.partition = partition;
            this.roster = roster;
            this.rosterId = rosterId;
        }
    }

    private static class VoiceLiveState {
        final String channelId;
        String segmentStartIso;
        final boolean roster;
        final String rosterId;
        VoicePartition currentPartition;

        VoiceLiveState(String channelId, String segmentStartIso, boolean roster, String rosterId, VoicePartition currentPartition) {
            this.channelId = channelId;
            this.segmentStartIso = segmentStartIso;
            this.roster = roster;
            this.rosterId = rosterId;
            this.currentPartition = currentPartition;
        }
    }

    private static class Event {
        final String userId;
        final String guildId;
        final String channelId;
        final String type;
        final Instant ts;
        final Instant sliceStart;
        final VoicePartition slicePartition;
        final boolean sliceRoster;
        /** Present on {@code VoiceLeave} / {@code RosterVoiceLeave} when captured at enqueue time. */
        final VoiceCloseSnapshot voiceCloseSnapshot;

        Event(String userId, String guildId, String channelId, String type, Instant ts) {
            this(userId, guildId, channelId, type, ts, null, null, false, null);
        }

        Event(String userId, String guildId, String channelId, String type, Instant ts,
                Instant sliceStart, VoicePartition slicePartition, boolean sliceRoster) {
            this(userId, guildId, channelId, type, ts, sliceStart, slicePartition, sliceRoster, null);
        }

        Event(String userId, String guildId, String channelId, String type, Instant ts,
                Instant sliceStart, VoicePartition slicePartition, boolean sliceRoster,
                VoiceCloseSnapshot voiceCloseSnapshot) {
            this.userId = userId;
            this.guildId = guildId;
            this.channelId = channelId;
            this.type = type;
            this.ts = ts.atZone(ZoneOffset.UTC).toInstant();
            this.sliceStart = sliceStart;
            this.slicePartition = slicePartition;
            this.sliceRoster = sliceRoster;
            this.voiceCloseSnapshot = voiceCloseSnapshot;
        }

        static Event voiceSlice(String userId, String guildId, String channelId,
                Instant sliceStart, Instant sliceEnd, VoicePartition p, boolean roster) {
            return new Event(userId, guildId, channelId, "__VoiceSlice__", sliceEnd, sliceStart, p, roster, null);
        }

        boolean isRecent(Instant now) {
            return !ts.isBefore(now.minusSeconds(48L * 3600));
        }
    }

    // SPARSE BUCKETS: Removed ensureAllTimePeriodsHaveBuckets() method
    // Buckets are now created on-demand when events occur
    
    private void flushActivitySessions(String key) {
        ConcurrentLinkedQueue<UserActivitySession> queue = activitySessionQueues.get(key);
        if (queue == null || queue.isEmpty()) return;

        List<UserActivitySession> batch = new ArrayList<>();
        UserActivitySession session;
        while ((session = queue.poll()) != null && batch.size() < 100) {
            batch.add(session);
        }
        if (batch.isEmpty()) return;

        String userId = batch.get(0).getUserId();
        String guildId = batch.get(0).getGuildId();
        
        try {
            // Get GuildManager for this guild
            if (Bot.guildManagers == null) {
                Log.error("Bot.guildManagers is null for activity sessions");
                return;
            }
            
            dev.coolbot.bot.managers.GuildManager guildManager = Bot.guildManagers.get(guildId);
            if (guildManager == null) {
                Log.error("GuildManager not found for guild " + guildId);
                return;
            }
            
            // Get or create UserAnalytics from cache
            dev.coolbot.bot.db.objects.UserAnalytics ua = guildManager.getOrCreateUserAnalytics(userId);
            
            // Acquire lock for this user
            java.util.concurrent.locks.Lock lock = dev.coolbot.bot.managers.GuildManager.getAnalyticsLock(key);
            lock.lock();
            try {
                // Convert UserActivitySession to ActivitySessionEntry and add
                List<UserAnalytics.ActivitySessionEntry> activitySessionsRecent = ua.getActivitySessionsRecent();
                if (activitySessionsRecent == null) {
                    activitySessionsRecent = new ArrayList<>();
                    ua.setActivitySessionsRecent(activitySessionsRecent);
                }
                for (UserActivitySession activitySession : batch) {
                    activitySessionsRecent.add(new UserAnalytics.ActivitySessionEntry(
                        activitySession.getActivityName(),
                        activitySession.getActivityType(),
                        activitySession.getDetails(),
                        activitySession.getState(),
                        activitySession.getLargeImageText(),
                        activitySession.getSmallImageText(),
                        activitySession.getLargeImageUrl(),
                        activitySession.getSmallImageUrl(),
                        activitySession.getApplicationId(),
                        activitySession.getStartTime(),
                        activitySession.getEndTime(),
                        activitySession.getDurationSeconds(),
                        activitySession.isActive()
                    ));
                }
                
                // Purge old activity sessions using configured retention
                Instant now = Instant.now();
                AnalyticsConfig cfg = configService.get(guildId);
                int retentionDays = cfg != null ? cfg.getActivitySessionRetentionDays() : 7;
                String cutoff = now.minus(retentionDays, ChronoUnit.DAYS).toString();
                activitySessionsRecent.removeIf(s -> s.getStartTime().compareTo(cutoff) < 0);
                
                // Update lastUpdated (convert ISO string to millis)
                ua.setLastUpdated(now.toEpochMilli());
                
                // Mark as dirty for flush scheduler
                guildManager.markUserDirty(userId);
                
            } finally {
                lock.unlock();
            }
            
        } catch (Exception e) {
            Log.error("Failed to update activity sessions for " + key + ": " + e.getMessage(), e);
        }
    }
}