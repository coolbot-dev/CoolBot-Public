package dev.coolbot.bot.interactions.commands.shared;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.FeatureRoleUtil;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;

import java.util.HashMap;
import java.util.Map;

public final class VoteRoleCommandSupport {

    static final String VOTE_STORAGE_KEY = "voterole_votes";
    static final String CURRENT_WINNER_KEY = "current_winner";

    private VoteRoleCommandSupport() {}

    public static void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.isFromGuild()) {
            ctx.respondE("This command can only be used in a guild.");
            return;
        }

        GuildFeature voteroleFeature = ctx.getGuildConfig().getFeature(GuildFeatureType.VOTEROLE);
        if (!voteroleFeature.isEnabled()) {
            ctx.respondE("VoteRole is not enabled in this guild.");
            return;
        }

        String roleId = voteroleFeature.getOption("role").getValue();
        if (!FeatureRoleUtil.isConfiguredRoleId(roleId)) {
            ctx.respondE("VoteRole is not properly configured. Please set the role in the feature options.");
            return;
        }

        Guild guild = ctx.getGuild();
        Role role = guild.getRoleById(roleId);
        if (role == null) {
            ctx.respondE("The configured role could not be found.");
            return;
        }

        String voterId = ctx.getUser().getId();
        User targetUser = ctx.getOptions("user").getAsUser();
        String votedForId = targetUser.getId();

        if (voterId.equals(votedForId)) {
            ctx.respondE("You cannot vote for yourself.");
            return;
        }

        Member targetMember = guild.getMemberById(votedForId);
        if (targetMember == null) {
            ctx.respondE("The user you're trying to vote for is not in this guild.");
            return;
        }

        GuildConfig config = ctx.getGuildConfig();
        String oldVotedForId = (String) config.getStorageItem(VOTE_STORAGE_KEY, voterId);
        config.putStorageItem(VOTE_STORAGE_KEY, voterId, votedForId);

        Map<String, Object> votesStorage = config.getStorage(VOTE_STORAGE_KEY);
        Map<String, Integer> voteCounts = calculateVoteCounts(votesStorage);
        String currentWinnerId = (String) config.getStorageItem(VOTE_STORAGE_KEY, CURRENT_WINNER_KEY);
        String newWinnerId = determineWinner(voteCounts, currentWinnerId);

        updateRoleAssignments(guild, role, config, currentWinnerId, newWinnerId);
        GuildsUtils.updateGuildByConfigObject(config);

        String oldVoteMessage = "";
        if (oldVotedForId != null && !oldVotedForId.equals(votedForId)) {
            User oldVotedForUser = ctx.getJDA().getUserById(oldVotedForId);
            if (oldVotedForUser != null) {
                oldVoteMessage = String.format(" (changed from %s)", oldVotedForUser.getAsMention());
            }
        }

        int votesForTarget = voteCounts.getOrDefault(votedForId, 0);
        ctx.respondE(String.format("You voted for %s%s. They now have %d vote(s).",
            targetUser.getAsMention(), oldVoteMessage, votesForTarget));
    }

    static Map<String, Integer> calculateVoteCounts(Map<String, Object> votesStorage) {
        Map<String, Integer> voteCounts = new HashMap<>();
        if (votesStorage == null || votesStorage.isEmpty()) {
            return voteCounts;
        }
        for (Map.Entry<String, Object> entry : votesStorage.entrySet()) {
            if (CURRENT_WINNER_KEY.equals(entry.getKey())) {
                continue;
            }
            Object votedForObj = entry.getValue();
            if (votedForObj instanceof String votedFor && !votedFor.isBlank()) {
                voteCounts.put(votedFor, voteCounts.getOrDefault(votedFor, 0) + 1);
            }
        }
        return voteCounts;
    }

    static String determineWinner(Map<String, Integer> voteCounts, String currentWinnerId) {
        String newWinnerId = null;
        int maxVotes = 0;
        for (Map.Entry<String, Integer> entry : voteCounts.entrySet()) {
            if (entry.getValue() > maxVotes) {
                maxVotes = entry.getValue();
                newWinnerId = entry.getKey();
            } else if (entry.getValue() == maxVotes && newWinnerId != null && entry.getKey().equals(currentWinnerId)) {
                newWinnerId = currentWinnerId;
            }
        }
        return newWinnerId;
    }

    private static void updateRoleAssignments(Guild guild, Role role, GuildConfig config, String currentWinnerId, String newWinnerId) {
        if (newWinnerId != null && !newWinnerId.equals(currentWinnerId)) {
            if (currentWinnerId != null) {
                Member oldWinner = guild.getMemberById(currentWinnerId);
                if (oldWinner != null && oldWinner.getRoles().contains(role)) {
                    guild.removeRoleFromMember(oldWinner, role).queue(success -> {}, failure ->
                            Log.warn("Failed to remove vote role from previous winner | " + Log.memberContext(oldWinner)
                                    + " roleId=" + role.getId()
                                    + " error=" + failure.getMessage()));
                }
            }

            Member newWinner = guild.getMemberById(newWinnerId);
            if (newWinner != null) {
                guild.addRoleToMember(newWinner, role).queue(success -> {}, failure ->
                        Log.warn("Failed to add vote role to new winner | " + Log.memberContext(newWinner)
                                + " roleId=" + role.getId()
                                + " error=" + failure.getMessage()));
            }
            config.putStorageItem(VOTE_STORAGE_KEY, CURRENT_WINNER_KEY, newWinnerId);
        } else if (newWinnerId == null && currentWinnerId != null) {
            Member currentWinner = guild.getMemberById(currentWinnerId);
            if (currentWinner != null && currentWinner.getRoles().contains(role)) {
                guild.removeRoleFromMember(currentWinner, role).queue(success -> {}, failure ->
                        Log.warn("Failed to remove vote role when clearing winner | " + Log.memberContext(currentWinner)
                                + " roleId=" + role.getId()
                                + " error=" + failure.getMessage()));
            }
            config.putStorageItem(VOTE_STORAGE_KEY, CURRENT_WINNER_KEY, null);
        }
    }
}
