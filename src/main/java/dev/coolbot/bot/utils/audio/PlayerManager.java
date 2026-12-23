package dev.coolbot.bot.utils.audio;

import com.dunctebot.sourcemanagers.speech.SpeechAudioSourceManager;
import com.github.topi314.lavasrc.ytdlp.YtdlpAudioSourceManager;
import com.sedmelluq.discord.lavaplayer.player.AudioLoadResultHandler;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackInfo;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.services.coordination.VoiceIdentityRegistry;
import dev.coolbot.bot.services.coordination.VoiceResourcePool;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import dev.lavalink.youtube.YoutubeSourceOptions;
import dev.lavalink.youtube.clients.AndroidVrWithThumbnail;
import dev.lavalink.youtube.clients.MWebWithThumbnail;
import dev.lavalink.youtube.clients.TvHtml5SimplyWithThumbnail;
import dev.lavalink.youtube.clients.WebEmbeddedWithThumbnail;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.section.Section;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.components.thumbnail.Thumbnail;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.managers.AudioManager;
import net.dv8tion.jda.api.audio.hooks.ConnectionStatus;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.utils.GeneralUtils.getUptime;

public class PlayerManager {
    private static final long IDLE_MARK_DELAY_SECONDS = 120;
    private static final long AUTO_LEAVE_DELAY_SECONDS = 600;
    private static final String NO_AVAILABLE_WORKERS_MESSAGE = "No available audio workers for your voice channel right now.";
    private static final Path YT_DLP = Path.of("C:\\yt-dlp.exe");

    private static volatile PlayerManager INSTANCE;
    private static volatile boolean shuttingDown;

    private final Map<String, AudioSession> sessionsByKey;
    private final Map<String, String> channelAssignments;
    private final AudioPlayerManager audioPlayerManager;

    public PlayerManager() {
        this.sessionsByKey = new ConcurrentHashMap<>();
        this.channelAssignments = new ConcurrentHashMap<>();
        this.audioPlayerManager = new DefaultAudioPlayerManager();

        if (YT_DLP.isAbsolute() && Files.isRegularFile(YT_DLP)) {
            this.audioPlayerManager.registerSourceManager(new YtdlpAudioSourceManager(YT_DLP.toString()));
            Log.info("YouTube playback uses LavaSrc with " + YT_DLP);
        } else {
            this.audioPlayerManager.registerSourceManager(new YoutubeAudioSourceManager(
                    new YoutubeSourceOptions()
                            .setAllowSearch(true)
                            .setRemoteCipher("https://cipher.kikkia.dev/api", null, null),
                    new WebEmbeddedWithThumbnail(), new MWebWithThumbnail(),
                    new AndroidVrWithThumbnail(), new TvHtml5SimplyWithThumbnail()
            ));
            Log.info("yt-dlp executable not found at " + YT_DLP + ". Using youtube-source.");
        }
        this.audioPlayerManager.registerSourceManager(new SpeechAudioSourceManager("en-US"));
    }

    public static synchronized PlayerManager getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new PlayerManager();
        }
        return INSTANCE;
    }
    /** Read-only snapshot: active, paused, queued and pending-load sessions are never reclaimable. */
    public static Set<String> reclaimableWorkers(String guildId) {
        PlayerManager manager=INSTANCE;if(manager==null)return Set.of();
        synchronized(manager){return manager.sessionsByKey.values().stream().filter(s->s.guildId.equals(guildId)&&s.state==AudioSessionState.IDLE_CONNECTED&&manager.isSessionIdle(s)).map(s->s.botUserId).collect(java.util.stream.Collectors.toUnmodifiableSet());}
    }
    public static void releaseIdleWorkers(String guildId) {
        PlayerManager manager=INSTANCE;if(manager==null)return;
        synchronized(manager){for(AudioSession session:manager.sessionsByKey.values().stream().filter(s->s.guildId.equals(guildId)&&s.state==AudioSessionState.IDLE_CONNECTED&&manager.isSessionIdle(s)).sorted(Comparator.comparingLong(s->s.lastActivityAt)).toList())manager.disconnectSessionInternal(session,false);}
    }

    public synchronized AudioSession findSessionForChannel(Guild guild, String channelId) {
        pruneStaleSessions(guild);
        return findSessionForChannelInternal(guild.getId(), channelId);
    }

    public synchronized AudioSession findSessionForContextChannel(SlashCommandContext ctx) {
        VoiceChannel memberChannel = AudioUtils.getMemberVoiceChannel(ctx.getMember());
        if (memberChannel == null) {
            return null;
        }
        return findSessionForChannel(ctx.getGuild(), memberChannel.getId());
    }

    public synchronized AudioSession allocateSessionForChannel(Guild guild, VoiceChannel targetChannel) {
        if (shuttingDown) return null;
        pruneStaleSessions(guild);

        AudioSession existing = findSessionForChannelInternal(guild.getId(), targetChannel.getId());
        if (existing != null) {
            markSessionActive(existing);
            return existing;
        }

        List<AudioSession> idleCandidates = new ArrayList<>();
        int online = 0;
        int reserved = 0;
        int missingPermissions = 0;
        int busy = 0;
        int connectionFailed = 0;

        for (JDA jda : getWorkerPool(guild)) {
            if (jda.getStatus() != JDA.Status.CONNECTED) continue;
            Guild workerGuild = jda.getGuildById(guild.getId());
            if (workerGuild == null) {
                continue;
            }

            VoiceChannel workerChannel = workerGuild.getVoiceChannelById(targetChannel.getId());
            if (workerChannel == null) {
                continue;
            }
            online++;

            Member selfMember = workerGuild.getSelfMember();
            if (!selfMember.hasPermission(workerChannel, Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK)) {
                missingPermissions++;
                continue;
            }
            String botId = selfMember.getId();
            if (!VoiceResourcePool.available(guild.getId(), botId, "music:" + sessionKey(guild.getId(), botId))) {
                reserved++;
                continue;
            }

            AudioSession session = getOrCreateSession(workerGuild);
            if (session.state == AudioSessionState.DISCONNECTED) {
                if (connectSessionToChannel(session, targetChannel)) {
                    markSessionActive(session);
                    return session;
                }
                connectionFailed++;
            } else if (session.state == AudioSessionState.IDLE_CONNECTED && isSessionIdle(session)) {
                idleCandidates.add(session);
            } else {
                busy++;
            }
        }

        idleCandidates.sort(Comparator.comparingLong(a -> a.lastActivityAt));
        for (AudioSession candidate : idleCandidates) {
            if (connectSessionToChannel(candidate, targetChannel)) {
                markSessionActive(candidate);
                return candidate;
            }
            connectionFailed++;
        }

        Log.warn("No music identity for guild=" + guild.getId() + " channel=" + targetChannel.getId()
                + " online=" + online + " reserved=" + reserved + " missingPermissions=" + missingPermissions
                + " busy=" + busy + " connectionFailed=" + connectionFailed
                + " channelReserved=" + !VoiceResourcePool.channelAvailable(guild.getId(), targetChannel.getId(), ""));
        return null;
    }

    public static void drainForShutdown() {
        shuttingDown = true;
        PlayerManager manager = INSTANCE;
        if (manager == null) return;
        synchronized (manager) {
            for (AudioSession session : manager.sessionsByKey.values()) {
                try {
                    manager.disconnectSessionInternal(session, true);
                } catch (RuntimeException e) {
                    Log.error("Could not release music reservation for " + session.sessionKey, e);
                }
            }
        }
    }

    public synchronized void loadAndPlay(String trackUrl, SlashCommandContext ctx, AudioSession session) {
        final GuildMusicManager musicManager = session.musicManager;
        MessageChannel channel = ctx.getChannel();

        this.audioPlayerManager.loadItemOrdered(musicManager, trackUrl, new AudioLoadResultHandler() {
            private final String authorId = ctx.getAuthorId();

            @Override
            public void trackLoaded(AudioTrack track) {
                Log.info("Track loaded");
                musicManager.scheduler.queue(track);
                ctx.getEvent().getHook().sendMessageComponents(getPlayingContainer(track, authorId)).useComponentsV2().setEmbeds().queue();
            }

            @Override
            public void playlistLoaded(AudioPlaylist playlist) {
                Log.info("Playlist loaded");
                final List<AudioTrack> tracks = playlist.getTracks();

                List<ContainerChildComponent> children = new ArrayList<>();
                children.add(TextDisplay.of("# Multiple results found!"));
                children.add(Separator.createDivider(Separator.Spacing.SMALL));
                for (int i = 0; i < 5 && i < tracks.size(); i++) {
                    AudioTrackInfo info = tracks.get(i).getInfo();
                    children.add(Section.of(Button.secondary(String.format("music_sel:%s:%s", i + 1, authorId), "Play"),
                            TextDisplay.of(info.title),
                            TextDisplay.of("By: [" + info.author + "](" + info.uri + ")\nLength: " + getUptime(info.length)))
                    );
                    children.add(Separator.createDivider(Separator.Spacing.SMALL));
                }
                children.add(EmbedUtils.delRow(authorId));
                ctx.getEvent().getHook().sendMessageComponents(Container.of(children)).useComponentsV2().queue((message -> {
                    Bot.waiter.waitForEvent(
                            ButtonInteractionEvent.class,
                            (e) -> e.getMessageId().equals(message.getId())
                                    && e.getComponentId().startsWith("music_sel:")
                                    && e.getComponentId().endsWith(":" + authorId),
                            (e) -> {
                                String selection = e.getButton().getCustomId().split(":")[1];
                                try {
                                    AudioTrack trackToPlay = playlist.getTracks().get(Integer.parseInt(selection) - 1);
                                    musicManager.scheduler.queue(trackToPlay);
                                    e.editComponents(getPlayingContainer(trackToPlay, authorId)).useComponentsV2().queue();
                                } catch (Exception ex) {
                                    Log.logStackTrace(ex);
                                }
                            },
                            1L, TimeUnit.MINUTES,
                            () -> {
                                AudioTrack trackToPlay = playlist.getTracks().getFirst();
                                musicManager.scheduler.queue(trackToPlay);
                                message.editMessageComponents(getPlayingContainer(trackToPlay, authorId)).useComponentsV2().queue();
                            }
                    );
                }));
            }

            @Override
            public void noMatches() {
                Log.info("No track found for url " + trackUrl);
                ctx.getEvent().getHook().sendMessageEmbeds(EmbedUtils.getBuilder().setTitle("Error!").setDescription("No match was found for: " + trackUrl).build())
                        .addComponents(ActionRow.of(new ButtonImpl("embed_del:" + authorId, "", ButtonStyle.DANGER, false, Emoji.fromUnicode("\uD83D\uDDD1"))))
                        .queue();
            }

            @Override
            public void loadFailed(FriendlyException exception) {
                Log.logStackTrace(exception);
                ctx.getEvent().getHook().sendMessageEmbeds(EmbedUtils.getBuilder().setTitle("Error!").setDescription("Track loading failed!").build())
                        .addComponents(EmbedUtils.delRow(authorId))
                        .queue();
            }
        });
    }

    public synchronized void setSessionVolume(AudioSession session, int volume) {
        session.volume = volume;
        session.musicManager.audioPlayer.setVolume(volume);
    }

    public synchronized int getSessionVolume(AudioSession session, int defaultVolume) {
        if (session.volume < 0) {
            session.volume = defaultVolume;
        }
        session.musicManager.audioPlayer.setVolume(session.volume);
        return session.volume;
    }

    public synchronized void markSessionActive(AudioSession session) {
        cancelIdleTasks(session);
        session.lastActivityAt = System.currentTimeMillis();
        if (session.voiceChannelId != null) {
            session.state = AudioSessionState.ACTIVE;
        }
    }

    public synchronized void scheduleIdleIfApplicable(AudioSession session) {
        if (session == null || session.state == AudioSessionState.DISCONNECTED) {
            return;
        }
        if (!isSessionIdle(session)) {
            return;
        }
        if (session.idleMarkTask != null && !session.idleMarkTask.isDone()) {
            return;
        }

        cancelAutoLeaveTask(session);
        session.idleMarkTask = Bot.scheduler.schedule(() -> markSessionIdleConnected(session.sessionKey),
                IDLE_MARK_DELAY_SECONDS,
                TimeUnit.SECONDS);
    }

    public synchronized void stopSession(AudioSession session) {
        if (session == null) {
            return;
        }
        session.musicManager.audioPlayer.setPaused(false);
        session.musicManager.scheduler.player.stopTrack();
        session.musicManager.scheduler.queue.clear();
        scheduleIdleIfApplicable(session);
    }

    public synchronized void leaveSession(AudioSession session) {
        disconnectSessionInternal(session, true);
    }

    public synchronized String getNoAvailableWorkersMessage() {
        return NO_AVAILABLE_WORKERS_MESSAGE;
    }

    public synchronized void handleVoiceUpdate(GuildVoiceUpdateEvent event) {
        if (event.getChannelLeft() != null) {
            cleanupChannelIfBotAlone(event.getGuild(), event.getChannelLeft().getId());
        }
    }

    public synchronized void cleanupChannelIfBotAlone(Guild guild, String channelId) {
        AudioSession session = findSessionForChannelInternal(guild.getId(), channelId);
        if (session == null) {
            return;
        }

        Guild workerGuild = resolveWorkerGuild(session);
        if (workerGuild == null) {
            disconnectSessionInternal(session, false);
            return;
        }

        VoiceChannel workerChannel = workerGuild.getVoiceChannelById(channelId);
        if (workerChannel == null) {
            disconnectSessionInternal(session, false);
            return;
        }

        long humanCount = workerChannel.getMembers().stream().filter(member -> !member.getUser().isBot()).count();
        if (humanCount == 0) {
            disconnectSessionInternal(session, true);
        }
    }

    public synchronized void pruneStaleSessions(Guild guild) {
        for (AudioSession session : sessionsByKey.values()) {
            if (!Objects.equals(session.guildId, guild.getId())) {
                continue;
            }
            if (session.state == AudioSessionState.DISCONNECTED) {
                continue;
            }

            Guild workerGuild = resolveWorkerGuild(session);
            if (workerGuild == null) {
                disconnectSessionInternal(session, false);
                continue;
            }

            if (session.voiceChannelId == null) {
                disconnectSessionInternal(session, false);
                continue;
            }

            ConnectionStatus connectionStatus = workerGuild.getAudioManager().getConnectionStatus();
            if (connectionStatus == ConnectionStatus.CONNECTED || connectionStatus.name().startsWith("CONNECTING")) {
                continue;
            }

            if (workerGuild.getSelfMember().getVoiceState() == null
                    || !workerGuild.getSelfMember().getVoiceState().inAudioChannel()
                    || !session.voiceChannelId.equals(workerGuild.getSelfMember().getVoiceState().getChannel().getId())) {
                disconnectSessionInternal(session, false);
            }
        }
    }

    private AudioSession getOrCreateSession(Guild workerGuild) {
        String key = sessionKey(workerGuild.getId(), workerGuild.getJDA().getSelfUser().getId());
        AudioSession existing = sessionsByKey.get(key);
        if (existing != null) {
            existing.workerGuild = workerGuild;
            return existing;
        }

        GuildConfig guildConfig = GuildsUtils.findGuildByID(workerGuild.getId());
        int defaultVolume = guildConfig != null ? guildConfig.getVolume() : 100;
        String guildId = workerGuild.getId();
        String botId = workerGuild.getSelfMember().getId();
        GuildMusicManager musicManager = new GuildMusicManager(
                this.audioPlayerManager,
                () -> onSessionActive(key),
                () -> onSessionIdleCandidate(key),
                () -> VoiceResourcePool.leaseValid()
                        && VoiceResourcePool.owns(guildId, botId, "music:" + key)
        );
        AudioSession created = new AudioSession(key, workerGuild, musicManager, defaultVolume);
        sessionsByKey.put(key, created);
        return created;
    }

    private AudioSession findSessionForChannelInternal(String guildId, String channelId) {
        String sessionKey = channelAssignments.get(channelKey(guildId, channelId));
        if (sessionKey == null) {
            return null;
        }
        AudioSession session = sessionsByKey.get(sessionKey);
        if (session == null || session.state == AudioSessionState.DISCONNECTED) {
            channelAssignments.remove(channelKey(guildId, channelId));
            return null;
        }
        return session;
    }

    private boolean connectSessionToChannel(AudioSession session, VoiceChannel targetChannel) {
        Guild workerGuild = session.jda.getGuildById(targetChannel.getGuild().getId());
        if (workerGuild == null) {
            return false;
        }

        VoiceChannel workerChannel = workerGuild.getVoiceChannelById(targetChannel.getId());
        if (workerChannel == null) {
            return false;
        }

        String oldChannelId = session.voiceChannelId;
        if (!dev.coolbot.bot.services.coordination.VoiceResourcePool.acquire(session.guildId, session.botUserId, workerChannel.getId(), "music:" + session.sessionKey)) return false;
        AudioManager audioManager = workerGuild.getAudioManager();
        try {
        AudioUtils.configureAudioManager(audioManager, session.musicManager.getSendHandler());

        if (audioManager.isConnected()) {
            audioManager.closeAudioConnection();
        }
        audioManager.openAudioConnection(workerChannel);

        session.workerGuild = workerGuild;
        session.voiceChannelId = workerChannel.getId();
        session.lastActivityAt = System.currentTimeMillis();
        session.state = AudioSessionState.ACTIVE;
        cancelIdleTasks(session);

        if (oldChannelId != null && !oldChannelId.equals(workerChannel.getId())) {
            channelAssignments.remove(channelKey(session.guildId, oldChannelId));
        }
        channelAssignments.put(channelKey(session.guildId, workerChannel.getId()), session.sessionKey);
        return true;
        } catch (RuntimeException failure) {
            // Retain the claim if disconnection itself fails; an uncertain connection is not reusable.
            try {
                audioManager.closeAudioConnection();
                dev.coolbot.bot.services.coordination.VoiceResourcePool.release(session.guildId, session.botUserId, "music:" + session.sessionKey);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            if (oldChannelId != null) channelAssignments.remove(channelKey(session.guildId, oldChannelId));
            session.voiceChannelId = null;
            session.state = AudioSessionState.DISCONNECTED;
            cancelIdleTasks(session);
            Log.warn("Music voice connection failed: " + failure.getClass().getSimpleName());
            return false;
        }
    }

    private void disconnectSessionInternal(AudioSession session, boolean clearPlayback) {
        if (session == null) {
            return;
        }

        cancelIdleTasks(session);
        Guild workerGuild = resolveWorkerGuild(session);
        if (clearPlayback) {
            session.musicManager.audioPlayer.setPaused(false);
            session.musicManager.scheduler.player.stopTrack();
            session.musicManager.scheduler.queue.clear();
        }
        if (workerGuild != null && dev.coolbot.bot.services.coordination.VoiceResourcePool.owns(session.guildId, session.botUserId, "music:" + session.sessionKey)) {
            workerGuild.getAudioManager().closeAudioConnection();
        }
        dev.coolbot.bot.services.coordination.VoiceResourcePool.release(session.guildId, session.botUserId, "music:" + session.sessionKey);
        if (session.voiceChannelId != null) {
            channelAssignments.remove(channelKey(session.guildId, session.voiceChannelId));
        }
        session.voiceChannelId = null;
        session.state = AudioSessionState.DISCONNECTED;
        session.lastActivityAt = System.currentTimeMillis();
    }

    private Guild resolveWorkerGuild(AudioSession session) {
        Guild workerGuild = session.jda.getGuildById(session.guildId);
        if (workerGuild != null) {
            session.workerGuild = workerGuild;
        }
        return workerGuild;
    }

    private void onSessionActive(String sessionKey) {
        synchronized (this) {
            AudioSession session = sessionsByKey.get(sessionKey);
            if (session != null) {
                markSessionActive(session);
            }
        }
    }

    private void onSessionIdleCandidate(String sessionKey) {
        synchronized (this) {
            AudioSession session = sessionsByKey.get(sessionKey);
            if (session != null) {
                scheduleIdleIfApplicable(session);
            }
        }
    }

    private void markSessionIdleConnected(String sessionKey) {
        synchronized (this) {
            AudioSession session = sessionsByKey.get(sessionKey);
            if (session == null || session.state == AudioSessionState.DISCONNECTED || !isSessionIdle(session)) {
                return;
            }

            session.state = AudioSessionState.IDLE_CONNECTED;
            session.lastActivityAt = System.currentTimeMillis();
            cancelIdleMarkTask(session);
            session.autoLeaveTask = Bot.scheduler.schedule(() -> autoLeaveIdleSession(session.sessionKey),
                    AUTO_LEAVE_DELAY_SECONDS,
                    TimeUnit.SECONDS);
        }
    }

    private void autoLeaveIdleSession(String sessionKey) {
        synchronized (this) {
            AudioSession session = sessionsByKey.get(sessionKey);
            if (session == null || session.state != AudioSessionState.IDLE_CONNECTED || !isSessionIdle(session)) {
                return;
            }
            disconnectSessionInternal(session, false);
        }
    }

    private boolean isSessionIdle(AudioSession session) {
        return session.musicManager.audioPlayer.getPlayingTrack() == null && session.musicManager.scheduler.queue.isEmpty();
    }

    private void cancelIdleTasks(AudioSession session) {
        cancelIdleMarkTask(session);
        cancelAutoLeaveTask(session);
    }

    private void cancelIdleMarkTask(AudioSession session) {
        if (session.idleMarkTask != null) {
            session.idleMarkTask.cancel(false);
            session.idleMarkTask = null;
        }
    }

    private void cancelAutoLeaveTask(AudioSession session) {
        if (session.autoLeaveTask != null) {
            session.autoLeaveTask.cancel(false);
            session.autoLeaveTask = null;
        }
    }

    private Set<JDA> getWorkerPool(Guild guild) {
        LinkedHashSet<JDA> workerPool = new LinkedHashSet<>();
        workerPool.add(guild.getJDA());
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager != null) {
            workerPool.addAll(guildManager.getAudioWorkerPool());
        }
        workerPool.addAll(VoiceIdentityRegistry.identities());
        return workerPool;
    }

    private static String sessionKey(String guildId, String botUserId) {
        return guildId + ":" + botUserId;
    }

    private static String channelKey(String guildId, String channelId) {
        return guildId + ":" + channelId;
    }

    private Container getPlayingContainer(AudioTrack track, String id) {
        AudioTrackInfo info = track.getInfo();
        var title = TextDisplay.of(info.title);
        var author = TextDisplay.of("By: [" + info.author + "](" + info.uri + ")");
        var length = TextDisplay.of("Length: " + getUptime(info.length));
        var divider = Separator.createDivider(Separator.Spacing.SMALL);
        if (info.artworkUrl == null || info.artworkUrl.isBlank()) {
            return Container.of(title, author, length, divider, EmbedUtils.delRow(id));
        }
        return Container.of(Section.of(Thumbnail.fromUrl(info.artworkUrl), title, author, length),
                divider, EmbedUtils.delRow(id));
    }

    private MessageEmbed getPlayingEmbed(AudioTrack track) {
        EmbedBuilder eb = EmbedUtils.getBuilder()
                .setTitle(track.getInfo().title, track.getInfo().uri)
                .setDescription("> By: " + track.getInfo().author + "\n> Length: " + getUptime(track.getInfo().length));
        eb.setImage(track.getInfo().artworkUrl);
        return eb.build();
    }

    public enum AudioSessionState {
        ACTIVE,
        IDLE_CONNECTED,
        DISCONNECTED
    }

    public static class AudioSession {
        private final String sessionKey;
        private final String guildId;
        private final String botUserId;
        private final JDA jda;
        private final GuildMusicManager musicManager;

        private Guild workerGuild;
        private AudioSessionState state;
        private String voiceChannelId;
        private long lastActivityAt;
        private ScheduledFuture<?> idleMarkTask;
        private ScheduledFuture<?> autoLeaveTask;
        private int volume;

        private AudioSession(String sessionKey, Guild workerGuild, GuildMusicManager musicManager, int defaultVolume) {
            this.sessionKey = sessionKey;
            this.guildId = workerGuild.getId();
            this.botUserId = workerGuild.getJDA().getSelfUser().getId();
            this.jda = workerGuild.getJDA();
            this.musicManager = musicManager;
            this.workerGuild = workerGuild;
            this.state = AudioSessionState.DISCONNECTED;
            this.lastActivityAt = System.currentTimeMillis();
            this.volume = defaultVolume;
            this.musicManager.audioPlayer.setVolume(defaultVolume);
        }

        public GuildMusicManager getMusicManager() {
            return musicManager;
        }

        public AudioSessionState getState() {
            return state;
        }

        public String getVoiceChannelId() {
            return voiceChannelId;
        }

        public String getBotUserId() {
            return botUserId;
        }
    }
}
