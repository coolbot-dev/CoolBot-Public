package dev.coolbot.bot.db.dbutils;

import com.mongodb.client.MongoCollection;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.FeatureRoleUtil;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.mongodb.client.model.Filters.eq;
import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;

public class TicketCategoryUtils {

    private static final String COLLECTION = "ticket_categories";

    public static Optional<TicketCategory> findById(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return Optional.empty();
        }
        Document doc = DBUtils.getDBObjectByCollAndID(COLLECTION, categoryId);
        if (doc == null) {
            return Optional.empty();
        }
        return Optional.of(GsonUtils.getGson().fromJson(doc.toJson(), TicketCategory.class));
    }

    public static List<TicketCategory> findByGuildId(String guildId) {
        if (guildId == null || guildId.isBlank()) {
            return List.of();
        }
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        Bson filter = eq("guildId", guildId);
        List<TicketCategory> result = new ArrayList<>();
        for (Document doc : collection.find(filter)) {
            result.add(GsonUtils.getGson().fromJson(doc.toJson(), TicketCategory.class));
        }
        return result;
    }

    public static Set<String> findManagerRoleIdsByGuildId(String guildId) {
        Set<String> roleIds = new LinkedHashSet<>();
        for (TicketCategory category : findByGuildId(guildId)) {
            String roleId = category.getManagerRoleId();
            if (FeatureRoleUtil.isConfiguredRoleId(roleId)) {
                roleIds.add(roleId);
            }
        }
        return roleIds;
    }

    public static void save(TicketCategory category) {
        updateObjInDB(category, true);
    }

    /**
     * Delete a ticket category by id. Does not check guildId; caller must validate.
     */
    public static boolean delete(String categoryId) {
        if (categoryId == null || categoryId.isBlank()) {
            return false;
        }
        MongoCollection<Document> collection = Bot.database.getCollection(COLLECTION);
        return collection.deleteOne(eq("snowflakeID", categoryId)).getDeletedCount() > 0;
    }

    /**
     * Increment and return the new ticket counter for the category. Saves the category.
     */
    public static int getAndIncrementTicketCounter(TicketCategory category) {
        int next = category.getTicketCounter() + 1;
        category.setTicketCounter(next);
        save(category);
        return next;
    }
}
