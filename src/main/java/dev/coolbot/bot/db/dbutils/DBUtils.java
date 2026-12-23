package dev.coolbot.bot.db.dbutils;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import com.mongodb.client.result.DeleteResult;
import dev.coolbot.bot.db.objects.*;
import dev.coolbot.bot.db.objects.LocalizationEntry;
import dev.coolbot.bot.db.objects.LocalizationSuggestion;
import dev.coolbot.bot.db.objects.util.MetricsCounter;
import dev.coolbot.bot.db.objects.util.MetricsTimer;
import dev.coolbot.bot.db.objects.util.MetricsGauge;
import dev.coolbot.bot.utils.LogLevel;
import org.bson.Document;

import com.google.gson.Gson;
import com.mongodb.client.FindIterable;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.and;
import com.mongodb.lang.Nullable;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.games.GenericGame;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;

import static com.mongodb.client.model.Filters.lt;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class DBUtils {

    // Use cached Gson instance from GsonUtils
    private static final Gson GSON = GsonUtils.getGson();

    @Nullable
    public static Document getDBObjectByCollAndID(String collName, String snowflakeID) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> coll = Bot.database.getCollection(collName);
            Document result = coll.find(eq("snowflakeID", snowflakeID)).first();

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;

            // Don't record metrics for metrics collections to avoid recursion
            if (!isMetricsCollection(collName)) {
                if (result != null) {
                    MetricsManager.databaseReadSuccess(collName, "find_by_id", responseTimeMs);
                } else {
                    MetricsManager.databaseReadSuccess(collName, "find_by_id", responseTimeMs); // Still successful, just no result
                }
                MetricsManager.databaseRead(collName, "find_by_id", responseTimeMs);
            }

            return result;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            if (!isMetricsCollection(collName)) {
                MetricsManager.databaseReadFailure(collName, "find_by_id", e.getClass().getSimpleName());
            }
            throw e;
        }
    }

    /**
     * Get a DBObject by collection and snowflake ID. Uses cache when the collection
     * is registered; otherwise loads from DB only. Populates cache on load for cached collections.
     */
    public static <T extends DBObject> Optional<T> getObjInDB(String collName, String snowflakeID, Class<T> type) {
        if (DBObjectCache.isCached(collName)) {
            Optional<T> cached = DBObjectCache.get(collName, snowflakeID, type);
            if (cached.isPresent()) {
                return cached;
            }
        }
        Document doc = getDBObjectByCollAndID(collName, snowflakeID);
        if (doc == null) {
            return Optional.empty();
        }
        T obj = GsonUtils.getGson().fromJson(doc.toJson(), type);
        if (obj instanceof GuildConfig config) config.capturePersistedSnapshot(doc);
        if (obj instanceof Roster) {
            ((Roster) obj).syncRolesMapFromVCGroups();
        }
        if (DBObjectCache.isCached(collName)) {
            DBObjectCache.put(collName, obj);
        }
        return Optional.of(obj);
    }

    /**
     * Puts a loaded document into the cache by snowflakeID if the collection is cached.
     * Used by methods that load by other keys (e.g. messageID, guildID) so subsequent getObjInDB hits cache.
     */
    static void putInCacheFromDocument(String collName, Document doc) {
        if (doc == null || !DBObjectCache.isCached(collName)) {
            return;
        }
        Class<? extends DBObject> type = DBObjectCache.getRegisteredType(collName);
        if (type == null) {
            return;
        }
        DBObject obj = GsonUtils.getGson().fromJson(doc.toJson(), type);
        if (obj instanceof GuildConfig config) config.capturePersistedSnapshot(doc);
        if (obj instanceof Roster) {
            ((Roster) obj).syncRolesMapFromVCGroups();
        }
        DBObjectCache.put(collName, obj);
    }

    public static boolean updateObjInDB(DBObject obj) {
        return updateObjInDB(obj, true);
    }

    public static boolean updateObjInDB(DBObject obj, boolean log) {
        String coll = findCollByObject(obj);
        String snowflakeID = obj.getSnowflakeID();
        String simpleName = obj.getClass().getSimpleName();
        if (obj.snowflakeID.equals("invalid")) {
            Log.format(LogLevel.ERROR, "Found invalid collection for object with snowflake id %s and class %s", snowflakeID, simpleName);
            return false;
        }
        long timestamp = new Date().getTime();
        obj.setLastUpdated(timestamp);
        
        // For classes that shadow parent's transient lastUpdated field, also set their own field
        if (obj instanceof dev.coolbot.bot.db.objects.Roster) {
            ((dev.coolbot.bot.db.objects.Roster) obj).setLastUpdated(timestamp);
        } else if (obj instanceof dev.coolbot.bot.db.objects.Poll) {
            ((dev.coolbot.bot.db.objects.Poll) obj).setLastUpdated(timestamp);
        } else if (obj instanceof dev.coolbot.bot.db.objects.CustomEmbed) {
            ((dev.coolbot.bot.db.objects.CustomEmbed) obj).setLastUpdated(timestamp);
        } else if (obj instanceof dev.coolbot.bot.db.objects.CustomComponentsV2) {
            ((dev.coolbot.bot.db.objects.CustomComponentsV2) obj).setLastUpdated(timestamp);
        }

        try {
            // Single round trip: replace if present, insert otherwise (no separate existence query)
            MongoCollection<Document> collection = Bot.database.getCollection(coll);
            if (obj instanceof GuildConfig config) {
                GuildConfigWrites.save(collection, config);
                Document saved = collection.find(eq("snowflakeID", obj.snowflakeID)).first();
                if (saved == null) throw new IllegalStateException("Saved guild was not found");
                GuildConfig canonical = GSON.fromJson(saved.toJson(), GuildConfig.class);
                canonical.capturePersistedSnapshot(saved);
                DBObjectCache.put(coll, canonical);
                if(dev.coolbot.bot.services.coordination.GuildVoiceSettings.configurationSaved(saved))try{dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.guildFeatureChanged(canonical.getGuildID());}catch(RuntimeException e){dev.coolbot.bot.utils.Log.warn("Voice feature saved; connection cleanup will be reconciled.");}
            } else {
                Document replacement = Document.parse(GSON.toJson(obj));
                if (obj instanceof Roster && "roster".equals(coll)) {
                    Roster voiceRoster = (Roster) obj;
                    Document existingVoiceRoster = collection.find(eq("snowflakeID", obj.snowflakeID)).first();
                    // Old clients omit this additive field; preserve it. An explicit disabled policy clears it.
                    if (voiceRoster.getVoiceCoordination() == null && existingVoiceRoster != null && existingVoiceRoster.get("voiceCoordination") != null) {
                        voiceRoster.setVoiceCoordination(GSON.fromJson(((Document) existingVoiceRoster.get("voiceCoordination")).toJson(), dev.coolbot.bot.services.coordination.VoicePolicy.class));
                    }
                    if (existingVoiceRoster == null && voiceRoster.getVoiceCoordination() == null && voiceRoster.getParentTemplateId() != null) {
                        Document parent = collection.find(com.mongodb.client.model.Filters.and(eq("snowflakeID", voiceRoster.getParentTemplateId()), eq("guildID", voiceRoster.getGuildID()), eq("template", true))).first();
                        if (parent != null && parent.get("voiceCoordination") != null) voiceRoster.setVoiceCoordination(GSON.fromJson(((Document) parent.get("voiceCoordination")).toJson(), dev.coolbot.bot.services.coordination.VoicePolicy.class));
                    }
                    if (voiceRoster.getVoiceCoordination() != null) {
                        voiceRoster.setVoiceCoordination(voiceRoster.getVoiceCoordination().forRoster(voiceRoster));
                        voiceRoster.getVoiceCoordination().validateRoster(voiceRoster);
                    }
                    replacement = Document.parse(GSON.toJson(voiceRoster));
                    Document previous = collection.findOneAndReplace(eq("snowflakeID", obj.snowflakeID), replacement,
                        new com.mongodb.client.model.FindOneAndReplaceOptions().upsert(true));
                    dev.coolbot.bot.services.workflow.RosterWorkflowService.changed(previous, replacement);
                    dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE.rosterChanged(voiceRoster);
                } else {
                    collection.replaceOne(eq("snowflakeID", obj.snowflakeID), replacement,
                        new com.mongodb.client.model.ReplaceOptions().upsert(true));
                }
            }
            if (DBObjectCache.isCached(coll) && !(obj instanceof GuildConfig)) {
                DBObjectCache.put(coll, obj);
            }
            return true;
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Encountered an error during updateObjInDB for object with snowflake id %s and class %s", snowflakeID, simpleName);
            logStackTrace(e);
            if (obj instanceof GuildConfig) {
                DBObjectCache.remove(coll, snowflakeID);
                if (e instanceof java.util.ConcurrentModificationException conflict) throw conflict;
                throw new IllegalStateException("Guild configuration was not saved", e);
            }
            return false;
        }
    }

    public static boolean updateGameObjInDB(GenericGame obj, boolean log) {
        String coll = "games";
        long startTime = System.nanoTime();
        boolean isInsert = false;
        try {
            // Update lastUpdated timestamp whenever game is saved
            obj.updateLastInteraction();
            
            if (!isGameObjInDB(obj.gameID)) {
                isInsert = true;
                MongoCollection<Document> collection = Bot.database.getCollection(coll);
                Document doc = Document.parse(GSON.toJson(obj));
                collection.insertOne(doc);
                if (log) {
                    Log.db("Inserted new object " + obj.gameID + " into collection " + coll);
                }

            } else {
                MongoCollection<Document> collection = Bot.database.getCollection(coll);
                collection.findOneAndReplace(eq("gameID", obj.gameID), Document.parse(GSON.toJson(obj)));
                if (log) {
                    Log.db("Updated object " + obj.gameID + " in collection " + coll);
                }

            }

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            String operation = isInsert ? "insert" : "update";
            MetricsManager.databaseWriteSuccess(coll, operation, responseTimeMs);
            MetricsManager.databaseWrite(coll, operation, responseTimeMs);

            return true;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            String operation = isInsert ? "insert" : "update";
            MetricsManager.databaseWriteFailure(coll, operation, e.getClass().getSimpleName());
            logStackTrace(e);
            return false;
        }
    }

    public static UserStorage findStorageById(String userID) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> users = Bot.database.getCollection("userstorage");
            Document doc = users.find(eq("snowflakeID", userID)).first();

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            // Don't record metrics for metrics collections to avoid recursion
            if (!isMetricsCollection("userstorage")) {
                MetricsManager.databaseReadSuccess("userstorage", "find_by_id", responseTimeMs);
                MetricsManager.databaseRead("userstorage", "find_by_id", responseTimeMs);
            }

            if (doc == null) {
                return (UserStorage) new UserStorage(userID).updateSelf();
            }
            return (GsonUtils.getGson()).fromJson(doc.toJson(), UserStorage.class);
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            if (!isMetricsCollection("userstorage")) {
                MetricsManager.databaseReadFailure("userstorage", "find_by_id", e.getClass().getSimpleName());
            }
            throw e;
        }
    }

    public static Optional<Roster> findRosterByID(String rosterID) {
        try {
            return getObjInDB("roster", rosterID, Roster.class);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return Optional.empty();
        }
    }

    public static Optional<Roster> findArchiveRosterByID(String rosterID) {
        try {
            MongoCollection<Document> users = Bot.database.getCollection("roster_archive");
            Document doc = users.find(eq("snowflakeID", rosterID)).first();

            if (doc == null) {
                return Optional.empty();
            }
            Roster roster = (GsonUtils.getGson()).fromJson(doc.toJson(), Roster.class);
            // Clean up any sub-roles that were incorrectly added as top-level roles
            roster.syncRolesMapFromVCGroups();
            return Optional.of(roster);
        } catch (Exception e) {;
            Log.logStackTrace(e);
            return Optional.empty();
        }
    }

    public static Optional<GuildActivity> findGuildActvityByID(String snowflakeID) {
        MongoCollection<Document> users = Bot.database.getCollection("guildactivity");
        Document doc = users.find(eq("snowflakeID", snowflakeID)).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of((GsonUtils.getGson()).fromJson(doc.toJson(), GuildActivity.class));
    }
    public static Optional<Roster> findRosterByMsgID(String rosterID) {
        MongoCollection<Document> users = Bot.database.getCollection("roster");
        Document doc = users.find(eq("messageID", rosterID)).first();
        if (doc == null) {
            return Optional.empty();
        }
        Roster roster = (GsonUtils.getGson()).fromJson(doc.toJson(), Roster.class);
        roster.syncRolesMapFromVCGroups();
        putInCacheFromDocument("roster", doc);
        return Optional.of(roster);
    }
    
    public static Optional<CustomEmbed> findEmbedByID(String embedId) {
        long startTime = System.nanoTime();
        try {
            Optional<CustomEmbed> result = getObjInDB("embeds", embedId, CustomEmbed.class);
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseRead("embeds", "find_by_id", responseTimeMs);
            if (result.isPresent()) {
                MetricsManager.databaseReadSuccess("embeds", "find_by_id", responseTimeMs);
            } else {
                MetricsManager.databaseReadFailure("embeds", "find_by_id", "NotFound");
            }
            return result;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("embeds", "find_by_id", e.getClass().getSimpleName());
            throw e;
        }
    }
    
    public static Optional<CustomEmbed> findEmbedByMsgID(String messageId) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("embeds");
            Document doc = collection.find(eq("messageID", messageId)).first();
            
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseRead("embeds", "find_by_msg_id", responseTimeMs);
            
            if (doc == null) {
                MetricsManager.databaseReadFailure("embeds", "find_by_msg_id", "NotFound");
                return Optional.empty();
            }
            
            MetricsManager.databaseReadSuccess("embeds", "find_by_msg_id", responseTimeMs);
            CustomEmbed embed = (GsonUtils.getGson()).fromJson(doc.toJson(), CustomEmbed.class);
            putInCacheFromDocument("embeds", doc);
            return Optional.of(embed);
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("embeds", "find_by_msg_id", e.getClass().getSimpleName());
            throw e;
        }
    }
    
    public static List<CustomEmbed> findEmbedsByServer(String guildId) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("embeds");
            FindIterable<Document> docs = collection.find(eq("guildID", guildId)).limit(150);
            
            List<CustomEmbed> embeds = new ArrayList<>();
            for (Document doc : docs) {
                CustomEmbed embed = (GsonUtils.getGson()).fromJson(doc.toJson(), CustomEmbed.class);
                putInCacheFromDocument("embeds", doc);
                embeds.add(embed);
            }
            
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadSuccess("embeds", "find_by_server", responseTimeMs);
            MetricsManager.databaseRead("embeds", "find_by_server", responseTimeMs);
            
            return embeds;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("embeds", "find_by_server", e.getClass().getSimpleName());
            throw e;
        }
    }
    
    public static Optional<CustomComponentsV2> findComponentsV2ByID(String componentsV2Id) {
        long startTime = System.nanoTime();
        try {
            Optional<CustomComponentsV2> result = getObjInDB("componentsv2", componentsV2Id, CustomComponentsV2.class);
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseRead("componentsv2", "find_by_id", responseTimeMs);
            if (result.isPresent()) {
                MetricsManager.databaseReadSuccess("componentsv2", "find_by_id", responseTimeMs);
            } else {
                MetricsManager.databaseReadFailure("componentsv2", "find_by_id", "NotFound");
            }
            return result;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("componentsv2", "find_by_id", e.getClass().getSimpleName());
            throw e;
        }
    }
    
    public static Optional<CustomComponentsV2> findComponentsV2ByMsgID(String messageId) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("componentsv2");
            Document doc = collection.find(eq("messageID", messageId)).first();
            
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseRead("componentsv2", "find_by_msg_id", responseTimeMs);
            
            if (doc == null) {
                MetricsManager.databaseReadFailure("componentsv2", "find_by_msg_id", "NotFound");
                return Optional.empty();
            }
            
            MetricsManager.databaseReadSuccess("componentsv2", "find_by_msg_id", responseTimeMs);
            CustomComponentsV2 componentsV2 = (GsonUtils.getGson()).fromJson(doc.toJson(), CustomComponentsV2.class);
            putInCacheFromDocument("componentsv2", doc);
            return Optional.of(componentsV2);
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("componentsv2", "find_by_msg_id", e.getClass().getSimpleName());
            throw e;
        }
    }
    
    public static List<CustomComponentsV2> findComponentsV2ByServer(String guildId) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("componentsv2");
            FindIterable<Document> docs = collection.find(eq("guildID", guildId)).limit(150);
            
            List<CustomComponentsV2> componentsV2 = new ArrayList<>();
            for (Document doc : docs) {
                CustomComponentsV2 comp = (GsonUtils.getGson()).fromJson(doc.toJson(), CustomComponentsV2.class);
                putInCacheFromDocument("componentsv2", doc);
                componentsV2.add(comp);
            }
            
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadSuccess("componentsv2", "find_by_server", responseTimeMs);
            MetricsManager.databaseRead("componentsv2", "find_by_server", responseTimeMs);
            
            return componentsV2;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("componentsv2", "find_by_server", e.getClass().getSimpleName());
            throw e;
        }
    }
    public static List<VCTimelineChannel> findTimelinesByGuild(String snowflakeID) {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> users = Bot.database.getCollection("timeline");
            FindIterable<Document> docs = users.find(eq("guildID", snowflakeID));
            List<VCTimelineChannel> list = new ArrayList<>();
            for (Document doc : docs) {
                list.add(GsonUtils.getGson().fromJson(doc.toJson(), VCTimelineChannel.class));
            }

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadSuccess("timeline", "find_by_guild", responseTimeMs);
            MetricsManager.databaseRead("timeline", "find_by_guild", responseTimeMs);

            return list;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseReadFailure("timeline", "find_by_guild", e.getClass().getSimpleName());
            throw e;
        }
    }

    public static List<TrackrKill> findTrackrKillsByUserID(String snowflakeID) {
        MongoCollection<Document> users = Bot.database.getCollection("trackr");
        FindIterable<Document> docs = users.find(eq("userID", snowflakeID));
        List<TrackrKill> list = new ArrayList<>();
        for (Document doc : docs) {
            list.add(GsonUtils.getGson().fromJson(doc.toJson(), TrackrKill.class));
        }

        return list;
    }
    public static List<TrackrKill> findTrackrKillsByVictim(String name) {
        MongoCollection<Document> users = Bot.database.getCollection("trackr");
        FindIterable<Document> docs = users.find(eq("victim", name));
        List<TrackrKill> list = new ArrayList<>();
        for (Document doc : docs) {
            list.add(GsonUtils.getGson().fromJson(doc.toJson(), TrackrKill.class));
        }

        return list;
    }

    public static Optional<VCTimelineChannel> findTimelineByID(String snowflakeID) {
        MongoCollection<Document> users = Bot.database.getCollection("timeline");
        Document doc = users.find(eq("snowflakeID", snowflakeID)).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of((GsonUtils.getGson()).fromJson(doc.toJson(), VCTimelineChannel.class));
    }

    public static Optional<TrackrKill> findTrackrKillByID(String snowflakeID) {
        MongoCollection<Document> users = Bot.database.getCollection("trackr");
        Document doc = users.find(eq("snowflakeID", snowflakeID)).first();
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of((GsonUtils.getGson()).fromJson(doc.toJson(), TrackrKill.class));
    }

    public static void deleteRosterByID(String rosterID) {
        findRosterByID(rosterID).ifPresent(dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE::rosterEnding);
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> users = Bot.database.getCollection("roster");
            users.findOneAndDelete(eq("snowflakeID", rosterID));
            DBObjectCache.remove("roster", rosterID);

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseDeleteSuccess("roster", responseTimeMs);
            MetricsManager.databaseDelete("roster", responseTimeMs);

        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseDeleteFailure("roster", e.getClass().getSimpleName());
            throw e;
        }
    }

    public static List<Roster> findRostersByServer(String guildID) {
        MongoCollection<Document> users = Bot.database.getCollection("roster");
        FindIterable<Document> doc = users.find(eq("guildID", guildID)).limit(150);

        List<Roster> rosters = new ArrayList<>();
        for (Document document : doc) {
            Roster roster = (GsonUtils.getGson()).fromJson(document.toJson(), Roster.class);
            roster.syncRolesMapFromVCGroups();
            putInCacheFromDocument("roster", document);
            rosters.add(roster);
        }

        return rosters;
    }

    public static List<Roster> findArchiveRostersByServer(String guildID) {
        MongoCollection<Document> users = Bot.database.getCollection("roster_archive");
        FindIterable<Document> doc = users.find(eq("guildID", guildID)).limit(200);

        List<Roster> rosters = new ArrayList<>();
        for (Document document : doc) {
            rosters.add((GsonUtils.getGson()).fromJson(document.toJson(), Roster.class));
        }

        return rosters;
    }

    public static void deleteObject(String collName, String snowflakeID) {
        if ("roster".equals(collName)) findRosterByID(snowflakeID).ifPresent(dev.coolbot.bot.services.coordination.CoordinationService.INSTANCE::rosterEnding);
        long startTime = System.nanoTime();
        try {
            Optional<Roster> archiveSnapshot = Optional.empty();
            if ("roster_archive".equals(collName)) {
                archiveSnapshot = findArchiveRosterByID(snowflakeID);
            }
            MongoCollection<Document> coll = Bot.database.getCollection(collName);
            coll.findOneAndDelete(eq("snowflakeID", snowflakeID));
            DBObjectCache.remove(collName, snowflakeID);

            if (archiveSnapshot.isPresent()) {
                Roster snap = archiveSnapshot.get();
                GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(snap.getGuildID()) : null;
                if (gm != null) {
                    gm.removeEmbeddedAttendanceForRoster(snowflakeID);
                }
            }

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseDeleteSuccess(collName, responseTimeMs);
            MetricsManager.databaseDelete(collName, responseTimeMs);

        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseDeleteFailure(collName, e.getClass().getSimpleName());
            throw e;
        }
    }


    public static void archiveRoster(Roster roster) {
        try {
            MongoCollection<Document> coll = Bot.database.getCollection("roster_archive");
            Gson gson = GsonUtils.getGson();
            coll.insertOne(Document.parse(gson.toJson(roster.setArchived(true))));
            deleteObject("roster", roster.getSnowflakeID());
            Document archived = Document.parse(gson.toJson(roster));
            Document previous = new Document(archived).append("archived", false);
            dev.coolbot.bot.services.workflow.RosterWorkflowService.changed(previous, archived);
            GuildManager gm = Bot.guildManagers != null ? Bot.guildManagers.get(roster.getGuildID()) : null;
            if (gm != null) {
                gm.recordArchivedRosterEmbeddedAttendance(roster);
            }

        } catch (Exception e) {
            Log.logStackTrace(e);
        }
    }

    public static boolean isGameObjInDB(String id) {
        MongoCollection<Document> collection = Bot.database.getCollection("games");
        Document doc = collection.find(eq("gameID", id)).first();
        return doc != null;
    }

    public static boolean isObjInDB(DBObject obj) {
        MongoCollection<Document> collection = Bot.database.getCollection(findCollByObject(obj));
        Document doc = collection.find(eq("snowflakeID", obj.snowflakeID)).first();
        return doc != null;
    }

    public static long cleanupMessages() {
        long startTime = System.nanoTime();
        try {
            MongoCollection<Document> collection = Bot.database.getCollection("guildmessages");
            long deletedCount = 0L;
            for (String guildId : collection.distinct("guildID", String.class)) {
                int retentionDays = 90;
                long cutoff = ZonedDateTime.now().minusDays(retentionDays).toInstant().toEpochMilli();
                DeleteResult doc = collection.deleteMany(and(eq("guildID", guildId), lt("timeCreated", cutoff)));
                deletedCount += doc.getDeletedCount();
            }

            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseDeleteSuccess("guildmessages", responseTimeMs);
            MetricsManager.databaseDelete("guildmessages", responseTimeMs);

            return deletedCount;
        } catch (Exception e) {
            long responseTimeMs = (System.nanoTime() - startTime) / 1_000_000;
            MetricsManager.databaseDeleteFailure("guildmessages", e.getClass().getSimpleName());
            throw e;
        }
    }

    public static FindIterable<Document> getAllObjectByColl(String collName) {
        MongoCollection<Document> coll = Bot.database.getCollection(collName);
        return coll.find();
    }

    public static MongoCollection<Document> getAllDocumentsInColl(String collName) {
        MongoCollection<Document> coll = Bot.database.getCollection(collName);
        return coll;
    }

    public static FindIterable<Document> getAllObjectByColl(String uri, String db, String collName) {
        MongoClient mongoClient = MongoClients.create(uri);

        MongoDatabase database = mongoClient.getDatabase(db);
        MongoCollection<Document> coll = database.getCollection(collName);
        return coll.find();
    }

    public static MongoDatabase getDbFromOtherInstance(String uri, String db) {
        MongoClient mongoClient = MongoClients.create(uri);

        MongoDatabase database = mongoClient.getDatabase(db);
        return database;
    }

    /**
     * Finds the collection name based on the given DBObject subclass.
     *
     * @param obj The DBObject to find the collection name for.
     * @return The collection name for the given DBObject subclass.
     */
    private static String findCollByObject(DBObject obj) {
        String coll = "invalid";

        // Debug logging for block commands

        if (obj instanceof GuildConfig) {
            coll = "guilds";
        } else if (obj instanceof GuildMessage) {
            coll = "guildmessages";
        } else if (obj instanceof ReactionRole) {
            coll = "reactionroles";
        } else if (obj instanceof Reminder) {
            coll = "reminders";
        } else if (obj instanceof StarredMessage) {
            coll = "starboard";
        } else if (obj instanceof UserConfig) {
            coll = "users";
        } else if (obj instanceof VCManChannel) {
            coll = "voicechannels";
        } else if (obj instanceof VCManUserDefaults) {
            coll = "vcman_user_defaults";
        } else if (obj instanceof Suggestion) {
            coll = "suggestions";
        } else if (obj instanceof UserStorage) {
            coll = "userstorage";
        } else if (obj instanceof Ticket){
            coll = "tickets";
        } else if (obj instanceof TicketCategory) {
            coll = "ticket_categories";
        } else if (obj instanceof Roster rst){
            if(rst.isArchived()){
                coll = "roster_archive";
            } else {
                coll = "roster";
            }

        } else if (obj instanceof VCTimelineChannel){
            coll = "timeline";
        }  else if (obj instanceof TrackrKill){
            coll = "trackr";;
        }  else if (obj instanceof LocalizationEntry){
            coll = "localization";
        }  else if (obj instanceof LocalizationSuggestion){
            coll = "localization_suggestions";
        }  else if (obj instanceof GuildActivity){
            coll = "guildactivity";
        } else if (obj instanceof MetricsCounter){
            coll = "metrics_counters";
        } else if (obj instanceof MetricsTimer){
            coll = "metrics_timers";
        } else if (obj instanceof MetricsGauge){
            coll = "metrics_gauges";
        } else if (obj instanceof  GuildAIConfig){
            coll = "guild_ai_configs";
        } else if (obj instanceof dev.coolbot.bot.db.objects.UserAnalytics) {
            coll = "user_analytics";
        } else if (obj instanceof dev.coolbot.bot.db.objects.GuildAnalytics) {
            coll = "guild_analytics";
        } else if (obj instanceof dev.coolbot.bot.db.objects.AnalyticsConfig) {
            coll = "analytics_config";
        } else if (obj instanceof RosterReminder){
            coll = "roster_reminders";
        } else if (obj instanceof RosterNotificationOptin){
            coll = "roster_notification_optins";
        } else if (obj instanceof dev.coolbot.bot.db.objects.ExhangReminder){
            coll = "exhang_reminders";
        } else if (obj instanceof dev.coolbot.bot.db.objects.metrics.MetricsEvent) {
            coll = "metrics_events";
        } else if (obj instanceof dev.coolbot.bot.db.objects.UpdateHistory) {
            coll = "update_history";
        } else if (obj instanceof CustomEmbed) {
            coll = "embeds";
        } else if (obj instanceof CustomComponentsV2) {
            coll = "componentsv2";
        } else if (obj instanceof Workflow) {
            coll = "workflows";
        } else if (obj instanceof GlobalVariable) {
            coll = "global_variables";
        } else if (obj instanceof WorkflowExecutionLog) {
            coll = "workflow_execution_logs";
        } else if (obj instanceof WorkflowVersion) {
            coll = "workflow_versions";
        } else if (obj instanceof dev.coolbot.bot.db.objects.ApiKey) {
            coll = "api_keys";
        } else if (obj instanceof dev.coolbot.bot.db.objects.AIUsageEvent) {
            coll = "ai_usage_events";
        } else if (obj instanceof dev.coolbot.bot.db.objects.GuildAICredits) {
            coll = "guild_ai_credits";
        } else if (obj instanceof dev.coolbot.bot.db.objects.CreditTransaction) {
            coll = "credit_transactions";
        } else if (obj instanceof dev.coolbot.bot.db.objects.StripeCustomer) {
            coll = "stripe_customers";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RsiLink) {
            coll = "rsi_links";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RsiCompareConfig) {
            coll = "rsi_compare_config";
        } else if (obj instanceof dev.coolbot.bot.db.objects.GuildLifecycleMember) {
            coll = "guild_lifecycle_members";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RsiCompareReport) {
            coll = "rsi_compare_reports";
        } else if (obj instanceof dev.coolbot.bot.db.objects.Poll) {
            coll = "polls";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RosterShowcaseConfig) {
            coll = "roster_showcase_config";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RosterVoteConfig) {
            coll = "roster_vote_config";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RosterVote) {
            coll = "roster_votes";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RosterVoteSlot) {
            coll = "roster_vote_slots";
        } else if (obj instanceof dev.coolbot.bot.db.objects.GuildBasicUserStats) {
            coll = "guild_basic_user_stats";
        } else if (obj instanceof dev.coolbot.bot.db.objects.GuildAuditEntry) {
            coll = "guild_audit_log";
        } else if (obj instanceof dev.coolbot.bot.db.objects.GuildBrandingProfile) {
            coll = "guild_branding_profiles";
        } else if (obj instanceof dev.coolbot.bot.db.objects.VoiceTimelineTag) {
            coll = "voice_timeline_tags";
        } else if (obj instanceof dev.coolbot.bot.db.objects.Federation) {
            coll = "federations";
        } else if (obj instanceof dev.coolbot.bot.db.objects.RosterTimelineEntry) {
            coll = "roster_timeline_entries";
        }

        return coll;
    }

    public MongoCollection<Document> getColl(String collName) {
        MongoCollection<Document> coll = Bot.database.getCollection(collName);
        Log.db("Retrieved collection " + collName + " from database");
        return coll;
    }

    /**
     * Check if a collection is a metrics collection to avoid recursive metric recording
     */
    private static boolean isMetricsCollection(String collName) {
        return collName.startsWith("metrics_") ||
               collName.equals("metrics_counters") ||
               collName.equals("metrics_timers") ||
               collName.equals("metrics_gauges") ||
               collName.equals("metrics_events") ||
                collName.equals("user_analytics") ||
                collName.equals("guild_analytics") ||
                collName.equals("guildactivity");
    }
}
