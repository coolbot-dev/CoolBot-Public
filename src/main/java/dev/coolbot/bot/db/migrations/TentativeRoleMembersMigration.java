package dev.coolbot.bot.db.migrations;

import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.*;

/**
 * Migration to:
 * 1. Trim all role and VC group names in archived rosters
 * 2. Move members from roles with "Tentative", "Maybe", or "Late" in the name to another random role as tentative
 * 3. Delete those tentative/maybe/late roles
 * 
 * To run this migration, call:
 *   TentativeRoleMembersMigration.runMigration();
 * 
 * The migration will:
 * 1. Iterate through all archived rosters in the roster_archive collection
 * 2. Trim all role names and VC group names
 * 3. Find roles whose names contain "tentative", "maybe", or "late" (case-insensitive)
 * 4. Move all members (both regular and tentative) from those roles to another random role in the roster as tentative
 * 5. Delete the tentative/maybe/late roles
 * 6. Save updated rosters back to the database
 * 
 * The migration has a hasRun flag to prevent running multiple times in the same session.
 * To re-run, restart the bot or reset the flag.
 */
public class TentativeRoleMembersMigration {
    
    // Flag to ensure migration only runs once
    private static boolean hasRun = false;
    
    // Keywords to check in role names (case-insensitive)
    private static final Set<String> TENTATIVE_KEYWORDS = Set.of("tentative", "maybe", "late");
    
    public static void runMigration() {
        if (hasRun) {
            Log.info("TentativeRoleMembersMigration already completed, skipping");
            return;
        }
        
        Log.info("Starting TentativeRoleMembersMigration for archived rosters");
        hasRun = true;
        
        try {
            // Get all archived rosters
            MongoCollection<Document> archiveColl = Bot.database.getCollection("roster_archive");
            FindIterable<Document> rosterDocs = archiveColl.find();
            
            int totalRosters = 0;
            int processedRosters = 0;
            int updatedRosters = 0;
            int totalMembersMoved = 0;
            int totalRolesDeleted = 0;
            int totalNamesTrimmed = 0;
            
            for (Document doc : rosterDocs) {
                totalRosters++;
                try {
                    String json = doc.toJson();
                    Roster roster = GsonUtils.getGson().fromJson(json, Roster.class);
                    
                    if (roster == null) {
                        Log.warn("Failed to parse roster document: " + doc.getString("snowflakeID"));
                        continue;
                    }
                    
                    boolean rosterUpdated = false;
                    int membersMovedInRoster = 0;
                    int rolesDeletedInRoster = 0;
                    int namesTrimmedInRoster = 0;
                    
                    // Process vcGroups structure (primary structure)
                    if (roster.getVcGroups() != null) {
                        // First pass: trim all names
                        for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                            // Trim VC group name
                            if (vcGroup.getName() != null) {
                                String trimmedName = vcGroup.getName().trim();
                                if (!trimmedName.equals(vcGroup.getName())) {
                                    vcGroup.setName(trimmedName);
                                    namesTrimmedInRoster++;
                                    rosterUpdated = true;
                                }
                            }
                            
                            if (vcGroup.getRoles() == null) continue;
                            
                            // Trim role names
                            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                                if (role.getRoleName() != null) {
                                    String trimmedName = role.getRoleName().trim();
                                    if (!trimmedName.equals(role.getRoleName())) {
                                        role.setRoleName(trimmedName);
                                        namesTrimmedInRoster++;
                                        rosterUpdated = true;
                                    }
                                }
                                
                                // Trim sub-role names
                                if (role.getSubRoles() != null) {
                                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                                        if (subRole.getRoleName() != null) {
                                            String trimmedName = subRole.getRoleName().trim();
                                            if (!trimmedName.equals(subRole.getRoleName())) {
                                                subRole.setRoleName(trimmedName);
                                                namesTrimmedInRoster++;
                                                rosterUpdated = true;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        
                        // Second pass: find and process tentative roles
                        List<Roster.VCGroup> vcGroupsToProcess = new ArrayList<>(roster.getVcGroups().values());
                        for (Roster.VCGroup vcGroup : vcGroupsToProcess) {
                            if (vcGroup.getRoles() == null) continue;
                            
                            // Collect roles to delete (can't modify while iterating)
                            List<String> rolesToDelete = new ArrayList<>();
                            List<Roster.RosterRole> tentativeRoles = new ArrayList<>();
                            
                            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                                if (isTentativeRole(role)) {
                                    tentativeRoles.add(role);
                                    rolesToDelete.add(role.getId());
                                }
                                
                                // Also check sub-roles
                                if (role.getSubRoles() != null) {
                                    List<String> subRolesToDelete = new ArrayList<>();
                                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                                        if (isTentativeRole(subRole)) {
                                            tentativeRoles.add(subRole);
                                            subRolesToDelete.add(subRole.getId());
                                        }
                                    }
                                    // Remove tentative sub-roles
                                    for (String subRoleId : subRolesToDelete) {
                                        role.getSubRoles().remove(subRoleId);
                                        rolesDeletedInRoster++;
                                        rosterUpdated = true;
                                    }
                                }
                            }
                            
                            // Process each tentative role: move members and delete
                            for (Roster.RosterRole tentativeRole : tentativeRoles) {
                                int moved = moveMembersToRandomRole(roster, tentativeRole, vcGroup);
                                if (moved > 0) {
                                    membersMovedInRoster += moved;
                                    rosterUpdated = true;
                                }
                            }
                            
                            // Delete tentative roles
                            for (String roleId : rolesToDelete) {
                                vcGroup.getRoles().remove(roleId);
                                rolesDeletedInRoster++;
                                rosterUpdated = true;
                            }
                        }
                    }
                    
                    // Also process deprecated roles structure for backwards compatibility
                    if (roster.getRoles() != null) {
                        // Trim role names in deprecated structure
                        for (Roster.RosterRole role : roster.getRoles().values()) {
                            if (role.getRoleName() != null) {
                                String trimmedName = role.getRoleName().trim();
                                if (!trimmedName.equals(role.getRoleName())) {
                                    role.setRoleName(trimmedName);
                                    namesTrimmedInRoster++;
                                    rosterUpdated = true;
                                }
                            }
                            
                            // Trim sub-role names
                            if (role.getSubRoles() != null) {
                                for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                                    if (subRole.getRoleName() != null) {
                                        String trimmedName = subRole.getRoleName().trim();
                                        if (!trimmedName.equals(subRole.getRoleName())) {
                                            subRole.setRoleName(trimmedName);
                                            namesTrimmedInRoster++;
                                            rosterUpdated = true;
                                        }
                                    }
                                }
                            }
                        }
                        
                        // Process tentative roles in deprecated structure
                        List<String> rolesToDelete = new ArrayList<>();
                        for (Roster.RosterRole role : roster.getRoles().values()) {
                            if (isTentativeRole(role)) {
                                // Find a target role in vcGroups to move members to
                                Roster.RosterRole targetRole = findRandomTargetRole(roster);
                                if (targetRole != null) {
                                    int moved = moveMembersToTargetRole(role, targetRole);
                                    if (moved > 0) {
                                        membersMovedInRoster += moved;
                                        rosterUpdated = true;
                                    }
                                }
                                rolesToDelete.add(role.getId());
                            }
                        }
                        
                        // Delete tentative roles from deprecated structure
                        for (String roleId : rolesToDelete) {
                            roster.getRoles().remove(roleId);
                            rolesDeletedInRoster++;
                            rosterUpdated = true;
                        }
                    }
                    
                    if (rosterUpdated) {
                        // Ensure roster is marked as archived
                        roster.setArchived(true);
                        // Update the roster in the database
                        roster.updateSelf(false); // Don't log each update to reduce noise
                        updatedRosters++;
                        totalMembersMoved += membersMovedInRoster;
                        totalRolesDeleted += rolesDeletedInRoster;
                        totalNamesTrimmed += namesTrimmedInRoster;
                        Log.info(String.format(
                            "Updated roster %s (%s): moved %d members, deleted %d roles, trimmed %d names",
                            roster.getSnowflakeID(),
                            roster.getName(),
                            membersMovedInRoster,
                            rolesDeletedInRoster,
                            namesTrimmedInRoster
                        ));
                    }
                    
                    processedRosters++;
                    
                    // Log progress every 100 rosters
                    if (processedRosters % 100 == 0) {
                        Log.info(String.format(
                            "Migration progress: %d/%d rosters processed, %d updated, %d members moved, %d roles deleted, %d names trimmed",
                            processedRosters, totalRosters, updatedRosters, totalMembersMoved, totalRolesDeleted, totalNamesTrimmed
                        ));
                    }
                    
                } catch (Exception e) {
                    Log.error("Failed to process roster: " + e.getMessage(), e);
                }
            }
            
            Log.info(String.format(
                "TentativeRoleMembersMigration completed: %d rosters processed, %d updated, %d members moved, %d roles deleted, %d names trimmed",
                processedRosters, updatedRosters, totalMembersMoved, totalRolesDeleted, totalNamesTrimmed
            ));
            
        } catch (Exception e) {
            Log.error("Migration failed: " + e.getMessage(), e);
            hasRun = false; // Reset flag so migration can be retried
        }
    }
    
    /**
     * Check if a role name contains tentative keywords.
     */
    private static boolean isTentativeRole(Roster.RosterRole role) {
        if (role == null || role.getRoleName() == null) {
            return false;
        }
        
        String roleName = role.getRoleName().toLowerCase();
        for (String keyword : TENTATIVE_KEYWORDS) {
            if (roleName.contains(keyword.toLowerCase())) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * Move all members from a tentative role to a random target role in the roster as tentative.
     * 
     * @param roster The roster
     * @param tentativeRole The role to move members from
     * @param vcGroup The VC group containing the tentative role
     * @return Number of members moved
     */
    private static int moveMembersToRandomRole(Roster roster, Roster.RosterRole tentativeRole, Roster.VCGroup vcGroup) {
        // Collect all members (both regular and tentative)
        Set<String> allMembers = new HashSet<>();
        if (tentativeRole.getMemberIDs() != null) {
            allMembers.addAll(tentativeRole.getMemberIDs());
        }
        if (tentativeRole.getTentativeMemberIDs() != null) {
            allMembers.addAll(tentativeRole.getTentativeMemberIDs());
        }
        
        if (allMembers.isEmpty()) {
            return 0; // No members to move
        }
        
        // Find a target role (prefer a role in the same VC group, otherwise any role)
        Roster.RosterRole targetRole = null;
        
        // First try to find a non-tentative role in the same VC group
        if (vcGroup.getRoles() != null) {
            List<Roster.RosterRole> candidateRoles = new ArrayList<>();
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                if (!role.getId().equals(tentativeRole.getId()) && !isTentativeRole(role)) {
                    candidateRoles.add(role);
                }
            }
            if (!candidateRoles.isEmpty()) {
                targetRole = candidateRoles.get(new Random().nextInt(candidateRoles.size()));
            }
        }
        
        // If no role found in same VC group, search all VC groups
        if (targetRole == null && roster.getVcGroups() != null) {
            List<Roster.RosterRole> candidateRoles = new ArrayList<>();
            for (Roster.VCGroup group : roster.getVcGroups().values()) {
                if (group.getRoles() != null) {
                    for (Roster.RosterRole role : group.getRoles().values()) {
                        if (!role.getId().equals(tentativeRole.getId()) && !isTentativeRole(role)) {
                            candidateRoles.add(role);
                        }
                    }
                }
            }
            if (!candidateRoles.isEmpty()) {
                targetRole = candidateRoles.get(new Random().nextInt(candidateRoles.size()));
            }
        }
        
        // If still no role found, try deprecated roles structure
        if (targetRole == null && roster.getRoles() != null) {
            List<Roster.RosterRole> candidateRoles = new ArrayList<>();
            for (Roster.RosterRole role : roster.getRoles().values()) {
                if (!role.getId().equals(tentativeRole.getId()) && !isTentativeRole(role)) {
                    candidateRoles.add(role);
                }
            }
            if (!candidateRoles.isEmpty()) {
                targetRole = candidateRoles.get(new Random().nextInt(candidateRoles.size()));
            }
        }
        
        if (targetRole == null) {
            Log.warn("No target role found for roster " + roster.getSnowflakeID() + ", cannot move members from role " + tentativeRole.getRoleName());
            return 0;
        }
        
        // Move all members to target role as tentative
        LinkedHashSet<String> targetTentative = targetRole.getTentativeMemberIDs();
        if (targetTentative == null) {
            targetTentative = new LinkedHashSet<>();
            targetRole.setTentativeMemberIDs(targetTentative);
        }
        
        int movedCount = 0;
        for (String memberId : allMembers) {
            if (!targetTentative.contains(memberId)) {
                targetTentative.add(memberId);
                movedCount++;
            }
        }
        
        return movedCount;
    }
    
    /**
     * Find a random target role in the roster (excluding tentative roles).
     */
    private static Roster.RosterRole findRandomTargetRole(Roster roster) {
        List<Roster.RosterRole> candidateRoles = new ArrayList<>();
        
        // Search vcGroups
        if (roster.getVcGroups() != null) {
            for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
                if (vcGroup.getRoles() != null) {
                    for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                        if (!isTentativeRole(role)) {
                            candidateRoles.add(role);
                        }
                    }
                }
            }
        }
        
        // Search deprecated roles structure
        if (roster.getRoles() != null) {
            for (Roster.RosterRole role : roster.getRoles().values()) {
                if (!isTentativeRole(role)) {
                    candidateRoles.add(role);
                }
            }
        }
        
        if (candidateRoles.isEmpty()) {
            return null;
        }
        
        return candidateRoles.get(new Random().nextInt(candidateRoles.size()));
    }
    
    /**
     * Move all members from source role to target role as tentative.
     */
    private static int moveMembersToTargetRole(Roster.RosterRole sourceRole, Roster.RosterRole targetRole) {
        // Collect all members (both regular and tentative)
        Set<String> allMembers = new HashSet<>();
        if (sourceRole.getMemberIDs() != null) {
            allMembers.addAll(sourceRole.getMemberIDs());
        }
        if (sourceRole.getTentativeMemberIDs() != null) {
            allMembers.addAll(sourceRole.getTentativeMemberIDs());
        }
        
        if (allMembers.isEmpty()) {
            return 0;
        }
        
        // Move all members to target role as tentative
        LinkedHashSet<String> targetTentative = targetRole.getTentativeMemberIDs();
        if (targetTentative == null) {
            targetTentative = new LinkedHashSet<>();
            targetRole.setTentativeMemberIDs(targetTentative);
        }
        
        int movedCount = 0;
        for (String memberId : allMembers) {
            if (!targetTentative.contains(memberId)) {
                targetTentative.add(memberId);
                movedCount++;
            }
        }
        
        return movedCount;
    }
}
