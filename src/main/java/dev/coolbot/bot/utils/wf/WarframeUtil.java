package dev.coolbot.bot.utils.wf;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.utils.*;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.RateLimitedException;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.*;

import static dev.coolbot.bot.utils.Log.logStackTrace;

public class WarframeUtil{


    /**
     * Retrieves the value for a specified key from the Warframe storage in the guild's configuration.
     *
     * @param guildConfig The guild configuration object.
     * @param key         The key to retrieve the value for.
     * @return The value associated with the specified key, or null if no value is found.
     */
    @Nullable
    static String getWarframeValue(GuildConfig guildConfig, String key) {
        Object warframe = guildConfig.getStorage("warframe").get(key);
        if (warframe != null) {
            return warframe.toString();
        } else {
            return null;
        }
    }

    @Nullable
    static boolean hasBeenAlerted(GuildConfig guildConfig, String item) {
        Map<String,Object> warframe = guildConfig.getStorage("warframe");

        Object alertedItemsObj = warframe.get("alerted-items");
        List<String> alertedItems = null;
        if(alertedItemsObj != null){
            alertedItems = (List<String>) alertedItemsObj;
            return alertedItems.contains(item);
        }

        return false;
    }
    @Nullable
    static GuildConfig addAlerted(GuildConfig guildConfig, String item) {
        Map<String,Object> warframe = guildConfig.getStorage("warframe");


        Object alertedItemsObj = warframe.get("alerted-items");
        List<String> alertedItems = null;
        if(alertedItemsObj != null){
            alertedItems = (List<String>) alertedItemsObj;
        } else {
            alertedItems = new ArrayList<>();
        }
        alertedItems.add(item);

        warframe.put("alerted-items", alertedItems);
        guildConfig.setStorage("warframe", warframe);
        return guildConfig;

    }

    /**
     * This method retrieves the Warframe category for the specified guild. If the guild has a configured category
     * ID for Warframe, the method returns the existing category. If no category is found, a new category is created
     * with the name "Warframe". The category ID is then stored in the guild's configuration for future use.
     *
     * @param guild The guild for which to retrieve the Warframe category.
     * @return The existing or newly created Warframe category.
     * @throws RateLimitedException If the Discord API rate limit is exceeded.
     */
    private static Category getWarframeCategory(Guild guild) throws RateLimitedException {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        String categoryId = getWarframeValue(guildConfig, "category-id");
        if (categoryId != null) {
            Category category = guild.getCategoryById(categoryId);
            if (category != null) {
                return category;
            } else {
                // Self-healing: category was deleted but storage still references it
                Log.format(LogLevel.WARN, "Warframe category %s not found for guild %s (%s), creating new one", 
                        categoryId, guild.getName(), guild.getId());
                // Clear invalid category ID from storage
                Map<String, Object> warframe = guildConfig.getStorage("warframe");
                warframe.remove("category-id");
                guildConfig.setStorage("warframe", warframe).updateSelf(false);
            }
        }
        // Create new category with timeout protection
        try {
            Category category = guild.createCategory("Warframe").complete(true);
            guildConfig.putStorageItem("warframe", "category-id", category.getId()).updateSelf(false);
            return category;
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Failed to create Warframe category for guild %s (%s)", 
                    guild.getName(), guild.getId());
            Log.logStackTrace(e);
            throw new RateLimitedException("Failed to create category", 0);
        }
    }

    static String zonedToTimestamp(ZonedDateTime time){
        return "<t:" + time.toEpochSecond() + ":R>";
    }

    /**
     * Sends a GET request to the specified URL and returns the response as a String.
     * Includes timeout handling and proper resource cleanup.
     *
     * @param url The URL to send the request to.
     * @return The response body as a String.
     * @throws IOException If an I/O error occurs.
     */
    public static String doRequest(String url) throws IOException {
        return doRequest(url, 30); // Default 30 second timeout
    }

    /**
     * Sends a GET request to the specified URL with a custom timeout.
     *
     * @param url The URL to send the request to.
     * @param timeoutSeconds Timeout in seconds.
     * @return The response body as a String.
     * @throws IOException If an I/O error occurs.
     */
    public static String doRequest(String url, int timeoutSeconds) throws IOException {
        CloseableHttpClient client = null;
        CloseableHttpResponse response = null;
        try {
            // Create client with timeout configuration
            org.apache.http.impl.client.HttpClientBuilder builder = HttpClients.custom();
            builder.setConnectionTimeToLive(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
            client = builder.build();
            
            HttpGet request = new HttpGet(url);
            // Set timeout
            org.apache.http.client.config.RequestConfig config = org.apache.http.client.config.RequestConfig.custom()
                    .setConnectTimeout(timeoutSeconds * 1000)
                    .setSocketTimeout(timeoutSeconds * 1000)
                    .setConnectionRequestTimeout(timeoutSeconds * 1000)
                    .build();
            request.setConfig(config);

            response = client.execute(request);

            HttpEntity entity = response.getEntity();
            if (response.getStatusLine().getStatusCode() == 200 && entity != null) {
                return EntityUtils.toString(entity);
            }
            throw new IOException("Invalid response code: " + response.getStatusLine().getStatusCode() + " URL: " + url);
        } catch (java.net.SocketTimeoutException e) {
            throw new IOException("Request timeout after " + timeoutSeconds + " seconds for URL: " + url, e);
        } catch (java.net.ConnectException e) {
            throw new IOException("Connection failed for URL: " + url, e);
        } finally {
            // Ensure resources are closed
            if (response != null) {
                try {
                    response.close();
                } catch (IOException e) {
                    Log.logStackTrace(e);
                }
            }
            if (client != null) {
                try {
                    client.close();
                } catch (IOException e) {
                    Log.logStackTrace(e);
                }
            }
        }
    }

    /**
     * Retrieves an existing text channel with the given name in the specified guild, or creates a new one if it doesn't exist.
     * Includes self-healing: validates channel exists and belongs to correct category.
     *
     * @param guild The guild in which to search for or create the channel.
     * @param name  The name of the channel to search for or create.
     * @return The existing or newly created text channel.
     * @throws RateLimitedException If the Discord API rate limit is exceeded.
     */
    static TextChannel getOrCreateChannel(Guild guild, String name) throws RateLimitedException {
        Category category = getWarframeCategory(guild);
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        String channelId = getWarframeValue(guildConfig, String.format("%s-id", name));
        if (channelId != null) {
            TextChannel channel = guild.getTextChannelById(channelId);
            if (channel != null) {
                try {
                    // Self-healing: ensure channel is in correct category
                    String parentCategoryId = channel.getParentCategoryId();
                    if (parentCategoryId == null || !parentCategoryId.equals(category.getId())) {
                        channel.getManager().setParent(category).queue(
                            success -> Log.debug("Moved channel " + name + " to Warframe category"),
                            failure -> {
                                Log.format(LogLevel.WARN, "Failed to move channel %s to category in guild %s (%s)", 
                                        name, guild.getName(), guild.getId());
                                Log.logStackTrace(failure);
                            }
                        );
                    }
                    return channel;
                } catch (Exception e) {
                    Log.format(LogLevel.WARN, "Error accessing channel %s (%s) in guild %s (%s), will recreate", 
                            name, channelId, guild.getName(), guild.getId());
                    Log.logStackTrace(e);
                    // Self-healing: clear invalid channel ID
                    Map<String, Object> warframe = guildConfig.getStorage("warframe");
                    warframe.remove(String.format("%s-id", name));
                    guildConfig.setStorage("warframe", warframe).updateSelf(false);
                }
            } else {
                // Self-healing: channel was deleted but storage still references it
                Log.format(LogLevel.DEBUG, "Channel %s (%s) not found for guild %s (%s), will recreate", 
                        name, channelId, guild.getName(), guild.getId());
                Map<String, Object> warframe = guildConfig.getStorage("warframe");
                warframe.remove(String.format("%s-id", name));
                guildConfig.setStorage("warframe", warframe).updateSelf(false);
            }
        }
        // Create new channel with timeout protection
        try {
            TextChannel channel = category.createTextChannel(name).complete(true);
            Log.debug("Created channel " + name + " for guild " + guild.getName());
            guildConfig.putStorageItem("warframe", String.format("%s-id", name), channel.getId()).updateSelf(true);
            return channel;
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Failed to create channel %s for guild %s (%s)", 
                    name, guild.getName(), guild.getId());
            Log.logStackTrace(e);
            throw new RateLimitedException("Failed to create channel", 0);
        }
    }


    /**
     * Retrieves an existing message with the given ID in the specified text channel, or returns an empty Optional if no message is found.
     *
     * @param channel   The text channel in which to search for the message.
     * @param messageId The ID of the message to retrieve.
     * @return An Optional containing the existing message with the given ID, or an empty Optional if no message is found.
     * @throws RateLimitedException If the Discord API rate limit is exceeded.
     */
    static Optional<Message> getMessageById(TextChannel channel, String messageId) throws RateLimitedException {

        if (messageId != null) {
            return channel.getIterableHistory().stream()
                    .filter(msg -> msg.getId().equals(messageId)).findFirst();
        } else {
            return Optional.empty();
        }

    }

    /**
     * Retrieves an existing message with the given name in the specified guild's channel,
     * or creates a new message if it doesn't exist.
     * Includes self-healing: validates message exists, recreates if missing.
     *
     * @param guild       The guild in which to search for or create the message.
     * @param channel     The text channel in which to search for or create the message.
     * @param messageName The name of the message to search for or create.
     * @return The existing or newly created message.
     * @throws RateLimitedException If the Discord API rate limit is exceeded.
     */
    static Message getOrCreateMessage(Guild guild, @NotNull TextChannel channel, String messageName) throws RateLimitedException {
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        String messageId = getWarframeValue(guildConfig, messageName);
        if (messageId != null) {
            try {
                Optional<Message> message = channel.getIterableHistory().stream()
                        .limit(100) // Limit search to prevent hanging on large channels
                        .filter(msg -> msg.getId().equals(messageId)).findFirst();
                if (message.isPresent()) {
                    return message.get();
                }
            } catch (Exception e) {
                Log.format(LogLevel.WARN, "Error retrieving message %s (%s) in channel %s for guild %s (%s), will recreate", 
                        messageName, messageId, channel.getName(), guild.getName(), guild.getId());
                Log.logStackTrace(e);
            }
            // Self-healing: message was deleted but storage still references it
            Log.format(LogLevel.DEBUG, "Message %s (%s) not found in channel %s for guild %s (%s), will recreate", 
                    messageName, messageId, channel.getName(), guild.getName(), guild.getId());
            Map<String, Object> warframe = guildConfig.getStorage("warframe");
            warframe.remove(messageName);
            guildConfig.setStorage("warframe", warframe).updateSelf(false);
        }
        // Create new message with timeout protection
        try {
            Message createdMessage = channel.sendMessageEmbeds(EmbedUtils.getBuilder().setTitle("default").setFooter(messageName).build())
                    .complete(true);
            guildConfig.putStorageItem("warframe", messageName, createdMessage.getId()).updateSelf(false);
            return createdMessage;
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Failed to create message %s in channel %s for guild %s (%s)", 
                    messageName, channel.getName(), guild.getName(), guild.getId());
            Log.logStackTrace(e);
            throw new RateLimitedException("Failed to create message", 0);
        }
    }
}
