package dev.coolbot.bot.utils;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.result.UpdateResult;
import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.ErrorResponse;
import org.bson.Document;
import org.bson.types.ObjectId;

import java.util.HashSet;
import java.util.Set;

import static com.mongodb.client.model.Filters.eq;

/**
 * Weekly job: refresh Auth.js {@code users.name} and {@code users.image} from Discord for
 * every linked Discord account. Skips rows when the Discord user cannot be resolved via JDA
 * (e.g. unknown / inaccessible user).
 */
public class DashboardUserDiscordProfileSyncTask implements Runnable {

    private static final String DISCORD_PROVIDER = "discord";

    @Override
    public void run() {
        if (Bot.dashMongoDatabase == null) {
            Log.info("Dashboard user profile sync skipped: dashboard MongoDB not configured");
            return;
        }
        if (Bot.jda == null) {
            Log.info("Dashboard user profile sync skipped: JDA not available");
            return;
        }

        try {
            MongoCollection<Document> accounts = Bot.dashMongoDatabase.getCollection("accounts");
            MongoCollection<Document> users = Bot.dashMongoDatabase.getCollection("users");

            int updated = 0;
            int unchanged = 0;
            int skippedInaccessible = 0;
            int skippedBadRow = 0;
            Set<ObjectId> seenUserIds = new HashSet<>();

            for (Document acct : accounts.find(eq("provider", DISCORD_PROVIDER))) {
                ObjectId userOid = acct.getObjectId("userId");
                if (userOid == null) {
                    skippedBadRow++;
                    continue;
                }
                if (!seenUserIds.add(userOid)) {
                    continue;
                }

                Object rawPa = acct.get("providerAccountId");
                String snowflake = rawPa == null ? null : rawPa.toString().trim();
                if (snowflake == null || snowflake.isEmpty()) {
                    skippedBadRow++;
                    continue;
                }

                User discordUser = resolveDiscordUser(snowflake);
                if (discordUser == null) {
                    skippedInaccessible++;
                    continue;
                }

                String displayName = discordUser.getGlobalName();
                if (displayName == null || displayName.isBlank()) {
                    displayName = discordUser.getName();
                }
                String imageUrl = discordUser.getEffectiveAvatarUrl();

                Document existing = users.find(eq("_id", userOid)).first();
                if (existing == null) {
                    skippedBadRow++;
                    continue;
                }

                String oldName = existing.getString("name");
                String oldImage = existing.getString("image");
                if (displayName.equals(oldName) && java.util.Objects.equals(oldImage, imageUrl)) {
                    unchanged++;
                    continue;
                }

                UpdateResult ur = users.updateOne(
                    eq("_id", userOid),
                    new Document("$set", new Document("name", displayName).append("image", imageUrl))
                );
                if (ur.getModifiedCount() > 0) {
                    updated++;
                } else {
                    unchanged++;
                }
            }

            Log.info(String.format(
                "Dashboard user profile sync finished: updated=%d, unchanged=%d, skipped inaccessible=%d, skipped bad rows=%d",
                updated, unchanged, skippedInaccessible, skippedBadRow
            ));
        } catch (Exception e) {
            Log.error("Dashboard user profile sync failed: " + e.getMessage());
            Log.logStackTrace(e);
        }
    }

    /**
     * @return Discord {@link User}, or null if not available via JDA / Discord API.
     */
    private static User resolveDiscordUser(String snowflake) {
        try {
            User cached = Bot.jda.getUserById(snowflake);
            if (cached != null) {
                return cached;
            }
            return Bot.jda.retrieveUserById(snowflake).complete();
        } catch (ErrorResponseException e) {
            if (e.getErrorResponse() == ErrorResponse.UNKNOWN_USER) {
                return null;
            }
            Log.debug("Dashboard user sync: retrieveUserById failed for " + snowflake + ": " + e.getMessage());
            return null;
        } catch (Exception e) {
            Log.debug("Dashboard user sync: could not resolve " + snowflake + ": " + e.getMessage());
            return null;
        }
    }
}
