package dev.coolbot.bot.utils.wf;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.*;
import dev.coolbot.bot.utils.*;
import me.xdrop.fuzzywuzzy.FuzzySearch;
import me.xdrop.fuzzywuzzy.model.ExtractedResult;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.MessageEmbed;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import java.awt.*;
import java.io.*;
import java.net.MalformedURLException;
import java.net.URL;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.*;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;
import static dev.coolbot.bot.utils.GeneralUtils.getTime;
import static dev.coolbot.bot.utils.Log.logStackTrace;


public class WarframeAPI {

    public Map<String, List<Fissure>> sentFissures;
    Map<String, Fissure> fissures;

    public WarframeAPI() {
        fissures = new HashMap<>();
        sentFissures = new HashMap<>();
    }

    public static List<MessageEmbed> getVoidFissures(String tier) {

        Reader in = getReader("fissures");
        Gson gson = GsonUtils.getGson();

        Comparator<Fissure> compare = new Comparator<Fissure>() {
            public int compare(Fissure f1, Fissure f2) {
                if (f1.getTierNum() < f2.getTierNum()) {
                    return -1;
                } else if (f1.getTierNum() > f2.getTierNum()) {
                    return 1;
                } else {
                    return 0;
                }
            }
        };
        List<MessageEmbed> embedList = new ArrayList<>();
        for (Fissure f : gson.fromJson(in, Fissure[].class)) {
            f.asEmbed();
        }
        return embedList;
    }

    /**
     * Retrieves the market orders for a given item.
     * This method has been deprecated.
     *
     * @param itemName   the name of the item to search for
     * @param onlineOnly true if only online orders should be considered, false otherwise
     * @param guild      the guild in which the orders are being retrieved
     * @return an EmbedBuilder containing the market orders information for the item
     */
    @Deprecated
    public static EmbedBuilder getOrders(String itemName, boolean onlineOnly, Guild guild) {

        EmbedBuilder eb = EmbedUtils.getBuilder();
        ItemList itemList = null;

        try {
            itemList = getItemList();
        } catch (Exception e) {
            return EmbedUtils.errorBuilder(e);
        }

        Gson gson = GsonUtils.getGson();


        // Extract exact item from list
        Item closestItem = null;
        int closestScore = -1;
        for (Item item : itemList.getItems()) {
            ExtractedResult result = FuzzySearch.extractOne(item.getItemName().toLowerCase(Locale.ROOT),
                    Collections.singleton(itemName.toLowerCase(Locale.ROOT)));
            if (result.getScore() > closestScore) {
                closestItem = item;
                closestScore = result.getScore();
            }
        }


        if (closestItem == null) {
            eb.setTitle("Error!");
            eb.setDescription("No item with that name was found!");
            eb.setTimestamp(ZonedDateTime.now());
            return eb;
        }

        String urlName = closestItem.getUrlName();
        String thumb = closestItem.getThumb();
        String item_name = closestItem.getItemName();

        Order[] orders = new Order[0];
        try {
            orders = getMarketItem(urlName).getOrders();
        } catch (IOException e) {
            return EmbedUtils.getBuilder().setTitle("Error!").setColor(Color.RED);
        }

        int totalOrders = orders.length;
        int totalPlat = 0;
        int lowestPlat = Integer.MAX_VALUE;

        for (Order order : orders) {
            if (order.getOrderType().equalsIgnoreCase("sell")) {
                if (onlineOnly) {
                    if (!order.getStatus().equalsIgnoreCase("offline")) {
                        totalPlat = totalPlat + order.getPrice();
                        if (order.getPrice() < lowestPlat) {
                            lowestPlat = order.getPrice();
                        }
                    }
                } else {
                    totalOrders++;
                    totalPlat = totalPlat + order.getPrice();
                    if (order.getPrice() < lowestPlat) {
                        lowestPlat = order.getPrice();
                    }
                }
            }
        }

        String platEmote = "";
        if (!guild.getEmojisByName("platinum", true).isEmpty()) {
            platEmote = guild.getEmojisByName("platinum", true).get(0).getAsMention();
            platEmote += " ";
        }
        String ducatEmote = "";
        if (!guild.getEmojisByName("ducats", true).isEmpty()) {
            ducatEmote = guild.getEmojisByName("ducats", true).get(0).getAsMention();
            ducatEmote += " ";
        }
        eb.setTitle(item_name + (onlineOnly ? " (Online)" : " (All)"), "https://warframe.market/items/" + urlName);
        eb.setThumbnail("https://warframe.market/static/assets/" + thumb);

        StringBuilder description = new StringBuilder(String.format("> **Total orders: `%s`\n> Average %sprice: `%.2f`\n> Lowest %sprice: `%s`**", totalOrders, platEmote, ((double) totalPlat / (double) totalOrders), platEmote, lowestPlat));

        RichItem item = null;
        try {
            item = getItem(closestItem.getUrlName());
        } catch (IOException e) {
            return EmbedUtils.errorBuilder(e);
        }
        RichItem.ItemFull itemFull = item.getItem(closestItem.getUrlName());
        if (itemFull != null) {
            description.append("\n> Trading tax: `").append(itemFull.getTrading_tax()).append("`\n> Ducat ").append(ducatEmote)
                    .append("value: `").append(itemFull.getDucats()).append("`");
        }
        eb.setDescription(description);
        eb.setFooter(urlName);
        return eb;
    }

    public static void getDrops(String itemName, SlashCommandContext ctx) {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        ItemList i = null;
        try {
            i = getItemList();
        } catch (IOException e) {
            Log.logStackTrace(e);
            ctx.respondEmbed(EmbedUtils.error(e), true);
        }
        Gson gson = new GsonBuilder().setLenient().create();

        String url_name = null;
        for (Item item : i.getItems()) {
            if (item.getItemName().equalsIgnoreCase(itemName)) {
                url_name = item.getUrlName();
            }
        }
        if (url_name == null) {
            eb.setTitle("Error!");
            eb.setDescription("No item with that name was found!");
            eb.setTimestamp(ZonedDateTime.now());
            ctx.getEvent().replyEmbeds(eb.build()).queue();
            return;
        }

        String line = null;
        try {
            URL url;
            InputStream is = null;
            BufferedReader br;
            url = new URL("https://api.warframe.market/v1/items/" + url_name);
            is = url.openStream();  // throws an IOException
            br = new BufferedReader(new InputStreamReader(is));
            line = br.readLine();
            line = line.substring(0, line.lastIndexOf("]") + 1);
            line = line.substring(line.indexOf("[") - 1);
            line = line.trim();

        } catch (IOException e) {
            logStackTrace(e);
        }

        SetItem[] items = gson.fromJson(line, SetItem[].class);

        String ducatEmote = "";
        if (!ctx.getGuild().getEmojisByName("ducats", true).isEmpty()) {
            ducatEmote = ctx.getGuild().getEmojisByName("ducats", true).get(0).getAsMention();
        }
        for (SetItem item : items) {
            if (item.getUrl_name().equalsIgnoreCase(url_name) || itemName.toLowerCase(Locale.ROOT).contains("set")) {
                if (!item.getUrl_name().contains("set")) {
                    // Title
                    eb = EmbedUtils.getBuilder();
                    eb.setTitle(capitalizeString(item.getUrl_name().replaceAll("_", " ")), "https://warframe.market/items/" + item.getUrl_name());
                    eb.setThumbnail("https://warframe.market/static/assets/" + item.getSub_icon());


                    // Fields
                    if (item.getDucats() != 0) {
                        eb.addField("Value", ducatEmote + " " + item.getDucats(), false);
                        for (Drop d : item.getDropItem().getDrops()) {
                            String url = "https://warframe.fandom.com/wiki/" + d.getUrl_name();
                            String vaultString = getVaultString(d.getLink());
                            eb.addField(d.getName(), "[Link](" + url + ") " + vaultString, false);
                        }
                    } else {
                        eb.setDescription("Item does not drop from relics!");
                    }
                    // Footer
                    eb.setColor(Color.cyan);
                    eb.setFooter("Requested at: " + getTime());
                    ctx.getChannel().sendMessageEmbeds(eb.build()).queue();
                }
            }

        }
    }

    private static Drop[] getUnvaultedRelics() {
        String directory = Bot.config.getDirectory();
        String itemsPath = directory + Bot.fileSep + "Warframe" + Bot.fileSep + "unvaulted.json";
        File relicsFile = new File(itemsPath);
        Gson gson = GsonUtils.getGson();
        Reader in = null;
        try {
            in = new FileReader(relicsFile);
        } catch (IOException e) {
            logStackTrace(e);
        }
        UnvaultedRelics uvr = gson.fromJson(in, UnvaultedRelics.class);
        return uvr.getRelics();
    }

    public static String getVaultString(String urlName) {
        for (Drop d : getUnvaultedRelics()) {
            if (d.getLink().equalsIgnoreCase(urlName)) {
                return "(Unvaulted)";
            }
        }
        return "(Vaulted)";
    }

    /**
     * Returns the saved list of items, updates if older than 40 hours or does not exist
     *
     * @return {@link ItemList}
     */
    public static ItemList getItemList() throws IOException {
        String relativePath = String.format("%sWarframe%sitems.json", Bot.fileSep, Bot.fileSep);
        String directory = Bot.config.getDirectory();
        String itemsPath = directory + Bot.fileSep + "Warframe" + Bot.fileSep + "items.json";
        File itemsFile = FileUtils.getFile(relativePath);
        long expiryTime = new Date().getTime() - (60 * 60 * 48 * 1000); // keep file for 48 hours max
        Gson gson = GsonUtils.getGson();
        if (!itemsFile.exists() || itemsFile.lastModified() < expiryTime) {
            Log.format(LogLevel.INFO, "Updating cached Warframe items.json");

            String result = doRequest("https://api.warframe.market/v1/items");
            itemsFile = FileUtils.writeToStr(relativePath, gson.toJson(gson.fromJson(result, HashMap.class).get("payload")));
        }
        Reader in = new FileReader(itemsFile);

        return gson.fromJson(in, ItemList.class);
    }

    public static Node[] searchNode(String search) throws IOException {
        String result = doRequest(String.format("https://api.warframestat.us/solNodes/search/%s", search));
        if (result == null) {
            return new Node[]{};
        }
        Node[] nodes = GsonUtils.parseAndGet(result.substring(1, result.length() - 1), Node[].class, "nodes");

        List<String> eligibleTypes = new ArrayList<>();
        eligibleTypes.add("Capture");
        eligibleTypes.add("Defense");
        eligibleTypes.add("Excavation");
        eligibleTypes.add("Exterminate");
        eligibleTypes.add("Interception");
        eligibleTypes.add("Rescue");
        eligibleTypes.add("Survival");


        List<Node> eligibleNodes = new ArrayList<>();
        for (Node node : nodes) {
            if (eligibleTypes.contains(node.getType())) {
                eligibleNodes.add(node);
            }
        }

        return eligibleNodes.toArray(new Node[0]);
    }

    public static MarketItem getMarketItem(String itemName) throws IOException {

        String result = doRequest("https://api.warframe.market/v1/items/" + itemName + "/orders?include=item");
        if (result != null) {
            return GsonUtils.parseAndGet(result, MarketItem.class, "payload");
        }
        throw new IOException("The request returned an invalid result");
    }

    public static String doRequest(String url) throws IOException {
        // Use the improved doRequest from WarframeUtil which includes timeout handling
        return WarframeUtil.doRequest(url);
    }

    public static RichItem getItem(String name) throws IOException {
        String result = null;
        try {
            result = doRequest("https://api.warframe.market/v1/items/" + name);
        } catch (IOException e) {
            Log.error("Failure getting item");
            Log.logStackTrace(e);
            throw e;
        }
        return GsonUtils.parseAndGet(GsonUtils.parseAndGetString(result, "payload"), RichItem.class, "item");
    }

    @Deprecated
    private static Reader getReader(String api) {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        URL url = null;
        try {
            url = new URL("https://api.warframestat.us/pc/" + api);
        } catch (MalformedURLException e) {
            logStackTrace(e);
        }
        Reader in = null;
        try {
            in = new BufferedReader(new InputStreamReader(url.openStream()));
        } catch (IOException e) {
            logStackTrace(e);
        }
        return in;
    }

    public static EmbedBuilder globalUpgradeCheck() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        Reader in = getReader("globalUpgrades");
        Gson gson = GsonUtils.getGson();
        Upgrade[] upgrades = gson.fromJson(in, Upgrade[].class);

        eb.setTitle("Active Global Upgrades");
        eb.setColor(Color.cyan);
        if (upgrades == null) {
            eb.addField("No Upgrades Active", "", true);
            return eb;
        } else {
            for (Upgrade u : upgrades) {
                for (MessageEmbed.Field f : u.getUpgrade().getFields()) {
                    eb.addField(f);
                }
            }
        }
        return eb;
    }

    public static MessageEmbed sortieCheck() {
        Reader in = getReader("sortie");
        Gson gson = GsonUtils.getGson();
        Sortie s = gson.fromJson(in, Sortie.class);
        return s.asEmbed();
    }

    public static MessageEmbed arbitrationCheck() {
        Reader in = getReader("arbitration");
        Gson gson = GsonUtils.getGson();
        Arbitration a = gson.fromJson(in, Arbitration.class);
        return a.asEmbed();
    }

    public static Invasion[] getInvasions() {
        Invasion[] invasions = null;

        try {
            invasions = (GsonUtils.fromJson(doRequest("https://api.warframestat.us/pc/invasions"), Invasion[].class));
        } catch (Exception e) {
            Log.logStackTrace(e);
        }
        return invasions;
    }

    public static Alert[] getAlerts(){
        Alert[] alerts = null;

        try {
            alerts = GsonUtils.fromJson(doRequest("https://api.warframestat.us/pc/alerts?language=en"), Alert[].class);
        } catch (Exception e){
            Log.logStackTrace(e);
        }
        return alerts;
    }

    public Map<String, Fissure> getFissures() {
        return fissures;
    }

    public void updateVoidFissures() {
        String result = null;
        try {
            result = doRequest("https://api.warframestat.us/pc/fissures");
        } catch (IOException e) {
            Log.logStackTrace(e);
            return;
        }

        if (result == null || result.isEmpty()) {
            Log.format(LogLevel.WARN, "Fissures API returned null or empty response");
            return;
        }

        Fissure[] fiss = null;
        try {
            fiss = GsonUtils.fromJson(result, Fissure[].class);
        } catch (Exception e) {
            Log.format(LogLevel.ERROR, "Failed to parse fissures JSON");
            Log.logStackTrace(e);
            return;
        }

        if (fiss == null || fiss.length == 0) {
            Log.format(LogLevel.DEBUG, "No fissures returned from API");
            return;
        }

        Log.format(LogLevel.DEBUG, "Parsed %d fissures from API", fiss.length);

        // Get all current fissure IDs to track what should be removed
        Set<String> currentIds = new HashSet<>(fissures.keySet());
        Set<String> activeIds = new HashSet<>();
        int expiredCount = 0;
        int errorCount = 0;
        
        // Update or add all fissures from API response
        for (Fissure fissure : fiss) {
            if (fissure == null || fissure.getId() == null) {
                Log.format(LogLevel.DEBUG, "Skipping null fissure or null ID");
                continue;
            }
            
            try {
                // Check if expired
                boolean expired = false;
                try {
                    expired = fissure.isExpired();
                } catch (Exception e) {
                    Log.format(LogLevel.WARN, "Error checking if fissure %s is expired: %s", 
                            fissure.getId(), e.getMessage());
                    errorCount++;
                    continue;
                }
                
                if (expired) {
                    expiredCount++;
                    Log.format(LogLevel.DEBUG, "Skipping expired fissure %s (expiry: %s)", 
                            fissure.getId(), fissure.getExpiry());
                    continue;
                }
                
                // Always update/add fissure to get latest data
                // This ensures new fissures are added and existing ones are refreshed
                fissures.put(fissure.getId(), fissure);
                activeIds.add(fissure.getId());
                Log.format(LogLevel.DEBUG, "Added/updated fissure %s (expiry: %s)", 
                        fissure.getId(), fissure.getExpiry());
            } catch (Exception e) {
                errorCount++;
                Log.format(LogLevel.WARN, "Error processing fissure %s: %s", 
                        fissure.getId(), e.getMessage());
                Log.logStackTrace(e);
            }
        }
        
        // Remove fissures that are no longer in the API response (they've expired)
        currentIds.removeAll(activeIds);
        for (String expiredId : currentIds) {
            fissures.remove(expiredId);
        }
        
        Log.format(LogLevel.DEBUG, "Updated fissures: %d active fissures (added/updated: %d, removed: %d, expired: %d, errors: %d)", 
                activeIds.size(), activeIds.size(), currentIds.size(), expiredCount, errorCount);
    }

    public List<Fissure> getActiveFissures() {
        List<Fissure> fissureList = new ArrayList<>();
        fissures.forEach((id, fissure) -> {
            if (!fissure.isExpired()) {
                fissureList.add(fissure);
            }
        });
        return fissureList;
    }

    public List<Fissure> removeExpiredFissures() {
        List<Fissure> expired = new ArrayList<>();
        fissures.forEach((id, fissure) -> {
            if (fissure.isExpired()) {
                expired.add(fissure);
            }
        });
        expired.forEach(fissure -> fissures.remove(fissure.getId()));
        return expired;
    }

}

