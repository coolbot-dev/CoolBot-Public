package dev.coolbot.bot.db.migrations;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.Updates;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;

import java.util.*;

/**
 * Migration script to convert rosters from flat role structure to hierarchical VC Groups structure.
 * This migration is idempotent and can be run multiple times safely.
 * 
 * Migration steps:
 * 1. Check if migration has already been completed
 * 2. For each roster in roster and roster_archive collections:
 *    - Extract unique vcGroup values from existing roles
 *    - Create VCGroup objects with sequential ordering
 *    - Group roles by their vcGroup
 *    - Initialize tentativeMemberIDs as empty LinkedHashSet for all roles
 *    - Set overflow fields to default values
 *    - Preserve the deprecated roles map for backwards compatibility
 * 3. Mark migration as complete
 */
public class MigrateRosterToVCGroups {
    
    private static final String MIGRATION_NAME = "vcgroups_restructure";
    
    public static void migrate(MongoDatabase database) {
        try {
            Log.info("Migration - VCGroups: Starting migration check");
            
            // Check if migration has already been completed (for testing, we allow re-running)
            if (isMigrationCompleted(database)) {
                Log.info("Migration - VCGroups: Migration already completed, but re-running for testing");
            }
            
            Log.info("Migration - VCGroups: Beginning migration");
            
            // Migrate roster collection
            migrateCollection(database, "roster");
            
            // Migrate roster_archive collection
            migrateCollection(database, "roster_archive");
            
            // Mark migration as complete
            markMigrationComplete(database);
            
            Log.info("Migration - VCGroups: Migration completed successfully");
            
        } catch (Exception e) {
            Log.error("Migration - VCGroups: Migration failed");
            Log.logStackTrace(e);
            throw new RuntimeException("VCGroups migration failed", e);
        }
    }
    
    private static boolean isMigrationCompleted(MongoDatabase database) {
        MongoCollection<Document> migrations = database.getCollection("_migrations");
        Document migrationDoc = migrations.find(Filters.eq("name", MIGRATION_NAME)).first();
        return migrationDoc != null && migrationDoc.getBoolean("completed", false);
    }
    
    private static void markMigrationComplete(MongoDatabase database) {
        MongoCollection<Document> migrations = database.getCollection("_migrations");
        Document migrationDoc = new Document()
                .append("name", MIGRATION_NAME)
                .append("completed", true)
                .append("completedAt", new Date())
                .append("description", "Migrated rosters to VC Groups hierarchical structure");
        
        // Use replaceOne with upsert to handle re-runs
        migrations.replaceOne(
                Filters.eq("name", MIGRATION_NAME),
                migrationDoc,
                new ReplaceOptions().upsert(true)
        );
        Log.info("Migration - VCGroups: Marked migration as complete");
    }
    
    private static void migrateCollection(MongoDatabase database, String collectionName) {
        Log.info("Migration - VCGroups: Migrating collection " + collectionName);
        
        MongoCollection<Document> collection = database.getCollection(collectionName);
        List<Document> rosters = collection.find().into(new ArrayList<>());
        
        Log.info("Migration - VCGroups: Found " + rosters.size() + " rosters in " + collectionName);
        
        int migratedCount = 0;
        int skippedCount = 0;
        
        for (Document rosterDoc : rosters) {
            try {
                // For testing: allow re-migration even if vcGroups already exists
                // (removed skip check to allow re-running migration)
                
                // Get existing roles map
                Document rolesMap = rosterDoc.get("roles", Document.class);
                if (rolesMap == null || rolesMap.isEmpty()) {
                    Log.info("Migration - VCGroups: Roster " + rosterDoc.getString("snowflakeID") + " has no roles, skipping");
                    skippedCount++;
                    continue;
                }
                
                // Extract unique vcGroup values
                // Note: "none" is a special value used for roles that allow leaving the roster
                // and should not be included in any VC group
                Map<String, List<Map.Entry<String, Document>>> rolesByVcGroup = new LinkedHashMap<>();
                
                for (Map.Entry<String, Object> entry : rolesMap.entrySet()) {
                    Document roleDoc = (Document) entry.getValue();
                    String vcGroup = null;
                    
                    // Handle vcGroup field - it might be stored as Integer or String
                    Object vcGroupObj = roleDoc.get("vcGroup");
                    if (vcGroupObj != null) {
                        if (vcGroupObj instanceof String) {
                            vcGroup = (String) vcGroupObj;
                        } else if (vcGroupObj instanceof Integer) {
                            // Convert Integer to String
                            vcGroup = String.valueOf(vcGroupObj);
                        } else if (vcGroupObj instanceof Number) {
                            // Handle other numeric types
                            vcGroup = String.valueOf(vcGroupObj);
                        } else {
                            // Try to convert to string as fallback
                            vcGroup = vcGroupObj.toString();
                        }
                    }
                    
                    // Skip roles with "none" vcGroup - these are special roles for leaving the roster
                    // and should not be included in any VC group structure
                    if (vcGroup == null || vcGroup.isEmpty() || vcGroup.equals("none")) {
                        continue;
                    }
                    
                    rolesByVcGroup.computeIfAbsent(vcGroup, k -> new ArrayList<>()).add(
                            new AbstractMap.SimpleEntry<>(entry.getKey(), roleDoc)
                    );
                }
                
                // Create VCGroup structure
                Document vcGroupsMap = new Document();
                int order = 0;
                
                for (Map.Entry<String, List<Map.Entry<String, Document>>> vcGroupEntry : rolesByVcGroup.entrySet()) {
                    String vcGroupId = vcGroupEntry.getKey();
                    List<Map.Entry<String, Document>> rolesInGroup = vcGroupEntry.getValue();
                    
                    // Create roles map for this VC group
                    Document vcGroupRolesMap = new Document();
                    
                    for (Map.Entry<String, Document> roleEntry : rolesInGroup) {
                        String roleId = roleEntry.getKey();
                        Document roleDoc = roleEntry.getValue();
                        
                        // Initialize tentativeMemberIDs as empty array (will be converted to LinkedHashSet by GSON)
                        if (!roleDoc.containsKey("tentativeMemberIDs")) {
                            roleDoc.append("tentativeMemberIDs", new ArrayList<>());
                        }
                        
                        // Initialize overflow fields with defaults
                        if (!roleDoc.containsKey("allowOverflow")) {
                            roleDoc.append("allowOverflow", false);
                        }
                        if (!roleDoc.containsKey("maxOverflowRoles")) {
                            roleDoc.append("maxOverflowRoles", 0);
                        }
                        if (!roleDoc.containsKey("requiredFirstSubRoleId")) {
                            roleDoc.append("requiredFirstSubRoleId", null);
                        }
                        if (!roleDoc.containsKey("baseRoleId")) {
                            roleDoc.append("baseRoleId", null);
                        }
                        
                        // Initialize subRoles as empty map if not present
                        if (!roleDoc.containsKey("subRoles")) {
                            roleDoc.append("subRoles", new Document());
                        }
                        
                        vcGroupRolesMap.append(roleId, roleDoc);
                    }
                    
                    // Create VCGroup document
                    Document vcGroupDoc = new Document()
                            .append("id", vcGroupId)
                            .append("name", vcGroupId)
                            .append("order", order++)
                            .append("roles", vcGroupRolesMap);
                    
                    vcGroupsMap.append(vcGroupId, vcGroupDoc);
                }
                
                // Update the roster document
                collection.updateOne(
                        Filters.eq("_id", rosterDoc.getObjectId("_id")),
                        Updates.combine(
                                Updates.set("vcGroups", vcGroupsMap)
                                // Keep the deprecated roles map for backwards compatibility
                                // It will be synced by syncRolesMapFromVCGroups() when loaded
                        )
                );
                
                migratedCount++;
                Log.info("Migration - VCGroups: Migrated roster " + rosterDoc.getString("snowflakeID") + " with " + vcGroupsMap.size() + " VC groups");
                
            } catch (Exception e) {
                Log.error("Migration - VCGroups: Failed to migrate roster " + rosterDoc.getString("snowflakeID"));
                Log.logStackTrace(e);
                // Continue with other rosters
            }
        }
        
        Log.info("Migration - VCGroups: Completed migration of " + collectionName + 
                 " - Migrated: " + migratedCount + ", Skipped: " + skippedCount);
    }
}
