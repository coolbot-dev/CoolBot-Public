package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEventSchema;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RecurringRosterUtils;
import dev.coolbot.bot.db.dbutils.RosterVoteBoardConfigUtils;
import dev.coolbot.bot.db.dbutils.RosterVoteSlotUtils;
import dev.coolbot.bot.db.dbutils.RosterVoteUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterVote;
import dev.coolbot.bot.db.objects.RosterVoteBoardConfig;
import dev.coolbot.bot.db.objects.RosterVoteSlot;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.RosterUtil;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class RosterVoteService {

    public static final int DEFAULT_CLOSE_HOURS = 24;
    /** Delete per-user ballot rows after this much time past the slot's scheduled start (results stay on the slot via winnerTemplateId). */
    private static final long VOTE_BALLOT_PURGE_GRACE_AFTER_START_MS = 60L * 60 * 1000;
    private static final int PURGE_SLOTS_BATCH = 200;
    private static final int REPAIR_POSTED_BATCH = 100;
    private static final int MAX_TEMPLATES_PER_SLOT = 25;
    private static final int MAX_SLOT_OPTIONS = 10;
    private static final int BOARD_SLOT_COUNT = 5;
    private static final int MAX_BOARD_TEMPLATE_ROWS = 5;
    private static final int MAX_VOTE_HUB_TEMPLATE_ROWS = 8;
    private static final ZoneId DEFAULT_VOTE_TIME_ZONE = ZoneId.of("UTC");
    private static final DateTimeFormatter SLOT_OPTION_FORMATTER =
        DateTimeFormatter.ofPattern("MMM d, h:mm a z");

    private RosterVoteService() {}

    public static final class VoteSubmission {
        public final RosterVoteSlot slot;
        public final SlotResultsView results;

        public VoteSubmission(RosterVoteSlot slot, SlotResultsView results) {
            this.slot = slot;
            this.results = results;
        }
    }

    public static final class VoterEntryView {
        public final String userId;
        public final String templateId;

        public VoterEntryView(String userId, String templateId) {
            this.userId = userId;
            this.templateId = templateId;
        }
    }

    public static final class SlotResultsView {
        public final String slotId;
        public final List<SlotResultRowView> results;
        public final MyVoteView myVote;
        public final String leaderTemplateId;
        public final boolean tie;
        public final int totalVotes;
        /** Present only for roster create/manage viewers who may inspect ballots (dashboard/API). */
        public final List<VoterEntryView> voterBreakdown;

        public SlotResultsView(
            String slotId,
            List<SlotResultRowView> results,
            MyVoteView myVote,
            String leaderTemplateId,
            boolean tie,
            int totalVotes,
            List<VoterEntryView> voterBreakdown
        ) {
            this.slotId = slotId;
            this.results = results;
            this.myVote = myVote;
            this.leaderTemplateId = leaderTemplateId;
            this.tie = tie;
            this.totalVotes = totalVotes;
            this.voterBreakdown = voterBreakdown;
        }
    }

    public static final class SlotResultRowView {
        public final String templateId;
        public final String templateName;
        public final int count;

        public SlotResultRowView(String templateId, String templateName, int count) {
            this.templateId = templateId;
            this.templateName = templateName;
            this.count = count;
        }
    }

    public static final class MyVoteView {
        public final String templateId;

        public MyVoteView(String templateId) {
            this.templateId = templateId;
        }
    }

    public static final class BoardStatus {
        public final String guildId;
        public final String channelId;
        public final String messageId;
        public final String messageUrl;
        public final long updatedAtMs;
        public final boolean linked;
        public final List<BoardSlotSummary> slots;

        public BoardStatus(
            String guildId,
            String channelId,
            String messageId,
            String messageUrl,
            long updatedAtMs,
            boolean linked,
            List<BoardSlotSummary> slots
        ) {
            this.guildId = guildId;
            this.channelId = channelId;
            this.messageId = messageId;
            this.messageUrl = messageUrl;
            this.updatedAtMs = updatedAtMs;
            this.linked = linked;
            this.slots = slots;
        }

        public static BoardStatus unlinked(String guildId, List<BoardSlotSummary> slots) {
            return new BoardStatus(guildId, null, null, null, 0, false, slots);
        }
    }

    public static final class BoardSlotSummary {
        public final RosterVoteSlot slot;
        public final SlotResultsView results;
        public final String leaderLabel;
        public final int leaderCount;

        public BoardSlotSummary(RosterVoteSlot slot, SlotResultsView results, String leaderLabel, int leaderCount) {
            this.slot = slot;
            this.results = results;
            this.leaderLabel = leaderLabel;
            this.leaderCount = leaderCount;
        }
    }

    public static boolean isRosterVotingEnabled(Guild guild) {
        if (guild == null) return false;

        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) return false;

        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null || !rosterFeature.isEnabled()) return false;

        try {
            String value = rosterFeature.getOption("roster_voting_enabled").getValue();
            return "true".equalsIgnoreCase(value);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean canView(Member member, Guild guild) {
        return guild != null && member != null && RosterChecks.canView(guild.getId(), member);
    }

    public static boolean canManage(Member member, Guild guild) {
        return guild != null && member != null && RosterChecks.canManageGuild(guild.getId(), member);
    }

    public static List<RosterVoteSlot> listSlots(Guild guild, long fromMs, long toMs, String source) {
        if (guild == null) return List.of();
        finalizeOverdueSlotsForGuild(guild, source);
        return RosterVoteSlotUtils.findByGuildAndDateRange(guild.getId(), fromMs, toMs);
    }

    public static Optional<RosterVoteSlot> getSlot(Guild guild, String slotId, String source) {
        if (guild == null || slotId == null || slotId.isBlank()) {
            return Optional.empty();
        }

        finalizeOverdueSlotsForGuild(guild, source);
        return RosterVoteSlotUtils.findById(slotId).filter(slot -> guild.getId().equals(slot.getGuildId()));
    }

    public static List<RosterVoteSlot> getOpenSlotsForVoting(Guild guild, int limit, String source) {
        if (guild == null) return List.of();
        finalizeOverdueSlotsForGuild(guild, source);
        return RosterVoteSlotUtils.findUpcomingOpenSlots(
            guild.getId(),
            System.currentTimeMillis(),
            Math.min(MAX_SLOT_OPTIONS, Math.max(1, limit))
        );
    }

    public static SlotResultsView getSlotResults(RosterVoteSlot slot, String userId) {
        return getSlotResults(slot, userId, false);
    }

    public static SlotResultsView getSlotResults(RosterVoteSlot slot, String userId, boolean includeVoterBreakdown) {
        if (slot == null) {
            return new SlotResultsView(null, new ArrayList<>(), null, null, false, 0, null);
        }

        List<RosterVote> votes = RosterVoteUtils.findBySlotId(slot.getSnowflakeID());
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String templateId : slot.getTemplateIds()) {
            if (templateId != null && !templateId.isBlank()) {
                counts.put(templateId, 0);
            }
        }

        MyVoteView myVote = null;
        for (RosterVote vote : votes) {
            String templateId = vote.getTemplateId();
            if (templateId == null || !counts.containsKey(templateId)) {
                continue;
            }

            counts.put(templateId, counts.getOrDefault(templateId, 0) + 1);
            if (userId != null && userId.equals(vote.getUserId())) {
                myVote = new MyVoteView(templateId);
            }
        }

        int maxCount = 0;
        int leaderCount = 0;
        String leaderTemplateId = null;
        int totalVotes = 0;
        List<SlotResultRowView> rows = new ArrayList<>();
        Map<String, Integer> templateOrder = new HashMap<>();
        int ord = 0;
        for (String templateId : slot.getTemplateIds()) {
            if (templateId != null && !templateId.isBlank()) {
                templateOrder.put(templateId, ord++);
            }
        }
        for (String templateId : slot.getTemplateIds()) {
            if (templateId == null || templateId.isBlank()) continue;
            int count = counts.getOrDefault(templateId, 0);
            totalVotes += count;
            if (count > maxCount) {
                maxCount = count;
                leaderTemplateId = templateId;
                leaderCount = 1;
            } else if (count > 0 && count == maxCount) {
                leaderCount++;
            }

            rows.add(new SlotResultRowView(templateId, resolveTemplateName(templateId), count));
        }

        if (totalVotes > 0) {
            rows.sort(
                Comparator.<SlotResultRowView>comparingInt(row -> row.count)
                    .reversed()
                    .thenComparingInt(row -> templateOrder.getOrDefault(row.templateId, Integer.MAX_VALUE))
            );
        }

        List<VoterEntryView> voterBreakdown = null;
        if (includeVoterBreakdown) {
            voterBreakdown = new ArrayList<>();
            for (RosterVote vote : votes) {
                String tid = vote.getTemplateId();
                if (tid == null || !counts.containsKey(tid)) {
                    continue;
                }
                voterBreakdown.add(new VoterEntryView(vote.getUserId(), tid));
            }
            voterBreakdown.sort(Comparator.comparing(entry -> entry.userId));
        }

        return new SlotResultsView(
            slot.getSnowflakeID(),
            rows,
            myVote,
            maxCount > 0 ? leaderTemplateId : null,
            maxCount > 0 && leaderCount > 1,
            totalVotes,
            voterBreakdown
        );
    }

    public static VoteSubmission submitVote(
        Guild guild,
        String userId,
        String slotId,
        String templateId,
        String source,
        boolean includeViewerBallotBreakdown
    ) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild not found.");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("User ID is required.");
        }
        if (slotId == null || slotId.isBlank()) {
            throw new IllegalArgumentException("Slot ID is required.");
        }
        if (templateId == null || templateId.isBlank()) {
            throw new IllegalArgumentException("Template ID is required.");
        }

        RosterVoteSlot slot = requireSlot(guild, slotId);
        ensureOpenForVoting(guild, slot, source);
        if (!slot.getTemplateIds().contains(templateId)) {
            throw new IllegalArgumentException("Template is not available for this slot.");
        }

        RosterVoteUtils.upsertVoteBySlot(guild.getId(), userId, slotId, templateId);
        RosterVoteSlot latestSlot = RosterVoteSlotUtils.findById(slotId).orElse(slot);
        SlotResultsView viewerResults = getSlotResults(latestSlot, userId, includeViewerBallotBreakdown);
        SlotResultsView broadcastResults = getSlotResults(latestSlot, null, false);
        RealtimeEvents.publishRosterVoteSlotResultsUpdated(guild.getId(), latestSlot.getSnowflakeID(), broadcastResults, source);
        RealtimeEvents.publishRosterVoteSlotResultsUpdatedForUser(
            guild.getId(),
            userId,
            latestSlot.getSnowflakeID(),
            viewerResults,
            source
        );
        refreshLinkedBoard(guild);
        return new VoteSubmission(latestSlot, viewerResults);
    }

    /**
     * Ensures {@code postedRoster}'s organizer is the vote slot creator when {@link RosterVoteSlot#getOwnerUserId()} is set.
     * Otherwise leaves the roster as cloned from the template (legacy slots and non-dashboard creation).
     */
    public static void applyVoteSlotOwnerToPostedRoster(Roster postedRoster, RosterVoteSlot slot, Guild guild) {
        if (postedRoster == null || slot == null || guild == null) {
            return;
        }
        String ownerUserId = slot.getOwnerUserId();
        if (ownerUserId == null || ownerUserId.isBlank()) {
            return;
        }
        postedRoster.setOwnerID(ownerUserId);
        RosterUtil.hydrateOwnerFromGuild(postedRoster, guild);
    }

    public static RosterVoteSlot createSlot(Guild guild, long scheduledAtMs, Long voteClosesAtMs, List<String> templateIds, String ownerUserId, String source) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild not found.");
        }

        List<String> sanitizedTemplateIds = sanitizeTemplateIds(guild.getId(), templateIds);
        long resolvedVoteClose = validateSlotTiming(scheduledAtMs, voteClosesAtMs);

        RosterVoteSlot slot = new RosterVoteSlot(guild.getId());
        if (ownerUserId != null && !ownerUserId.isBlank()) {
            slot.setOwnerUserId(ownerUserId);
        }
        slot.setScheduledAtMs(scheduledAtMs);
        slot.setVoteClosesAtMs(resolvedVoteClose);
        slot.setTemplateIds(sanitizedTemplateIds);
        RosterVoteSlotUtils.insert(slot);

        RealtimeEvents.publishRosterVoteSlotUpdated(guild.getId(), "created", slot.getSnowflakeID(), slot, source);
        refreshLinkedBoard(guild);
        return slot;
    }

    public static RosterVoteSlot updateSlot(
        Guild guild,
        String slotId,
        Long scheduledAtMs,
        Long voteClosesAtMs,
        List<String> templateIds,
        boolean patchOwnerUserId,
        String ownerUserIdPatch,
        String source
    ) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild not found.");
        }

        RosterVoteSlot slot = requireSlot(guild, slotId);
        if (!RosterVoteSlot.STATUS_OPEN.equals(slot.getStatus())) {
            throw new IllegalArgumentException("Only open slots can be updated.");
        }

        long nextScheduledAtMs = scheduledAtMs != null ? scheduledAtMs : slot.getScheduledAtMs();
        List<String> nextTemplateIds = templateIds != null ? sanitizeTemplateIds(guild.getId(), templateIds) : slot.getTemplateIds();
        Long requestedVoteClose = voteClosesAtMs != null ? voteClosesAtMs : slot.getVoteClosesAtMs();
        long nextVoteClose = validateSlotTiming(nextScheduledAtMs, requestedVoteClose);

        slot.setScheduledAtMs(nextScheduledAtMs);
        slot.setVoteClosesAtMs(nextVoteClose);
        slot.setTemplateIds(nextTemplateIds);

        if (patchOwnerUserId) {
            if (ownerUserIdPatch == null || ownerUserIdPatch.isBlank()) {
                slot.setOwnerUserId(null);
            } else {
                Member organizer = guild.getMemberById(ownerUserIdPatch.trim());
                if (organizer == null) {
                    throw new IllegalArgumentException("Slot organizer must be a member of this guild.");
                }
                slot.setOwnerUserId(ownerUserIdPatch.trim());
            }
        }

        RosterVoteSlotUtils.update(slot);

        RosterVoteSlot latestSlot = RosterVoteSlotUtils.findById(slotId).orElse(slot);
        SlotResultsView results = getSlotResults(latestSlot, null);
        RealtimeEvents.publishRosterVoteSlotUpdated(guild.getId(), "updated", latestSlot.getSnowflakeID(), latestSlot, source);
        RealtimeEvents.publishRosterVoteSlotResultsUpdated(guild.getId(), latestSlot.getSnowflakeID(), results, source);
        refreshLinkedBoard(guild);
        return latestSlot;
    }

    public static void deleteSlot(Guild guild, String slotId, String source) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild not found.");
        }

        RosterVoteSlot slot = requireSlot(guild, slotId);
        if (!RosterVoteSlot.STATUS_OPEN.equals(slot.getStatus())) {
            throw new IllegalArgumentException("Only open slots can be deleted.");
        }

        RosterVoteSlotUtils.delete(slotId);
        RosterVoteUtils.deleteBySlotId(slotId);
        RealtimeEvents.publishRosterVoteSlotUpdated(guild.getId(), "deleted", slotId, null, source);
        refreshLinkedBoard(guild);
    }

    public static int finalizeOverdueSlots(String source) {
        long now = System.currentTimeMillis();
        int finalized = 0;
        for (RosterVoteSlot slot : RosterVoteSlotUtils.findOpenSlotsReadyToFinalize(now)) {
            Guild guild = Bot.jda.getGuildById(slot.getGuildId());
            if (guild == null) {
                continue;
            }

            try {
                if (finalizeSlotIfNeeded(guild, slot, source).isPresent()) {
                    finalized++;
                }
            } catch (Exception e) {
                Log.error("Failed to finalize roster vote slot " + slot.getSnowflakeID(), e);
            }
        }
        return finalized;
    }

    public static int finalizeOverdueSlotsForGuild(Guild guild, String source) {
        if (guild == null) return 0;

        int finalized = 0;
        long now = System.currentTimeMillis();
        for (RosterVoteSlot slot : RosterVoteSlotUtils.findOpenSlotsReadyToFinalize(now)) {
            if (!guild.getId().equals(slot.getGuildId())) {
                continue;
            }
            if (finalizeSlotIfNeeded(guild, slot, source).isPresent()) {
                finalized++;
            }
        }
        return finalized;
    }

    /**
     * Deletes slot ballot rows after the roster run has started (scheduled time + short grace).
     * Winner/template counts on the slot row are unaffected.
     */
    public static int purgeStaleVoteBallots(String source) {
        long cutoff = System.currentTimeMillis() - VOTE_BALLOT_PURGE_GRACE_AFTER_START_MS;
        List<RosterVoteSlot> slots =
            RosterVoteSlotUtils.findFinalizedSlotsScheduledBefore(cutoff, PURGE_SLOTS_BATCH);
        int ballotsRemoved = 0;
        for (RosterVoteSlot slot : slots) {
            int removed = RosterVoteUtils.deleteBallotsForSlot(slot.getSnowflakeID());
            ballotsRemoved += removed;
            if (removed <= 0) {
                continue;
            }
            try {
                Guild guild = Bot.jda.getGuildById(slot.getGuildId());
                if (guild != null) {
                    SlotResultsView results = getSlotResults(slot, null);
                    RealtimeEvents.publishRosterVoteSlotResultsUpdated(
                        guild.getId(),
                        slot.getSnowflakeID(),
                        results,
                        source
                    );
                }
            } catch (Exception ignored) {
                // Opportunistic UI refresh for connected dashboards
            }
        }
        return ballotsRemoved;
    }

    /** Clear posted roster pointers when the roster row was deleted from the DB (or wrong guild). */
    public static int repairPostedVoteSlotsMissingRosters(String source) {
        List<RosterVoteSlot> candidates = RosterVoteSlotUtils.findPostedSlotsWithPostedRosterId(REPAIR_POSTED_BATCH);
        int repaired = 0;
        for (RosterVoteSlot slot : candidates) {
            String rosterId = slot.getPostedRosterId();
            if (rosterId == null || rosterId.isBlank()) {
                continue;
            }
            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            boolean orphan = rosterOpt.isEmpty()
                || !slot.getGuildId().equals(rosterOpt.get().getGuildID());

            if (!orphan) {
                continue;
            }

            slot.setPostedRosterId(null);
            RosterVoteSlotUtils.update(slot);
            repaired++;

            Guild guild = Bot.jda.getGuildById(slot.getGuildId());
            if (guild != null) {
                SlotResultsView results = getSlotResults(slot, null);
                RealtimeEvents.publishRosterVoteSlotUpdated(guild.getId(), "updated", slot.getSnowflakeID(), slot, source);
                RealtimeEvents.publishRosterVoteSlotResultsUpdated(
                    guild.getId(),
                    slot.getSnowflakeID(),
                    results,
                    source
                );
                refreshLinkedBoard(guild);
            }
        }
        return repaired;
    }

    public static BoardStatus getBoardStatus(Guild guild) {
        if (guild == null) {
            return BoardStatus.unlinked(null, List.of());
        }

        finalizeOverdueSlotsForGuild(guild, RealtimeEventSchema.Source.SCHEDULER);
        Optional<RosterVoteBoardConfig> configOpt = RosterVoteBoardConfigUtils.findByGuildId(guild.getId());
        List<BoardSlotSummary> slotSummaries = buildBoardSlotSummaries(guild);

        if (configOpt.isEmpty()) {
            return BoardStatus.unlinked(guild.getId(), slotSummaries);
        }

        RosterVoteBoardConfig config = configOpt.get();
        return new BoardStatus(
            guild.getId(),
            config.getChannelId(),
            config.getMessageId(),
            config.getMessageId() != null && config.getChannelId() != null
                ? buildDiscordMessageUrl(guild.getId(), config.getChannelId(), config.getMessageId())
                : null,
            config.getUpdatedAtMs(),
            true,
            slotSummaries
        );
    }

    public static BoardStatus postOrRefreshBoard(Guild guild, TextChannel targetChannel) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild not found.");
        }
        if (targetChannel == null) {
            throw new IllegalArgumentException("Target channel is required.");
        }
        if (!guild.getId().equals(targetChannel.getGuild().getId())) {
            throw new IllegalArgumentException("Target channel must belong to this guild.");
        }

        Container board = buildBoardContainer(guild);
        Optional<RosterVoteBoardConfig> existingConfig = RosterVoteBoardConfigUtils.findByGuildId(guild.getId());
        if (existingConfig.isPresent()) {
            RosterVoteBoardConfig config = existingConfig.get();
            if (targetChannel.getId().equals(config.getChannelId()) && config.getMessageId() != null && !config.getMessageId().isBlank()) {
                try {
                    targetChannel.retrieveMessageById(config.getMessageId())
                        .complete()
                        .editMessage("")
                        .useComponentsV2()
                        .setComponents(board)
                        .complete();
                    config.setUpdatedAtMs(System.currentTimeMillis());
                    RosterVoteBoardConfigUtils.upsert(config);
                    return getBoardStatus(guild);
                } catch (Exception e) {
                    Log.warn("Roster vote board message missing for guild " + guild.getId() + ", creating a new one.");
                }
            }
        }

        Message message = targetChannel.sendMessage("").useComponentsV2().setComponents(board).complete();

        RosterVoteBoardConfig config = existingConfig.orElseGet(() -> new RosterVoteBoardConfig(guild.getId()));
        config.setChannelId(targetChannel.getId());
        config.setMessageId(message.getId());
        config.setUpdatedAtMs(System.currentTimeMillis());
        RosterVoteBoardConfigUtils.upsert(config);

        return getBoardStatus(guild);
    }

    public static BoardStatus refreshLinkedBoard(Guild guild) {
        if (guild == null) {
            return BoardStatus.unlinked(null, List.of());
        }

        Optional<RosterVoteBoardConfig> configOpt = RosterVoteBoardConfigUtils.findByGuildId(guild.getId());
        if (configOpt.isEmpty()) {
            return getBoardStatus(guild);
        }

        RosterVoteBoardConfig config = configOpt.get();
        if (config.getChannelId() == null || config.getMessageId() == null) {
            RosterVoteBoardConfigUtils.deleteByGuildId(guild.getId());
            return getBoardStatus(guild);
        }

        TextChannel channel = guild.getTextChannelById(config.getChannelId());
        if (channel == null) {
            RosterVoteBoardConfigUtils.deleteByGuildId(guild.getId());
            return getBoardStatus(guild);
        }

        try {
            channel.retrieveMessageById(config.getMessageId())
                .complete()
                .editMessage("")
                .useComponentsV2()
                .setComponents(buildBoardContainer(guild))
                .complete();
            config.setUpdatedAtMs(System.currentTimeMillis());
            RosterVoteBoardConfigUtils.upsert(config);
        } catch (Exception e) {
            RosterVoteBoardConfigUtils.deleteByGuildId(guild.getId());
            Log.warn("Roster vote board refresh failed for guild " + guild.getId() + ": " + e.getMessage());
        }

        return getBoardStatus(guild);
    }

    public static Container buildBoardContainer(Guild guild) {
        List<ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("# Roster Vote Board"));
        children.add(TextDisplay.of("Vote here, or on the [dashboard](" + buildDashboardVoteUrl(guild.getId()) + ")."));
        children.add(Separator.create(true, Separator.Spacing.LARGE));

        List<BoardSlotSummary> summaries = buildBoardSlotSummaries(guild);
        if (summaries.isEmpty()) {
            children.add(TextDisplay.of("No open vote slots right now."));
        } else {
            for (BoardSlotSummary summary : summaries) {
                children.add(TextDisplay.of(formatBoardSlotSummary(summary)));
                children.add(Separator.create(true, Separator.Spacing.SMALL));
            }
        }

        children.add(ActionRow.of(
            Button.primary("roster_vote_hub:" + guild.getId(), "Vote"),
            Button.secondary("roster_vote_board_refresh:" + guild.getId(), "Refresh")
        ));
        return Container.of(children);
    }

    public static Container buildVoteHubContainer(Guild guild, String userId, String selectedSlotId, String notice) {
        List<ContainerChildComponent> children = new ArrayList<>();
        ZoneId viewerZone = resolveUserTimeZone(userId);
        children.add(TextDisplay.of("# Roster Voting"));
        children.add(TextDisplay.of("[Open on dashboard](" + buildDashboardVoteUrl(guild.getId()) + ")"));
        children.add(TextDisplay.of(
            DEFAULT_VOTE_TIME_ZONE.equals(viewerZone)
                ? "Times below use **UTC**. Set `/timezone timezone:<name>` to see slot labels in your timezone."
                : "Times below use **" + viewerZone.getId() + "**."
        ));
        if (notice != null && !notice.isBlank()) {
            children.add(TextDisplay.of(notice));
        }
        children.add(Separator.create(true, Separator.Spacing.LARGE));

        List<RosterVoteSlot> openSlots = getOpenSlotsForVoting(guild, MAX_SLOT_OPTIONS, RealtimeEventSchema.Source.DISCORD);
        if (openSlots.isEmpty()) {
            children.add(TextDisplay.of("No open vote slots right now."));
            return Container.of(children);
        }

        List<BoardSlotSummary> boardSummaries = buildBoardSlotSummaries(guild);
        if (!boardSummaries.isEmpty()) {
            children.add(TextDisplay.of("## Open slots"));
            for (int i = 0; i < boardSummaries.size(); i++) {
                BoardSlotSummary summary = boardSummaries.get(i);
                children.add(TextDisplay.of(formatBoardSlotSummary(summary)));
                if (i < boardSummaries.size() - 1) {
                    children.add(Separator.create(true, Separator.Spacing.SMALL));
                }
            }
            children.add(Separator.create(true, Separator.Spacing.LARGE));
        }

        RosterVoteSlot selectedSlot = null;
        if (selectedSlotId != null && !selectedSlotId.isBlank()) {
            selectedSlot = openSlots.stream()
                .filter(slot -> slot.getSnowflakeID().equals(selectedSlotId))
                .findFirst()
                .orElse(null);
        }
        if (selectedSlot == null) {
            selectedSlot = openSlots.get(0);
        }

        String activeSlotId = selectedSlot.getSnowflakeID();

        if (openSlots.size() > 1) {
            children.add(ActionRow.of(buildSlotSelectMenu(guild.getId(), openSlots, activeSlotId, viewerZone)));
            children.add(Separator.create(true, Separator.Spacing.LARGE));
        }

        SlotResultsView results = getSlotResults(selectedSlot, userId);
        children.add(TextDisplay.of(formatVoteHubSlotDetails(selectedSlot, results)));

        if (RosterVoteSlot.STATUS_OPEN.equals(selectedSlot.getStatus())
            && selectedSlot.getVoteClosesAtMs() != null
            && selectedSlot.getVoteClosesAtMs() > System.currentTimeMillis()) {
            children.add(ActionRow.of(
                buildTemplateSelectMenu(guild.getId(), selectedSlot, results.myVote != null ? results.myVote.templateId : null)
            ));
        }

        return Container.of(children);
    }

    public static Optional<RosterVoteSlot> finalizeSlotIfNeeded(Guild guild, RosterVoteSlot slot, String source) {
        if (guild == null || slot == null) return Optional.empty();
        if (!guild.getId().equals(slot.getGuildId())) return Optional.empty();

        RosterVoteSlot latest = RosterVoteSlotUtils.findById(slot.getSnowflakeID()).orElse(slot);
        if (!guild.getId().equals(latest.getGuildId())) return Optional.empty();
        if (!RosterVoteSlot.STATUS_OPEN.equals(latest.getStatus())) return Optional.empty();

        long now = System.currentTimeMillis();
        boolean votingEnded =
            latest.getVoteClosesAtMs() != null && latest.getVoteClosesAtMs() <= now;
        boolean eventStarted =
            latest.getScheduledAtMs() != null && latest.getScheduledAtMs() <= now;

        // Normal path: finalize after vote closes. Fallback: event start passed but slot still open (clock skew,
        // legacy rows with null vote close, etc.) - still pick a winner from current ballots.
        if (!votingEnded && !eventStarted) return Optional.empty();

        SlotResultsView results = getSlotResults(latest, null);
        String winnerTemplateId = results.totalVotes > 0 ? results.leaderTemplateId : null;

        latest.setWinnerTemplateId(winnerTemplateId);
        latest.setPostedRosterId(null);

        if (winnerTemplateId == null) {
            latest.setStatus(RosterVoteSlot.STATUS_CLOSED);
            RosterVoteSlotUtils.update(latest);
            publishLifecycleUpdates(guild, latest, results, source, null);
            return Optional.of(latest);
        }

        Optional<Roster> templateOpt = DBUtils.findRosterByID(winnerTemplateId)
            .filter(Roster::isTemplate)
            .filter(template -> guild.getId().equals(template.getGuildID()));
        if (templateOpt.isEmpty()) {
            latest.setStatus(RosterVoteSlot.STATUS_CLOSED);
            RosterVoteSlotUtils.update(latest);
            publishLifecycleUpdates(guild, latest, results, source, null);
            return Optional.of(latest);
        }

        String defaultChannelId = resolveDefaultRosterChannelId(guild);
        if (defaultChannelId == null) {
            latest.setStatus(RosterVoteSlot.STATUS_CLOSED);
            RosterVoteSlotUtils.update(latest);
            publishLifecycleUpdates(guild, latest, results, source, null);
            return Optional.of(latest);
        }

        TextChannel channel = guild.getTextChannelById(defaultChannelId);
        if (channel == null) {
            latest.setStatus(RosterVoteSlot.STATUS_CLOSED);
            RosterVoteSlotUtils.update(latest);
            publishLifecycleUpdates(guild, latest, results, source, null);
            return Optional.of(latest);
        }

        Roster postedRoster = null;
        Message postedMessage = null;
        try {
            long startTimeSeconds = latest.getScheduledAtMs() != null ? latest.getScheduledAtMs() / 1000 : 0;
            postedRoster = RecurringRosterUtils.createInstanceFromTemplate(templateOpt.get(), startTimeSeconds);
            applyVoteSlotOwnerToPostedRoster(postedRoster, latest, guild);
            postedRoster.setDraft(false);
            postedRoster.setChannelID(channel.getId());
            postedRoster.updateSelf();

            postedMessage = channel.sendMessage("").useComponentsV2().setComponents(postedRoster.asContainer()).complete();
            postedRoster.setMessageID(postedMessage.getId());
            postedRoster.updateSelf();
            latest.setStatus(RosterVoteSlot.STATUS_POSTED);
            latest.setPostedRosterId(postedRoster.getSnowflakeID());
        } catch (Exception e) {
            latest.setStatus(RosterVoteSlot.STATUS_CLOSED);
            latest.setPostedRosterId(null);
            cleanupPostedRosterFailure(postedRoster, postedMessage);
            postedRoster = null;
            Log.error("Failed to post winning roster for slot " + latest.getSnowflakeID(), e);
        }

        RosterVoteSlotUtils.update(latest);
        publishLifecycleUpdates(guild, latest, results, source, postedRoster);
        return Optional.of(latest);
    }

    private static void ensureOpenForVoting(Guild guild, RosterVoteSlot slot, String source) {
        finalizeSlotIfNeeded(guild, slot, source);
        RosterVoteSlot latestSlot = RosterVoteSlotUtils.findById(slot.getSnowflakeID()).orElse(slot);
        if (!RosterVoteSlot.STATUS_OPEN.equals(latestSlot.getStatus())) {
            throw new IllegalArgumentException("Voting has already ended for this slot.");
        }
        if (latestSlot.getVoteClosesAtMs() != null && latestSlot.getVoteClosesAtMs() <= System.currentTimeMillis()) {
            throw new IllegalArgumentException("Voting has already ended for this slot.");
        }
    }

    private static void publishLifecycleUpdates(Guild guild, RosterVoteSlot slot, SlotResultsView results, String source, Roster postedRoster) {
        RealtimeEvents.publishRosterVoteSlotUpdated(guild.getId(), "updated", slot.getSnowflakeID(), slot, source);
        RealtimeEvents.publishRosterVoteSlotResultsUpdated(guild.getId(), slot.getSnowflakeID(), results, source);
        if (postedRoster != null) {
            RealtimeEvents.publishRosterUpdated(
                guild.getId(),
                postedRoster.getSnowflakeID(),
                "published",
                null,
                source,
                postedRoster
            );
            RosterNotificationService.sendLinkNotifications(postedRoster, guild);
        }
        refreshLinkedBoard(guild);
    }

    private static void cleanupPostedRosterFailure(Roster postedRoster, Message postedMessage) {
        if (postedMessage != null) {
            try {
                postedMessage.delete().complete();
            } catch (Exception cleanupError) {
                Log.warn("Failed to delete partial roster vote message " + postedMessage.getId() + ": " + cleanupError.getMessage());
            }
        }

        if (postedRoster != null && postedRoster.getSnowflakeID() != null) {
            try {
                DBUtils.deleteRosterByID(postedRoster.getSnowflakeID());
            } catch (Exception cleanupError) {
                Log.warn("Failed to delete partial roster vote roster " + postedRoster.getSnowflakeID() + ": " + cleanupError.getMessage());
            }
        }
    }

    private static List<BoardSlotSummary> buildBoardSlotSummaries(Guild guild) {
        List<BoardSlotSummary> summaries = new ArrayList<>();
        List<RosterVoteSlot> openSlots = RosterVoteSlotUtils.findUpcomingOpenSlots(guild.getId(), System.currentTimeMillis(), BOARD_SLOT_COUNT);
        for (RosterVoteSlot slot : openSlots) {
            SlotResultsView results = getSlotResults(slot, null);
            String leaderLabel = results.leaderTemplateId != null ? resolveTemplateName(results.leaderTemplateId) : null;
            int leaderCount = results.results.stream()
                .filter(row -> row.templateId != null && row.templateId.equals(results.leaderTemplateId))
                .map(row -> row.count)
                .findFirst()
                .orElse(0);
            summaries.add(new BoardSlotSummary(slot, results, leaderLabel, leaderCount));
        }
        summaries.sort(Comparator.comparingLong(summary -> summary.slot.getScheduledAtMs() != null ? summary.slot.getScheduledAtMs() : Long.MAX_VALUE));
        return summaries;
    }

    private static String formatBoardSlotSummary(BoardSlotSummary summary) {
        RosterVoteSlot slot = summary.slot;
        StringBuilder text = new StringBuilder();
        text.append("## <t:").append(toDiscordSeconds(slot.getScheduledAtMs())).append(":F>\n");
        if (slot.getVoteClosesAtMs() != null) {
            text.append("Closes <t:").append(toDiscordSeconds(slot.getVoteClosesAtMs())).append(":R>\n");
        }

        if (summary.results.totalVotes == 0) {
            text.append("No votes yet.\n");
        } else if (summary.results.tie) {
            text.append("Leader: tie at ").append(summary.leaderCount).append(" vote");
            if (summary.leaderCount != 1) text.append('s');
            text.append(".\n");
        } else {
            text.append("Leader: **").append(summary.leaderLabel).append("** with ")
                .append(summary.leaderCount).append(" vote");
            if (summary.leaderCount != 1) text.append('s');
            text.append(".\n");
        }

        if (!summary.results.results.isEmpty()) {
            text.append("\n### Candidates\n");
            int visibleRows = Math.min(summary.results.results.size(), MAX_BOARD_TEMPLATE_ROWS);
            for (int i = 0; i < visibleRows; i++) {
                SlotResultRowView row = summary.results.results.get(i);
                text.append("- **").append(resolveTemplateName(row.templateId)).append("**: ").append(row.count).append(" vote");
                if (row.count != 1) text.append('s');
                text.append('\n');
            }
            if (summary.results.results.size() > visibleRows) {
                int more = summary.results.results.size() - visibleRows;
                text.append("- …and ").append(more).append(" more option");
                if (more != 1) text.append('s');
                text.append('\n');
            }
        }
        return text.toString();
    }

    private static String formatVoteHubSlotDetails(RosterVoteSlot slot, SlotResultsView results) {
        StringBuilder text = new StringBuilder();
        text.append("## <t:").append(toDiscordSeconds(slot.getScheduledAtMs())).append(":F>\n");
        if (slot.getVoteClosesAtMs() != null) {
            text.append("Voting closes <t:").append(toDiscordSeconds(slot.getVoteClosesAtMs())).append(":R>\n");
        }
        text.append("Status: ").append(slot.getStatus()).append("\n");
        if (results.myVote != null) {
            text.append("Your vote: **").append(resolveTemplateName(results.myVote.templateId)).append("**\n");
        }
        if (results.leaderTemplateId != null) {
            int leaderVotes = results.results.stream()
                .filter(row -> results.leaderTemplateId.equals(row.templateId))
                .map(row -> row.count)
                .findFirst()
                .orElse(0);
            text.append("Current leader: **").append(resolveTemplateName(results.leaderTemplateId)).append("**");
            if (leaderVotes > 0) {
                text.append(" (").append(leaderVotes).append(" vote");
                if (leaderVotes != 1) text.append('s');
                text.append(')');
            }
            if (results.tie) {
                text.append(" [tied]");
            }
            text.append('\n');
        }
        if (slot.getWinnerTemplateId() != null) {
            text.append("Winner: **").append(resolveTemplateName(slot.getWinnerTemplateId())).append("**\n");
        }
        if (slot.getPostedRosterId() != null) {
            text.append("Posted roster ID: `").append(slot.getPostedRosterId()).append("`\n");
        }

        text.append("\n### Candidates\n");
        int visibleRows = Math.min(results.results.size(), MAX_VOTE_HUB_TEMPLATE_ROWS);
        for (int i = 0; i < visibleRows; i++) {
            SlotResultRowView row = results.results.get(i);
            text.append("- **").append(resolveTemplateName(row.templateId)).append("**: ")
                .append(row.count).append(" vote");
            if (row.count != 1) text.append('s');
            if (results.myVote != null && row.templateId.equals(results.myVote.templateId)) {
                text.append(" (your vote)");
            }
            if (results.leaderTemplateId != null && row.templateId.equals(results.leaderTemplateId) && row.count > 0) {
                text.append(results.tie ? " (tied lead)" : " (leading)");
            }
            text.append('\n');
        }
        if (results.totalVotes == 0) {
            text.append("- No votes yet.\n");
        }
        if (results.results.size() > visibleRows) {
            text.append("- ...and ").append(results.results.size() - visibleRows).append(" more option");
            if (results.results.size() - visibleRows != 1) text.append('s');
            text.append(" in the menu below.\n");
        }
        if (results.tie && results.totalVotes > 0) {
            text.append("\n-# Ties are broken by template order on the slot.\n");
        }
        return text.toString();
    }

    private static StringSelectMenu buildSlotSelectMenu(String guildId, List<RosterVoteSlot> slots, String selectedSlotId, ZoneId viewerZone) {
        List<SelectOption> options = new ArrayList<>();
        for (RosterVoteSlot slot : slots) {
            String description = slot.getVoteClosesAtMs() != null
                ? "Closes " + selectSlotLabel(slot.getVoteClosesAtMs(), viewerZone)
                : "Vote slot";
            SelectOption option = SelectOption.of(trimTo100(selectSlotLabel(slot, viewerZone)), slot.getSnowflakeID())
                .withDescription(trimTo100(description));
            if (slot.getSnowflakeID().equals(selectedSlotId)) {
                option = option.withDefault(true);
            }
            options.add(option);
        }

        return StringSelectMenu.create("roster_vote_slot_select:" + guildId)
            .addOptions(options)
            .setPlaceholder("Which slot?")
            .setRequiredRange(1, 1)
            .build();
    }

    private static StringSelectMenu buildTemplateSelectMenu(String guildId, RosterVoteSlot slot, String selectedTemplateId) {
        List<SelectOption> options = new ArrayList<>();
        for (String templateId : slot.getTemplateIds()) {
            SelectOption option = SelectOption.of(trimTo100(resolveTemplateName(templateId)), templateId);
            if (templateId.equals(selectedTemplateId)) {
                option = option.withDefault(true);
            }
            options.add(option);
        }

        return StringSelectMenu.create("roster_vote_template_select:" + guildId + ":" + slot.getSnowflakeID())
            .addOptions(options)
            .setPlaceholder("Pick a roster")
            .setRequiredRange(1, 1)
            .build();
    }

    private static RosterVoteSlot requireSlot(Guild guild, String slotId) {
        return RosterVoteSlotUtils.findById(slotId)
            .filter(slot -> guild.getId().equals(slot.getGuildId()))
            .orElseThrow(() -> new IllegalArgumentException("Slot not found."));
    }

    private static String resolveTemplateName(String templateId) {
        return DBUtils.findRosterByID(templateId)
            .map(Roster::getName)
            .filter(name -> name != null && !name.isBlank())
            .orElse(templateId);
    }

    private static String resolveDefaultRosterChannelId(Guild guild) {
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) return null;

        GuildFeature rosterFeature = guildManager.getConfig().getFeature(GuildFeatureType.ROSTER);
        if (rosterFeature == null) return null;

        try {
            String defaultChannel = rosterFeature.getOption("default_channel").getValue();
            if (defaultChannel == null || defaultChannel.equals("DEFAULT_VALUE") || defaultChannel.equals("unknown")) {
                return null;
            }
            return defaultChannel;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String buildDashboardVoteUrl(String guildId) {
        return dev.coolbot.bot.utils.DashboardUrls.guild(guildId, "/roster/vote");
    }

    private static String buildDiscordMessageUrl(String guildId, String channelId, String messageId) {
        return "https://discord.com/channels/" + guildId + "/" + channelId + "/" + messageId;
    }

    private static long toDiscordSeconds(Long millis) {
        if (millis == null) return 0;
        return Math.max(0, millis / 1000);
    }

    private static String trimTo100(String value) {
        if (value == null) return "";
        return value.length() > 100 ? value.substring(0, 97) + "..." : value;
    }

    private static ZoneId resolveUserTimeZone(String userId) {
        if (userId == null || userId.isBlank()) {
            return DEFAULT_VOTE_TIME_ZONE;
        }

        try {
            String timezone = UsersUtils.findUserByID(userId).getTimezone();
            if (timezone != null && !timezone.isBlank()) {
                return ZoneId.of(timezone.trim());
            }
        } catch (Exception ignored) {
            return DEFAULT_VOTE_TIME_ZONE;
        }

        return DEFAULT_VOTE_TIME_ZONE;
    }

    private static String selectSlotLabel(RosterVoteSlot slot, ZoneId zoneId) {
        return SLOT_OPTION_FORMATTER.withZone(zoneId).format(Instant.ofEpochMilli(slot.getScheduledAtMs()));
    }

    private static String selectSlotLabel(Long millis, ZoneId zoneId) {
        return SLOT_OPTION_FORMATTER.withZone(zoneId).format(Instant.ofEpochMilli(millis != null ? millis : 0));
    }

    private static List<String> sanitizeTemplateIds(String guildId, List<String> templateIds) {
        if (templateIds == null || templateIds.isEmpty()) {
            throw new IllegalArgumentException("Select at least one template.");
        }

        Set<String> deduped = new LinkedHashSet<>();
        for (String templateId : templateIds) {
            if (templateId == null || templateId.isBlank()) {
                continue;
            }

            Optional<Roster> templateOpt = DBUtils.findRosterByID(templateId)
                .filter(Roster::isTemplate)
                .filter(template -> guildId.equals(template.getGuildID()));
            if (templateOpt.isEmpty()) {
                throw new IllegalArgumentException("Template " + templateId + " is not a template in this guild.");
            }

            deduped.add(templateId);
        }

        if (deduped.isEmpty()) {
            throw new IllegalArgumentException("Select at least one template.");
        }
        if (deduped.size() > MAX_TEMPLATES_PER_SLOT) {
            throw new IllegalArgumentException("A slot can have at most " + MAX_TEMPLATES_PER_SLOT + " templates.");
        }

        return new ArrayList<>(deduped);
    }

    private static long validateSlotTiming(long scheduledAtMs, Long voteClosesAtMs) {
        long now = System.currentTimeMillis();
        if (scheduledAtMs <= now) {
            throw new IllegalArgumentException("Scheduled time must be in the future.");
        }

        long resolvedVoteClose = voteClosesAtMs != null && voteClosesAtMs > 0
            ? voteClosesAtMs
            : scheduledAtMs - DEFAULT_CLOSE_HOURS * 60L * 60L * 1000L;

        if (resolvedVoteClose <= now) {
            throw new IllegalArgumentException("Vote close time must be in the future.");
        }
        if (resolvedVoteClose >= scheduledAtMs) {
            throw new IllegalArgumentException("Vote close time must be before the slot starts.");
        }

        return resolvedVoteClose;
    }
}
