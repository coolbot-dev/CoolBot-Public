package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.RosterTimelineEntryUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.RosterTimelineEntry;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.interactions.commands.roster.RosterAttendanceHelper;
import dev.coolbot.bot.utils.GsonUtils;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds multi-roster archived attendance compare payloads for the dashboard.
 */
public final class RosterAttendanceCompareService {

    public static final int MAX_ROSTERS = 10;

    private RosterAttendanceCompareService() {}

    public record CompareResult(
            List<Map<String, Object>> rosters,
            List<Map<String, Object>> members,
            Map<String, Map<String, Map<String, Object>>> cells
    ) {}

    public static CompareResult buildCompare(String guildId, List<String> rosterIds) {
        if (rosterIds == null || rosterIds.isEmpty()) {
            throw new IllegalArgumentException("At least one roster id is required");
        }
        if (rosterIds.size() > MAX_ROSTERS) {
            throw new IllegalArgumentException("At most " + MAX_ROSTERS + " rosters allowed");
        }

        List<Roster> rosters = new ArrayList<>();
        for (String id : rosterIds) {
            Optional<Roster> arch = DBUtils.findArchiveRosterByID(id);
            if (arch.isEmpty() || !guildId.equals(arch.get().getGuildID())) {
                throw new IllegalArgumentException("Archive roster not found: " + id);
            }
            rosters.add(arch.get());
        }

        Map<String, Optional<VCTimelineChannel>> timelineCache = new HashMap<>();
        Set<String> allUserIds = new LinkedHashSet<>();

        for (Roster roster : rosters) {
            allUserIds.addAll(collectSignedUpUserIds(roster));
            allUserIds.addAll(collectAttendedUserIds(roster, timelineCache));
        }

        List<Map<String, Object>> rosterPayloads = new ArrayList<>();
        Map<String, Map<String, Map<String, Object>>> cells = new HashMap<>();

        for (Roster roster : rosters) {
            String rid = roster.getSnowflakeID();
            rosterPayloads.add(rosterSummary(roster));

            for (String userId : allUserIds) {
                Map<String, Object> cell = cellForUser(roster, userId, timelineCache);
                cells.computeIfAbsent(userId, k -> new HashMap<>()).put(rid, cell);
            }
        }

        List<Map<String, Object>> memberPayloads = new ArrayList<>();
        for (String userId : allUserIds) {
            Map<String, Object> m = new HashMap<>();
            m.put("userId", userId);
            putMemberProfile(rosters, userId, m);
            memberPayloads.add(m);
        }

        return new CompareResult(rosterPayloads, memberPayloads, cells);
    }

    private static Map<String, Object> rosterSummary(Roster roster) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", roster.getSnowflakeID());
        row.put("name", roster.getName() != null ? roster.getName() : "Untitled roster");
        row.put("startTime", roster.getStartTime());
        List<Map<String, Object>> notes = new ArrayList<>();
        for (RosterTimelineEntry entry : RosterTimelineEntryUtils.findManualNotesByRosterId(roster.getSnowflakeID())) {
            Map<String, Object> n = new HashMap<>();
            n.put("label", entry.getLabel());
            n.put("body", entry.getBody());
            n.put("eventAt", entry.getEventAt());
            notes.add(n);
        }
        row.put("notes", notes);
        return row;
    }

    private static Map<String, Object> cellForUser(
            Roster roster,
            String userId,
            Map<String, Optional<VCTimelineChannel>> timelineCache
    ) {
        String status = computeAttendanceStatus(roster, userId, timelineCache);
        long durationSec = RosterAttendanceHelper.voiceDurationSecondsFromTimelines(roster, userId, timelineCache);
        Map<String, Object> cell = new HashMap<>();
        cell.put("status", status);
        cell.put("durationSeconds", durationSec);
        boolean signedUp = collectSignedUpUserIds(roster).contains(userId);
        boolean attended = collectAttendedUserIds(roster, timelineCache).contains(userId);
        cell.put("signedUp", signedUp);
        cell.put("attended", attended);
        return cell;
    }

    public static Set<String> collectSignedUpUserIds(Roster roster) {
        Set<String> ids = new HashSet<>();
        if (roster == null) {
            return ids;
        }
        roster.syncRolesMapFromVCGroups();
        Map<String, Roster.RosterRole> roles = roster.getRoles();
        if (roles == null) {
            return ids;
        }
        for (Roster.RosterRole role : roles.values()) {
            if (role == null || "none".equals(role.getId()) || role.getMemberIDs() == null) {
                continue;
            }
            for (String uid : role.getMemberIDs()) {
                if (uid != null && !uid.isBlank()) {
                    ids.add(uid);
                }
            }
        }
        return ids;
    }

    public static Set<String> collectAttendedUserIds(Roster roster, Map<String, Optional<VCTimelineChannel>> timelineCache) {
        Set<String> ids = new HashSet<>();
        if (roster == null || roster.getVoiceTimelines() == null) {
            return ids;
        }
        for (VCTimelineChannel tl : roster.getVoiceTimelines().values()) {
            if (tl == null || tl.getEvents() == null) {
                continue;
            }
            for (String key : tl.getEvents().keySet()) {
                if (key != null && !key.isBlank() && !tl.getEvents().get(key).isEmpty()) {
                    ids.add(key);
                }
            }
        }
        return ids;
    }

    /**
     * Mirrors dashboard archive attendance: attended, no-show, crasher, wrong-role, or none.
     */
    public static String computeAttendanceStatus(
            Roster roster,
            String userId,
            Map<String, Optional<VCTimelineChannel>> timelineCache
    ) {
        Set<String> signedUp = collectSignedUpUserIds(roster);
        Set<String> attended = collectAttendedUserIds(roster, timelineCache);
        boolean signed = signedUp.contains(userId);
        boolean att = attended.contains(userId) || RosterAttendanceHelper.userHasVoiceTimelinePresence(roster, userId, timelineCache);

        if (!signed && att) {
            return "crasher";
        }
        if (signed && !att) {
            return "no-show";
        }
        if (signed && att) {
            Roster.RosterRole role = findRoleForUser(roster, userId);
            if (role != null && roster.getVoiceChannels() != null) {
                String vcGroup = role.getVcGroup();
                String channelId = roster.getVoiceChannels().get(vcGroup);
                if (channelId != null && roster.getVoiceTimelines() != null) {
                    VCTimelineChannel tl = roster.getVoiceTimelines().get(channelId);
                    if (tl != null && tl.getEvents() != null) {
                        List<VCTimelineChannel.VCTimelineEvent> userEvents =
                                RosterAttendanceHelper.eventsForUser(tl, userId);
                        if (userEvents.isEmpty()) {
                            return "wrong-role";
                        }
                        return "attended";
                    }
                }
            }
            return "attended";
        }
        return "none";
    }

    private static void putMemberProfile(List<Roster> rosters, String userId, Map<String, Object> m) {
        String displayName = null;
        String avatarUrl = null;
        String userName = null;
        for (Roster roster : rosters) {
            JsonObject root = JsonParser.parseString(GsonUtils.toJson(roster)).getAsJsonObject();
            if (!root.has("memberMap") || !root.get("memberMap").isJsonObject()) {
                continue;
            }
            JsonObject memberMap = root.getAsJsonObject("memberMap");
            if (!memberMap.has(userId) || !memberMap.get(userId).isJsonObject()) {
                continue;
            }
            JsonObject member = memberMap.getAsJsonObject(userId);
            if (displayName == null) {
                if (member.has("object_name") && !member.get("object_name").isJsonNull()) {
                    displayName = member.get("object_name").getAsString();
                } else if (member.has("user_name") && !member.get("user_name").isJsonNull()) {
                    displayName = member.get("user_name").getAsString();
                }
            }
            if (avatarUrl == null && member.has("avatar_url") && !member.get("avatar_url").isJsonNull()) {
                avatarUrl = member.get("avatar_url").getAsString();
            }
            if (userName == null && member.has("user_name") && !member.get("user_name").isJsonNull()) {
                userName = member.get("user_name").getAsString();
            }
            if (displayName != null && avatarUrl != null) {
                break;
            }
        }
        m.put("displayName", displayName != null ? displayName : userId);
        if (avatarUrl != null) {
            m.put("avatarUrl", avatarUrl);
        }
        if (userName != null) {
            m.put("userName", userName);
        }
    }

    private static Roster.RosterRole findRoleForUser(Roster roster, String userId) {
        roster.syncRolesMapFromVCGroups();
        Map<String, Roster.RosterRole> roles = roster.getRoles();
        if (roles == null) {
            return null;
        }
        for (Roster.RosterRole role : roles.values()) {
            if (role == null || role.getMemberIDs() == null) {
                continue;
            }
            if (role.getMemberIDs().contains(userId)) {
                return role;
            }
        }
        return null;
    }
}
