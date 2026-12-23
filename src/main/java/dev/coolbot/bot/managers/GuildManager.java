package dev.coolbot.bot.managers;

import com.google.common.util.concurrent.Striped;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.GuildAnalytics;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.UserAnalytics;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.interactions.commands.ai.*;
import dev.coolbot.bot.interactions.commands.audio.*;
import dev.coolbot.bot.interactions.commands.fortnite.FNSearchCommand;
import dev.coolbot.bot.interactions.commands.fortnite.FNShopCommand;
import dev.coolbot.bot.interactions.commands.general.GenericBaseCommand;
import dev.coolbot.bot.interactions.commands.general.VoteRoleCommand;
import dev.coolbot.bot.interactions.commands.general.spotify.*;
import dev.coolbot.bot.interactions.commands.guild.*;
import dev.coolbot.bot.interactions.commands.embed.EmbedLinkCommand;
import dev.coolbot.bot.interactions.commands.componentsv2.ComponentsV2LinkCommand;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.kb.KbArticleCommand;
import dev.coolbot.bot.interactions.commands.poll.PollLinkCommand;
import dev.coolbot.bot.interactions.commands.roster.*;
import dev.coolbot.bot.interactions.commands.tag.*;
import dev.coolbot.bot.interactions.commands.trackr.TrackrAPICommand;
import dev.coolbot.bot.interactions.commands.trackr.TrackrKillsCommand;
import dev.coolbot.bot.interactions.commands.trackr.TrackrLocalizeCommand;
import dev.coolbot.bot.interactions.commands.trollcommands.AutonickCommand;
import dev.coolbot.bot.interactions.commands.trollcommands.DMSpamCommand;
import dev.coolbot.bot.interactions.commands.trollcommands.MoveCommand;
import dev.coolbot.bot.interactions.commands.trollcommands.PingspamCommand;
import dev.coolbot.bot.interactions.commands.comms.*;
import dev.coolbot.bot.interactions.commands.vc.*;
import dev.coolbot.bot.interactions.commands.warframe.*;
import dev.coolbot.bot.interactions.commands.gambling.*;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import org.bson.Document;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Projections;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.internal.interactions.CommandDataImpl;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class GuildManager {
    public Guild guild;

    private List<CommandBase> commands = new ArrayList<>();
    List<SlashCommandData> slashCommands = new ArrayList<>();
    Map<CommandBase, List<CommandBase>> subCommands = new HashMap<>();
    public Set<JDA> availableJDAs = java.util.concurrent.ConcurrentHashMap.newKeySet();

    // Workflow support
    private List<dev.coolbot.bot.db.objects.Workflow> workflows = new ArrayList<>();
    private dev.coolbot.bot.managers.workflow.WorkflowService workflowService = new dev.coolbot.bot.managers.workflow.WorkflowService();
    
    // Analytics cache with per-key locking for thread safety
    private static final Striped<Lock> analyticsLocks = Striped.lock(256);
    
    // User analytics cache (key: userId:guildId)
    public Map<String, UserAnalytics> userAnalyticsCache = new ConcurrentHashMap<>();
    
    // Guild analytics cache
    private GuildAnalytics guildAnalytics;
    
    // Dirty tracking for flush scheduler
    private Set<String> dirtyUserKeys = ConcurrentHashMap.newKeySet();
    private boolean guildAnalyticsDirty = false;

    // Roster channel tracking (key: channelId, value: rosterId)
    private Map<String, String> activeRosterChannels = new ConcurrentHashMap<>();
    private volatile long lastRosterChannelRefreshMs = 0L;

    /**
     * Embedded VC timeline attendance index for this guild only: normalized user snowflake → archived roster ids where
     * that user appears as an event key under {@link Roster#getVoiceTimelines()} on the archive document (no timeline collection).
     */
    private final Map<String, Set<String>> embeddedAttendanceByUser = new ConcurrentHashMap<>();
    /** Reverse map so removals / relinks do not scan every user. */
    private final Map<String, Set<String>> embeddedAttendanceRosterToUsers = new ConcurrentHashMap<>();
    private volatile boolean rosterEmbeddedAttendanceIndexReady = false;

    private final DebouncedChannelEmbedBatcher debouncedChannelEmbedBatcher = new DebouncedChannelEmbedBatcher(this);

    /**
     * Debounced embed delivery to guild log channels (shared rate-limit efficiency).
     */
    public DebouncedChannelEmbedBatcher getDebouncedChannelEmbedBatcher() {
        return debouncedChannelEmbedBatcher;
    }

    /**
     * Represents a manager for a guild.
     */
    public GuildManager(Guild guild) {
        this.guild = guild;
        loadAnalyticsCache();
        loadActiveRosterChannelsFromDb();
        loadRosterEmbeddedAttendanceIndexFromArchive();
        loadWorkflows();
        addGuildSpecificCommands();
    }

    /**
     * Whether {@link #loadRosterEmbeddedAttendanceIndexFromArchive()} completed successfully (fallback scans archive if false).
     */
    public boolean isRosterEmbeddedAttendanceIndexReady() {
        return rosterEmbeddedAttendanceIndexReady;
    }

    /** Archived roster ids where {@code normalizedUserId} appears in embedded voice timeline event maps (digits-only id). */
    public Set<String> getEmbeddedVoiceAttendanceRosterIds(String normalizedUserId) {
        if (normalizedUserId == null || normalizedUserId.isBlank()) {
            return Set.of();
        }
        Set<String> ids = embeddedAttendanceByUser.get(normalizedUserId);
        return ids == null ? Set.of() : Set.copyOf(ids);
    }

    /**
     * Call after an archived roster row is inserted or its embedded timelines change (e.g. link timelines).
     * Replaces prior index entries for this roster id.
     */
    public void recordArchivedRosterEmbeddedAttendance(Roster roster) {
        applyEmbeddedAttendanceForArchivedRoster(roster);
        rosterEmbeddedAttendanceIndexReady = true;
    }

    /**
     * Idempotent upsert for one archive row's embedded voice timelines (does not flip {@link #rosterEmbeddedAttendanceIndexReady}).
     */
    private void applyEmbeddedAttendanceForArchivedRoster(Roster roster) {
        if (roster == null || roster.getSnowflakeID() == null || roster.getSnowflakeID().isBlank()) {
            return;
        }
        if (!guild.getId().equals(roster.getGuildID())) {
            return;
        }
        removeEmbeddedAttendanceForRoster(roster.getSnowflakeID());
        Set<String> users = RosterAttendanceHelper.normalizedUserIdsFromEmbeddedVoiceTimelinesOnly(roster);
        if (users.isEmpty()) {
            return;
        }
        Set<String> rosterUserSnapshot = ConcurrentHashMap.newKeySet();
        rosterUserSnapshot.addAll(users);
        embeddedAttendanceRosterToUsers.put(roster.getSnowflakeID(), rosterUserSnapshot);
        for (String u : users) {
            embeddedAttendanceByUser.computeIfAbsent(u, k -> ConcurrentHashMap.newKeySet()).add(roster.getSnowflakeID());
        }
    }

    /** Removes one archived roster from the embedded-attendance index (e.g. roster deleted from archive collection). */
    public void removeEmbeddedAttendanceForRoster(String rosterId) {
        if (rosterId == null || rosterId.isBlank()) {
            return;
        }
        Set<String> users = embeddedAttendanceRosterToUsers.remove(rosterId);
        if (users == null) {
            return;
        }
        for (String u : users) {
            Set<String> rosters = embeddedAttendanceByUser.get(u);
            if (rosters != null) {
                rosters.remove(rosterId);
                if (rosters.isEmpty()) {
                    embeddedAttendanceByUser.remove(u);
                }
            }
        }
    }

    private void loadRosterEmbeddedAttendanceIndexFromArchive() {
        try {
            embeddedAttendanceByUser.clear();
            embeddedAttendanceRosterToUsers.clear();
            MongoCollection<Document> coll = Bot.database.getCollection("roster_archive");
            var projection = Projections.include("snowflakeID", "guildID", "voiceTimelines");
            for (Document doc : coll.find(Filters.eq("guildID", guild.getId())).projection(projection)) {
                Roster r = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
                applyEmbeddedAttendanceForArchivedRoster(r);
            }
            rosterEmbeddedAttendanceIndexReady = true;
            Log.debug("Embedded roster attendance index loaded | guildId=" + guild.getId()
                    + " rosterEntriesIndexed=" + embeddedAttendanceRosterToUsers.size());
        } catch (Exception e) {
            rosterEmbeddedAttendanceIndexReady = false;
            Log.warn("Failed to load embedded roster attendance index | guildId=" + guild.getId()
                    + " guildName=\"" + guild.getName() + "\" error=" + e.getMessage());
            logStackTrace(e);
        }
    }
    
    /**
     * Loads all analytics for this guild into the cache.
     */
    private void loadAnalyticsCache() {
        loadAnalyticsCacheInternal();
    }
    
    /**
     * Reloads analytics cache from database, clearing existing cache first.
     * Used after old process shutdown to ensure we have the latest data.
     */
    public void reloadAnalyticsCache() {
        userAnalyticsCache.clear();
        guildAnalytics = null;
        loadAnalyticsCacheInternal();
    }
    
    /**
     * Internal method to load analytics from database.
     */
    private void loadAnalyticsCacheInternal() {
        try {
            
            // Load user analytics
            com.mongodb.client.FindIterable<org.bson.Document> userDocs = dev.coolbot.bot.Bot.database
                .getCollection("user_analytics")
                .find(com.mongodb.client.model.Filters.eq("guildId", guild.getId()));
            
            for (org.bson.Document doc : userDocs) {
                try {
                    // Convert Document to UserAnalytics using Gson
                    String json = doc.toJson();
                    UserAnalytics ua = dev.coolbot.bot.utils.GsonUtils.fromJson(json,
                        UserAnalytics.class);
                    if (ua != null) {
                        userAnalyticsCache.put(ua.getSnowflakeID(), ua);
                    }
                } catch (Exception e) {
                    dev.coolbot.bot.utils.Log.warn("Failed to load user analytics | guildId=" + guild.getId()
                            + " guildName=\"" + guild.getName() + "\" analyticsId=" + doc.getString("snowflakeID")
                            + " error=" + e.getMessage());
                }
            }
            
            // Restore voice session state from persisted analytics
            if (dev.coolbot.bot.Bot.userAnalyticsService != null) {
                dev.coolbot.bot.Bot.userAnalyticsService.restoreVoiceSessionStateForGuild(guild.getId(), userAnalyticsCache);
            }
            
            // Load guild analytics
            org.bson.Document guildDoc = dev.coolbot.bot.Bot.database
                .getCollection("guild_analytics")
                .find(com.mongodb.client.model.Filters.eq("snowflakeID", guild.getId()))
                .first();
            
            if (guildDoc != null) {
                try {
                    String json = guildDoc.toJson();
                    guildAnalytics = dev.coolbot.bot.utils.GsonUtils.fromJson(json, 
                        GuildAnalytics.class);
                } catch (Exception e) {
                    dev.coolbot.bot.utils.Log.warn("Failed to load guild analytics | guildId=" + guild.getId()
                            + " guildName=\"" + guild.getName() + "\" error=" + e.getMessage());
                    // Create default guild analytics
                    guildAnalytics = new GuildAnalytics(guild.getId());
                }
            } else {
                // Create default guild analytics if not found
                guildAnalytics = new GuildAnalytics(guild.getId());
                dev.coolbot.bot.utils.Log.info("Created default guild analytics | guildId=" + guild.getId()
                        + " guildName=\"" + guild.getName() + "\"");
            }
            
        } catch (Exception e) {
            dev.coolbot.bot.utils.Log.error("Failed to load analytics cache for guild " + guild.getId() + ": " + e.getMessage(), e);
            logStackTrace(e);
            // Initialize with defaults on error
            if (guildAnalytics == null) {
                guildAnalytics = new GuildAnalytics(guild.getId());
            }
        }
    }

    /**
     * Updates the memory of the GuildManager with the given Guild.
     *
     * @param guild the Guild to update the memory with
     */
    public void updateMemory(Guild guild) {
        this.guild = guild;
    }

    public Set<JDA> getAudioWorkerPool() {
        LinkedHashSet<JDA> workerPool = new LinkedHashSet<>();
        if (Bot.jda != null) {
            workerPool.add(Bot.jda);
        }
        workerPool.addAll(availableJDAs);
        return workerPool;
    }

    /**
     * Updates all commands (regular + block commands) for the guild.
     * This method performs a batch update of all commands to ensure consistency.
     */
    public void updateAllCommands() {
        try {
            List<SlashCommandData> allCommands = new ArrayList<>();

            // Add existing regular commands (from slashCommands list)
            allCommands.addAll(slashCommands);

            // Add workflows (slash command type only)
            for (dev.coolbot.bot.db.objects.Workflow workflow : workflows) {
                if (workflow.getType() == dev.coolbot.bot.db.objects.Workflow.WorkflowType.SLASH_COMMAND) {
                    if (workflow.isActive()) {
                        SlashCommandData cmdData = workflow.toSlashCommandData();
                        if (cmdData != null) {
                            allCommands.add(cmdData);
                        }
                    } else {
                        // Log inactive workflows for debugging
                        SlashCommandData cmdData = workflow.toSlashCommandData();
                        if (cmdData != null) {
                            Log.info("Skipping inactive workflow command: " + cmdData.getName()
                                    + " | guildId=" + guild.getId()
                                    + " guildName=\"" + guild.getName() + "\""
                                    + " workflowId=" + workflow.getSnowflakeID());
                        }
                    }
                }
            }


            // updateCommands() replaces ALL commands with the provided list
            // Inactive workflows are excluded from allCommands, so they will be removed from Discord
            guild.updateCommands().addCommands(allCommands).queue(
                success -> Log.info("Successfully updated commands for guild " + guild.getId() + " - " + allCommands.size() + " total commands registered"),
                error -> Log.error("Failed to update commands for guild " + guild.getId() + ": " + error.getMessage(), error)
            );
        } catch (Exception e) {
            Log.error("Exception occurred while updating commands in guild " + guild.getId(), e);
            logStackTrace(e);
        }
    }

    /**
     * Legacy method for updating custom commands.
     * @deprecated Use updateAllCommands() instead for comprehensive command updates
     */
    @Deprecated
    public void updateCommands() {
        updateAllCommands();
    }


    public void addGuildSpecificCommands(){
        this.commands = new ArrayList<>();
        this.slashCommands = new ArrayList<>();
        this.subCommands = new HashMap<>();
        GuildConfig config = getConfig();
        // WARFRAME
        if(config.getFeature(GuildFeatureType.WARFRAME).isEnabled()){
            GenericBaseCommand wf = GenericBaseCommand.of("wf", "Warframe");
            addCommand(new ArbitrationCommand(), wf);
            addCommand(new DropsCommand(), wf);
            addCommand(new FissureCommand(), wf);
            addCommand(new MarketCommand(), wf);
            addCommand(new SortieCommand(), wf);
            addCommand(new UpdateRelicDataCommand(), wf);
            addCommand(new UpgradesCommand(), wf);
            GenericBaseCommand fissure = GenericBaseCommand.of("fissure", "Warframe");
            addCommand(new FissureFollowNodeCommand(), fissure);
            addCommand(new FissureFollowTypeCommand(), fissure);
            addCommand(new FissureFollowSteelPathCommand(), fissure);
            addCommand(new WFToggleCommand(), wf);
            addCommand(new CycleCommand(), wf);
        }
        if(config.getFeature(GuildFeatureType.TROLLCOMMANDS).isEnabled()){
            addCommand(new DMSpamCommand());
            addCommand(new PingspamCommand());
            addCommand(new MoveCommand());
            addCommand(new AutonickCommand());
        }
        if(config.getFeature(GuildFeatureType.TICKETS).isEnabled()){
            GenericBaseCommand tickets = new GenericBaseCommand("tickets", "Tickets");
            addCommand(new TicketsInvolveCommand(), tickets);
            addCommand(new TicketsRemoveCommand(), tickets);
            addCommand(new TicketsTakeCommand(), tickets);
            addCommand(new TicketsTransferCommand(), tickets);
            addCommand(new TicketsCloseCommand(), tickets);
        }
        if(config.getFeature(GuildFeatureType.SPOTIFY).isEnabled()){
            GenericBaseCommand spotify = new GenericBaseCommand("spotify", "Spotify");
            addCommand(new SpotifyTopCommand(), spotify);
            addCommand(new SpotifyAllCommand(), spotify);
            addCommand(new SpotifyCommonCommand(), spotify);
            addCommand(new SpotifyClearCommand(), spotify);
            addCommand(new SpotifyImportCommand(), spotify);
            addCommand(new SpotifyExportOldCommand(), spotify);
            addCommand(new SpotifyLinkCommand(), spotify);
            addCommand(new SpotifyRegisterCommand(), spotify);
        }
        if(config.getFeature(GuildFeatureType.AI).isEnabled()){
            GenericBaseCommand ai = new GenericBaseCommand("ai", "AI");
            addCommand(new DALLECommand());
            addCommand(new ModernGPTCommand(), ai);
        }
        if(config.getFeature(GuildFeatureType.FORTNITE).isEnabled()){
            GenericBaseCommand fn = GenericBaseCommand.of("fn", "Fortnite");
            addCommand(new FNShopCommand(), fn);
            addCommand(new FNSearchCommand(), fn);
        }
        if(config.getFeature(GuildFeatureType.AUDIO).isEnabled()){
            addCommand(new AlertToggleCommand());
            addCommand(new JoinCommand());
            addCommand(new LeaveCommand());
            addCommand(new PauseCommand());
            addCommand(new PlayCommand());
            addCommand(new PlayingCommand());
            addCommand(new QueueCommand());
            addCommand(new RepeatCommand());
            addCommand(new SkipCommand());
            addCommand(new StopCommand());
            addCommand(new VolumeCommand());
            addCommand(new PlaybackCommand());
            addCommand(new PlayTTSCommand());
        }
        if(config.getFeature(GuildFeatureType.TAGS).isEnabled()){
            GenericBaseCommand tag = new GenericBaseCommand("tag", "Tag");
            addCommand(new TagCreateCommand(), tag);
            addCommand(new TagEditCommand(), tag);
            addCommand(new TagRawCommand(), tag);
            addCommand(new TagTransferCommand(), tag);
            addCommand(new TagInfoCommand(), tag);
            addCommand(new TagRemoveCommand(), tag);
            addCommand(new TagCommand());
        }
        if(config.getFeature(GuildFeatureType.ROSTER).isEnabled()){
            GenericBaseCommand roster = new GenericBaseCommand("roster", "Roster");
            GenericBaseCommand rstr = new GenericBaseCommand("rstr", "Roster");
            GenericBaseCommand embed = new GenericBaseCommand("embed", "Embed");
            GenericBaseCommand componentsv2 = new GenericBaseCommand("componentsv2", "ComponentsV2");
            addCommand(new RosterStartCommand(), roster);
            addCommand(new RosterEndCommand(), roster);
            addCommand(new RosterLinkCommand(), roster);
            addCommand(new RosterRepostCommand(), roster);
            addCommand(new RosterNotificationsCommand(), rstr);
            addCommand(new RosterRemindersCommand(), rstr);
            addCommand(new RosterFeedbackToggleCommand(), rstr);
            addCommand(new RosterListCommand(), rstr);
            addCommand(new RosterMyListCommand(), rstr);
            addCommand(new RosterVoteCommand(), rstr);
            addCommand(new RosterVoteBoardCommand(), roster);
            addCommand(new RosterAttendanceCommand(), roster);
            addCommand(new RosterTimelineCommand(), roster);
            addCommand(new RosterOptInRoleForNotifsCommand());
            addCommand(new EmbedLinkCommand(), embed);
            addCommand(new ComponentsV2LinkCommand(), componentsv2);
        }
        if(config.getFeature(GuildFeatureType.VCMAN).isEnabled()){
            GenericBaseCommand vc = GenericBaseCommand.of("vc", "VC Manager");
            addCommand(new VCHelpCommand(), vc);
            addCommand(new VCInfoCommand(), vc);
            addCommand(new VCDefaultsCommand(), vc);
            addCommand(new VCDefaultNameCommand(), vc);
            addCommand(new VCDefaultLimitCommand(), vc);
            addCommand(new VCClaimCommand(), vc);
            addCommand(new VCTransferCommand(), vc);
            addCommand(new VCRenameCommand(), vc);
            addCommand(new VCLimitCommand(), vc);
            addCommand(new VCLockCommand(), vc);
            addCommand(new VCUnlockCommand(), vc);
            if (VCCommandSupport.allowUserTargetedActions(config)) {
                addCommand(new VCPermitCommand(), vc);
                addCommand(new VCRejectCommand(), vc);
            }
            addCommand(new VCKickCommand(), vc);
        }
        if (config.getFeature(GuildFeatureType.VOICE_COORDINATION).isEnabled()) {
            GenericBaseCommand comms = GenericBaseCommand.of("comms", "Comms");
            addCommand(new CommsStartCommand(), comms);
            addCommand(new CommsStopCommand(), comms);
            addCommand(new CommsStatusCommand(), comms);
            addCommand(new CommsCheckCommand(), comms);
            addCommand(new CommsParticipateCommand(), comms);
        }
        if(config.getFeature(GuildFeatureType.VOICETIMELINE).isEnabled()){
            GenericBaseCommand timeline = new GenericBaseCommand("timeline");
            addCommand(new TimelineIgnoreCommand(), timeline);
        }
        if(config.getFeature(GuildFeatureType.TRACKR).isEnabled()){
            GenericBaseCommand trackr = GenericBaseCommand.of("trackr");
            addCommand(new TrackrAPICommand(), trackr);
            addCommand(new TrackrKillsCommand(), trackr);
            addCommand(new TrackrLocalizeCommand(), trackr);
        }
        if(config.getFeature(GuildFeatureType.ECONOMY).isEnabled()){
            // Gambling commands as subcommands of /gamble
            GenericBaseCommand gamble = GenericBaseCommand.of("gamble", "Gambling");
            addCommand(new BalanceCommand(), gamble);
            addCommand(new DailyCommand(), gamble);
            addCommand(new WorkCommand(), gamble);
            addCommand(new PayCommand(), gamble);
            addCommand(new LoanCommand(), gamble);
            addCommand(new RepayCommand(), gamble);
            addCommand(new LeaderboardCommand(), gamble);
            addCommand(new RobCommand(), gamble);
            addCommand(new BlackjackCommand(), gamble);
            addCommand(new RouletteCommand(), gamble);
            addCommand(new SlotsCommand(), gamble);
            addCommand(new CoinflipCommand(), gamble);
            addCommand(new GambleChancesCommand(), gamble);
            
            // Stock market commands (separate from gamble)
            GenericBaseCommand stock = GenericBaseCommand.of("stock", "Gambling");
            addCommand(new dev.coolbot.bot.interactions.commands.gambling.BuyCommand(), stock);
            addCommand(new dev.coolbot.bot.interactions.commands.gambling.SellCommand(), stock);
            addCommand(new dev.coolbot.bot.interactions.commands.gambling.PortfolioCommand(), stock);
            addCommand(new dev.coolbot.bot.interactions.commands.gambling.QuoteCommand(), stock);
        }
        if(config.getFeature(GuildFeatureType.VOTEROLE).isEnabled()){
            addCommand(new VoteRoleCommand());
        }
        if(config.getFeature(GuildFeatureType.RSICOMPARE).isEnabled()){
            GenericBaseCommand rsi = GenericBaseCommand.of("rsi", "Star Citizen");
            addCommand(new dev.coolbot.bot.interactions.commands.game.starcitizen.RsiLinkCommand(), rsi);
            addCommand(new dev.coolbot.bot.interactions.commands.game.starcitizen.RsiAdminUploadCommand(), rsi);
        }
        if(config.getFeature(GuildFeatureType.POLL).isEnabled()){
            GenericBaseCommand poll = GenericBaseCommand.of("poll", "Poll");
            addCommand(new PollLinkCommand(), poll);
        }
        if(config.getFeature(GuildFeatureType.GUILD_KB).isEnabled()){
            GenericBaseCommand kb = GenericBaseCommand.of("kb", "Guild KB");
            addCommand(new KbArticleCommand(), kb);
        }

        finalizeSubCommands();

        // Use the new batch update method that includes block commands
        updateAllCommands();


    }


    private void addCommand(CommandBase cmd, CommandBase subOf) {
        commands.add(cmd);
        List<CommandBase> commandBases = subCommands.get(subOf);
        try {
            commandBases.add(cmd);
        } catch (NullPointerException e) {
            commandBases = new ArrayList<>();
            commandBases.add(cmd);
        }

        subCommands.put(subOf, commandBases);
    }

    private void addCommand(CommandBase cmd) {
        boolean nameFound = this.commands.stream().anyMatch((it) -> it.getName().equalsIgnoreCase(cmd.getName()));

        if (nameFound) {
            throw new IllegalArgumentException("A command with this name already exists!");
        }
        commands.add(cmd);
        slashCommands.add(new CommandDataImpl(cmd.getLastName(), cmd.getShortHelp())
                .addOptions(cmd.getOptions())
                .setIntegrationTypes(cmd.getintegrationTypes())
                .setDefaultPermissions(cmd.getPerms()));
    }

    private void finalizeSubCommands() {
        for (CommandBase base : subCommands.keySet()) {
            List<SubcommandData> cmdList = new ArrayList<>();
            for (CommandBase cmd : subCommands.get(base)) {
                cmdList.add(new SubcommandData(cmd.getLastName(), cmd.getShortHelp())
                        .addOptions(cmd.getOptions()));
            }
            slashCommands.add(new CommandDataImpl(base.getName(), base.getShortHelp())
                    .addSubcommands(cmdList)
                    .setDefaultPermissions(base.getPerms())
                    .setIntegrationTypes(base.getintegrationTypes()));
        }
    }

    public List<CommandBase> getCommands() {
        return commands;
    }

    /**
     * Returns full slash command names (e.g. "roster list", "roster link") for this guild
     * so the AI can suggest only commands that exist.
     */
    public List<String> getFullCommandNames() {
        List<String> out = new ArrayList<>();
        Set<CommandBase> fromSubs = new HashSet<>();
        for (Map.Entry<CommandBase, List<CommandBase>> e : subCommands.entrySet()) {
            CommandBase parent = e.getKey();
            String parentName = parent != null ? parent.getName() : null;
            if (parentName == null || parentName.isBlank()) continue;
            for (CommandBase sub : e.getValue()) {
                if (sub != null) {
                    fromSubs.add(sub);
                    String subName = sub.getLastName();
                    out.add(parentName + (subName != null && !subName.isBlank() ? " " + subName : ""));
                }
            }
        }
        for (CommandBase cmd : commands) {
            if (cmd != null && !fromSubs.contains(cmd)) {
                String name = cmd.getName();
                if (name != null && !name.isBlank()) out.add(name);
            }
        }
        return out;
    }

    public GuildConfig getConfig() {
        return findGuildByID(guild.getId());
    }

    public List<Member> getMembers() {
        return guild.getMembers();
    }

    public List<GuildChannel> getChannels() {
        return guild.getChannels();
    }

    public List<Role> getRoles() {
        return guild.getRoles();
    }


    // Workflow Management Methods
    
    /**
     * Loads workflows from the database for this guild.
     */
    private void loadWorkflows() {
        try {
            this.workflows = workflowService.getWorkflowsByGuild(guild.getId());
        } catch (Exception e) {
            Log.error("Failed to load workflows for guild " + guild.getId(), e);
            this.workflows = new ArrayList<>();
        }
    }
    
    /**
     * Gets a workflow by name.
     */
    /**
     * Gets a workflow by its Discord command name (sanitized).
     * For SLASH_COMMAND workflows, compares against the sanitized command name from command_start node.
     * For other workflow types, compares against the workflow name.
     */
    public dev.coolbot.bot.db.objects.Workflow getWorkflowByName(String commandName) {
        // Normalize the command name for comparison (lowercase)
        String normalizedCommandName = commandName.toLowerCase();
        
        for (dev.coolbot.bot.db.objects.Workflow workflow : workflows) {
            if (workflow.getType() == dev.coolbot.bot.db.objects.Workflow.WorkflowType.SLASH_COMMAND) {
                // For slash commands, get the sanitized command name from toSlashCommandData
                net.dv8tion.jda.api.interactions.commands.build.SlashCommandData cmdData = workflow.toSlashCommandData();
                if (cmdData != null && normalizedCommandName.equals(cmdData.getName().toLowerCase())) {
                    return workflow;
                }
            } else {
                // For other workflow types, compare against workflow name
                if (normalizedCommandName.equals(workflow.getName() != null ? workflow.getName().toLowerCase() : "")) {
                    return workflow;
                }
            }
        }
        
        return null;
    }
    
    /**
     * Gets all workflows for this guild.
     */
    public List<dev.coolbot.bot.db.objects.Workflow> getWorkflows() {
        return new ArrayList<>(workflows);
    }
    
    /**
     * Reloads workflows from the database (called after workflow updates).
     */
    public void reloadWorkflows() {
        loadWorkflows();
        updateAllCommands(); // Re-register commands
    }
    
    // Analytics Cache Methods
    
    /**
     * Gets the analytics lock for a given key (used for thread-safe cache access).
     */
    public static Lock getAnalyticsLock(String key) {
        return analyticsLocks.get(key);
    }
    
    /**
     * Gets user analytics from cache or null if not found.
     */
    public UserAnalytics getUserAnalytics(String userId) {
        String key = userId + ":" + guild.getId();
        return userAnalyticsCache.get(key);
    }
    
    /**
     * Gets user analytics from cache or creates a new one if not found.
     * New analytics are created with all required buckets initialized.
     */
    public UserAnalytics getOrCreateUserAnalytics(String userId) {
        String key = userId + ":" + guild.getId();
        return userAnalyticsCache.computeIfAbsent(key, k -> {
            // Create new UserAnalytics with proper initialization
            UserAnalytics ua = new UserAnalytics(key);
            markUserDirty(userId);
            return ua;
        });
    }
    
    /**
     * Marks a user's analytics as dirty (modified) for the next flush.
     */
    public void markUserDirty(String userId) {
        String key = userId + ":" + guild.getId();
        dirtyUserKeys.add(key);
    }
    
    /**
     * Marks guild analytics as dirty (modified) for the next flush.
     */
    public void markGuildDirty() {
        guildAnalyticsDirty = true;
    }
    
    /**
     * Gets guild analytics from cache.
     */
    public GuildAnalytics getGuildAnalytics() {
        return guildAnalytics;
    }
    
    /**
     * Sets guild analytics in cache and marks as dirty.
     */
    public void setGuildAnalytics(GuildAnalytics guildAnalytics) {
        this.guildAnalytics = guildAnalytics;
        markGuildDirty();
    }
    
    /**
     * Gets all user analytics keys in the cache (for iteration by flush scheduler).
     */
    public Set<String> getUserAnalyticsKeys() {
        return new HashSet<>(userAnalyticsCache.keySet());
    }
    
    /**
     * Gets the set of dirty user keys (for flush scheduler).
     */
    public Set<String> getDirtyUserKeys() {
        return new HashSet<>(dirtyUserKeys);
    }
    
    /**
     * Gets and clears the set of dirty user keys (used by flush scheduler).
     */
    public Set<String> clearDirtyUserKeys() {
        Set<String> dirty = new HashSet<>(dirtyUserKeys);
        dirtyUserKeys.clear();
        return dirty;
    }
    
    /**
     * Gets and clears the guild analytics dirty flag (used by flush scheduler).
     */
    public boolean clearGuildAnalyticsDirty() {
        boolean wasDirty = guildAnalyticsDirty;
        guildAnalyticsDirty = false;
        return wasDirty;
    }

    /**
     * Adds a roster channel to the active roster channels map.
     */
    public void addRosterChannel(String channelId, String rosterId) {
        activeRosterChannels.put(channelId, rosterId);
    }

    /**
     * Removes a roster channel from the active roster channels map.
     */
    public void removeRosterChannel(String channelId) {
        activeRosterChannels.remove(channelId);
    }

    /**
     * Gets the roster ID for a given channel ID.
     */
    public String getRosterIdForChannel(String channelId) {
        String rosterId = activeRosterChannels.get(channelId);
        if (rosterId != null) {
            return rosterId;
        }
        // Recover from stale/partial in-memory mappings (throttled).
        long now = System.currentTimeMillis();
        if (activeRosterChannels.isEmpty() || (now - lastRosterChannelRefreshMs) > 60_000L) {
            loadActiveRosterChannelsFromDb();
        }
        return activeRosterChannels.get(channelId);
    }

    /**
     * Checks if a channel is a roster channel.
     */
    public boolean isRosterChannel(String channelId) {
        return getRosterIdForChannel(channelId) != null;
    }

    private void loadActiveRosterChannelsFromDb() {
        try {
            Map<String, String> latest = new HashMap<>();
            List<Roster> rosters = DBUtils.findRostersByServer(guild.getId());
            for (Roster roster : rosters) {
                if (roster == null || !roster.isStarted() || roster.isEnded()) {
                    continue;
                }
                Map<String, String> voiceChannels = roster.getVoiceChannels();
                if (voiceChannels == null || voiceChannels.isEmpty()) {
                    continue;
                }
                for (String channelId : voiceChannels.values()) {
                    if (channelId != null && !channelId.isBlank()) {
                        latest.put(channelId, roster.getSnowflakeID());
                    }
                }
            }
            activeRosterChannels.clear();
            activeRosterChannels.putAll(latest);
            lastRosterChannelRefreshMs = System.currentTimeMillis();
        } catch (Exception e) {
            Log.debug("Failed to preload active roster voice channels for guild " + guild.getId() + ": " + e.getMessage());
        }
    }

    /**
     * Records a roster signup in user analytics.
     */
    public void recordRosterSignup(String userId, String rosterId, String rosterName, String roleName, String status) {
        if (userAnalyticsCache == null) return;
        UserAnalytics ua = getOrCreateUserAnalytics(userId);
        Lock lock = getAnalyticsLock(userId + ":" + guild.getId());
        lock.lock();
        try {
            // Initialize list if null (old records from DB may not have this field)
            if (ua.getSignedUpRosters() == null) {
                ua.setSignedUpRosters(new java.util.ArrayList<>());
            }
            
            String nowIso = java.time.Instant.now().toString();
            dev.coolbot.bot.db.objects.UserAnalytics.RosterSignupEntry entry = 
                new dev.coolbot.bot.db.objects.UserAnalytics.RosterSignupEntry(rosterId, nowIso, rosterName, roleName, status);
            ua.getSignedUpRosters().add(entry);
            markUserDirty(userId);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Removes a roster signup from user analytics (when user leaves or selects none).
     */
    public void removeRosterSignup(String userId, String rosterId) {
        if (userAnalyticsCache == null) return;
        UserAnalytics ua = getOrCreateUserAnalytics(userId);
        Lock lock = getAnalyticsLock(userId + ":" + guild.getId());
        lock.lock();
        try {
            // Initialize list if null (old records from DB may not have this field)
            if (ua.getSignedUpRosters() == null) {
                ua.setSignedUpRosters(new java.util.ArrayList<>());
                return; // Nothing to remove if list was null
            }
            
            // Remove all signup entries for this roster (in case user had multiple signups)
            ua.getSignedUpRosters().removeIf(entry -> entry.getRosterId().equals(rosterId));
            markUserDirty(userId);
        } finally {
            lock.unlock();
        }
    }

}
