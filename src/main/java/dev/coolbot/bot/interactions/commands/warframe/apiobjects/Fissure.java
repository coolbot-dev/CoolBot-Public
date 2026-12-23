package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import com.google.gson.annotations.SerializedName;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Date;

public class Fissure {
    private String id;
    private String activation;
    private String startString;
    private String expiry;
    private boolean active;
    private String node;
    private String missionType;
    @SerializedName("missionTypeKey")
    private String missionKey;
    private String enemy;
    private String enemyKey;
    private String nodeKey;
    private String tier;
    private int tierNum;
    private boolean expired;
    private String eta;
    private boolean isStorm;
    private boolean isHard;

    public String getId() {
        return id;
    }

    public String getMissionType() {
        return missionType;
    }

    public String getExpiry() {
        return expiry;
    }

    public ZonedDateTime getExpiryZoned() {
        if (expiry == null || expiry.isEmpty()) {
            throw new IllegalStateException("Expiry is null or empty for fissure: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(expiry, f);
    }

    public ZonedDateTime getStartZoned() {
        if (activation == null || activation.isEmpty()) {
            throw new IllegalStateException("Activation is null or empty for fissure: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(activation, f);
    }

    public boolean isExpired() {
        try {
            if (expiry == null || expiry.isEmpty()) {
                return true; // Consider null expiry as expired for safety
            }
            ZonedDateTime now = ZonedDateTime.now(ZoneId.of("UTC"));
            ZonedDateTime expiryTime = getExpiryZoned();
            return now.isAfter(expiryTime);
        } catch (Exception e) {
            // If we can't parse the expiry, consider it expired to be safe
            dev.coolbot.bot.utils.Log.format(dev.coolbot.bot.utils.LogLevel.WARN, 
                    "Error checking expiry for fissure %s: %s", getId(), e.getMessage());
            return true;
        }
    }

    public boolean isStorm() {
        return isStorm;
    }

    public int getTierNum() {
        return tierNum;
    }

    public String getTier() {
        return tier;
    }

    public EmbedBuilder getFissure() {
        expiry = expiry.replaceAll("T", "-");
        expiry = expiry.replaceAll("Z", "-");

        SimpleDateFormat sdf = new SimpleDateFormat();
        sdf.applyPattern("yyyy-MM-dd-HH:mm:ss.SSS-");
        Date d = null;
        try {
            d = sdf.parse(expiry);
        } catch (ParseException e) {
            Log.logStackTrace(e);
        }

        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.addField("Node", nodeKey, true);
        eb.addField("Type", missionKey, true);
        eb.addField("Enemy", enemyKey, true);
        eb.addField("Expires", "<t:" + d.getTime() / 1000 + ":R>", true);
        eb.setTimestamp(ZonedDateTime.now());
        return eb;
    }

    public MessageEmbed asEmbed() {
        EmbedBuilder builder = EmbedUtils.getBuilder();
        builder.setTitle((isHard ? "Steel Path " : "") + tier + (isStorm ? " Void Storm" : " fissure"));
        StringBuilder description = new StringBuilder();
        builder.setThumbnail(getUrl());
        description.append("**").append(missionType).append("** against **").append(enemyKey).append("** at **").append(nodeKey);

        description.append("**\n> Start time: <t:").append(getStartZoned().toEpochSecond()).append(":R>\n")
                .append("> End time: <t:").append(getExpiryZoned().toEpochSecond()).append(":R>\n");
        builder.setDescription(description);

        builder.setFooter(id);
        return builder.build();
    }

    public String getUrl() {
        return switch (tierNum) {
            case 2 ->
                    "https://static.wikia.nocookie.net/warframe/images/e/e0/MesoRelicIntact.png/revision/latest?cb=20230224234310";
            case 3 ->
                    "https://static.wikia.nocookie.net/warframe/images/9/97/NeoRelicIntact.png/revision/latest?cb=20230224234154";
            case 4 ->
                    "https://static.wikia.nocookie.net/warframe/images/b/bd/AxiRelicIntact.png/revision/latest?cb=20230224233954";
            case 5 ->
                    "https://static.wikia.nocookie.net/warframe/images/d/da/RequiemRelicIntact.png/revision/latest?cb=20230224234657";
            default ->
                    "https://static.wikia.nocookie.net/warframe/images/d/df/LithRelicIntact.png/revision/latest?cb=20230224234350";
        };
    }

    public String getNodeKey() {
        return nodeKey;
    }

    public boolean isHard() {
        return isHard;
    }

    @Override
    public String toString() {
        return "Fissure{" +
                "id='" + id + '\'' +
                ", activation='" + activation + '\'' +
                ", startString='" + startString + '\'' +
                ", expiry='" + expiry + '\'' +
                ", active=" + active +
                ", node='" + node + '\'' +
                ", missionType='" + missionType + '\'' +
                ", missionKey='" + missionKey + '\'' +
                ", enemy='" + enemy + '\'' +
                ", enemyKey='" + enemyKey + '\'' +
                ", nodeKey='" + nodeKey + '\'' +
                ", tier='" + tier + '\'' +
                ", tierNum=" + tierNum +
                ", expired=" + expired +
                ", eta='" + eta + '\'' +
                ", isStorm=" + isStorm +
                '}';
    }
}
