package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

public class Alert {
    private String id;
    private String activation;
    private String expiry;
    private boolean active;
    private AlertMission mission;

    public String getId() {
        return id;
    }

    public boolean isActive() {
        return active;
    }

    public ZonedDateTime getExpiryZoned() {
        if (expiry == null || expiry.isEmpty()) {
            throw new IllegalStateException("Expiry is null or empty for alert: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(expiry, f);
    }

    public ZonedDateTime getStartZoned() {
        if (activation == null || activation.isEmpty()) {
            throw new IllegalStateException("Activation is null or empty for alert: " + getId());
        }
        DateTimeFormatter f = DateTimeFormatter.ISO_DATE_TIME;
        return ZonedDateTime.parse(activation, f);
    }

    /**
     * Check if the alert has already expired
     * @return true if the alert has expired, false otherwise
     */
    public boolean isExpired() {
        try {
            if (expiry == null || expiry.isEmpty()) {
                return true; // Consider null expiry as expired for safety
            }
            return getExpiryZoned().isBefore(ZonedDateTime.now());
        } catch (Exception e) {
            // If we can't parse the expiry, consider it expired to be safe
            return true;
        }
    }

    public MessageEmbed asEmbed(){
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle("Alert!");
        int color = mission != null ? mission.getColor() : 0xFFFFFF;
        eb.setColor(color);
        eb.setFooter(id != null ? id : "");
        StringBuilder description = new StringBuilder();

        if (mission != null) {
            description.append("**").append(mission.getType() != null ? mission.getType() : "Unknown").append("** at **").append(mission.getNode() != null ? mission.getNode() : "Unknown")
                    .append("** against **").append(mission.getFaction() != null ? mission.getFaction() : "Unknown").append("** (");
            description.append(mission.getMinEnemyLevel()).append(" - ").append(mission.getMaxEnemyLevel()).append(")\n");
            
            String rewardsString = mission.getRewardString();
            if (rewardsString == null || rewardsString.isEmpty()) {
                rewardsString = "No rewards";
            }
            description.append("Rewards\n> ").append(rewardsString);
        } else {
            description.append("**Unknown Mission**");
        }
        
        try {
            if (activation != null) {
                description.append("\nStarts ").append("<t:").append(getStartZoned().toEpochSecond()).append(":R>\n> ");
            }
        } catch (Exception e) {
            description.append("\nStarts: Unknown");
        }
        
        try {
            if (expiry != null) {
                description.append("Ends ").append("<t:").append(getExpiryZoned().toEpochSecond()).append(":R>");
            }
        } catch (Exception e) {
            description.append("Ends: Unknown");
        }


        eb.setDescription(description);


        return eb.build();
    }





    public static class AlertMission{
        private String node;
        private String type;
        private String faction;
        private String asString;
        private int color;
        private int minEnemyLevel;
        private int maxEnemyLevel;
        Map<String, Object> reward;

        public String getNode() {
            return node;
        }

        public String getType() {
            return type;
        }

        public String getFaction() {
            return faction;
        }

        public String getAsString() {
            if (reward == null || reward.get("asString") == null) {
                return null;
            }
            return reward.get("asString").toString();
        }

        /**
         * Build a comprehensive reward string that includes all reward types:
         * - countedItems (e.g., "Marks of Valiance")
         * - credits
         * - items (from asString)
         */
        public String getRewardString() {
            if (reward == null) {
                return null;
            }

            StringBuilder rewardBuilder = new StringBuilder();

            // Handle countedItems (e.g., "Marks of Valiance")
            try {
                Object countedItemsObj = reward.get("countedItems");
                if (countedItemsObj != null && countedItemsObj instanceof java.util.List) {
                    @SuppressWarnings("unchecked")
                    java.util.List<Map<String, Object>> countedItems = (java.util.List<Map<String, Object>>) countedItemsObj;
                    for (Map<String, Object> item : countedItems) {
                        if (item != null) {
                            Object countObj = item.get("count");
                            Object typeObj = item.get("type");
                            Object keyObj = item.get("key");
                            
                            // Use type or key, whichever is available
                            String itemName = null;
                            if (typeObj != null) {
                                itemName = typeObj.toString();
                            } else if (keyObj != null) {
                                itemName = keyObj.toString();
                            }
                            
                            if (itemName != null && countObj != null) {
                                if (rewardBuilder.length() > 0) {
                                    rewardBuilder.append(", ");
                                }
                                rewardBuilder.append(countObj).append("x ").append(itemName);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                // Continue if countedItems parsing fails
            }

            // Handle credits
            try {
                Object creditsObj = reward.get("credits");
                if (creditsObj != null) {
                    int credits = 0;
                    if (creditsObj instanceof Number) {
                        credits = ((Number) creditsObj).intValue();
                    } else {
                        credits = Integer.parseInt(creditsObj.toString());
                    }
                    if (credits > 0) {
                        if (rewardBuilder.length() > 0) {
                            rewardBuilder.append(", ");
                        }
                        rewardBuilder.append(String.format("%,d credits", credits));
                    }
                }
            } catch (Exception e) {
                // Continue if credits parsing fails
            }

            // Handle itemString/asString for regular items
            try {
                String asString = getAsString();
                if (asString != null && !asString.isEmpty()) {
                    // Only add if we don't already have rewards
                    // (asString might duplicate countedItems info)
                    if (rewardBuilder.length() == 0) {
                        rewardBuilder.append(asString);
                    }
                }
            } catch (Exception e) {
                // Continue if asString fails
            }

            String result = rewardBuilder.toString();
            return result.isEmpty() ? null : result;
        }

        public int getColor() {
            return color;
        }

        public int getMinEnemyLevel() {
            return minEnemyLevel;
        }

        public int getMaxEnemyLevel() {
            return maxEnemyLevel;
        }
    }
}
