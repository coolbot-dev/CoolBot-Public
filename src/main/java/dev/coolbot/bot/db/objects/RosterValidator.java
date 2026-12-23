package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

public class RosterValidator {
    
    /**
     * Validates a roster's structure. Skips validation if roster has already started.
     * @param roster The roster to validate
     * @return List of validation error messages, empty if valid
     */
    public static List<String> validate(Roster roster) {
        List<String> errors = new ArrayList<>();
        
        // Skip validation if roster has already started
        if (roster.isStarted()) {
            return errors;
        }
        
        if (roster.getVcGroups() == null || roster.getVcGroups().isEmpty()) {
            // No vcGroups structure to validate
            return errors;
        }
        
        for (Roster.VCGroup vcGroup : roster.getVcGroups().values()) {
            for (Roster.RosterRole role : vcGroup.getRoles().values()) {
                // Validate roles with sub-roles
                if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                    
                    // Rule 1: Roles with sub-roles cannot have Discord role requirements
                    if (role.getRequiredRoleIds() != null && !role.getRequiredRoleIds().isEmpty()) {
                        errors.add("Role '" + role.getRoleName() + "' has sub-roles and cannot have Discord role requirements");
                    }
                    
                    // Rule 2: Roles with sub-roles cannot have direct members
                    if (role.getMemberIDs() != null && !role.getMemberIDs().isEmpty()) {
                        errors.add("Role '" + role.getRoleName() + "' has sub-roles and cannot have direct members");
                    }
                    
                    // Rule 3: Sum of sub-role capacities must equal parent capacity
                    // If any sub-role has unlimited membership (<= 0), parent must be unlimited (0)
                    boolean hasUnlimitedSubRole = false;
                    int subRoleCapacitySum = 0;
                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                        if (subRole.getMaxMembers() <= 0) {
                            hasUnlimitedSubRole = true;
                            break;
                        }
                        subRoleCapacitySum += subRole.getMaxMembers();
                    }
                    
                    int expectedParentCapacity = hasUnlimitedSubRole ? 0 : subRoleCapacitySum;
                    if (expectedParentCapacity != role.getMaxMembers()) {
                        errors.add("Role '" + role.getRoleName() + "' has capacity " + role.getMaxMembers() + 
                                   " but sub-roles " + (hasUnlimitedSubRole ? "include unlimited membership (parent should be 0)" : "sum to " + subRoleCapacitySum));
                    }
                }
            }
        }
        
        return errors;
    }
}
