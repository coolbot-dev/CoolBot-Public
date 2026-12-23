package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import dev.coolbot.bot.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

import java.awt.*;

public class Invasion {
    private String id;
    private String desc;
    private String description;
    private String activation;
    private String node;
    private boolean vsInfestation;
    private boolean completed;
    private double completion;
    private int count;
    private int requiredRuns;
    private InvasionParticipant attacker;
    private InvasionParticipant defender;



    public String getActivation() {
        return activation;
    }

    public String getId() {
        return id;
    }

    public String getCompletion(){
        return String.format("%.2f", completion);
    }

    public String getCombinedId(){
        return getId() + ":" + getCompletion();
    }

    public String getDesc() {
        return desc;
    }

    public String getNode() {
        return node;
    }

    public boolean isCompleted() {
        return completed;
    }

    public InvasionParticipant getAttacker() {
        return attacker;
    }

    public InvasionParticipant.InvasionReward getAttackerRewards() {
        return attacker.getReward();
    }

    public InvasionParticipant.InvasionReward getDefenderRewards() {
        return defender.getReward();
    }

    public MessageEmbed asEmbed() {
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setTitle(desc);
        eb.setFooter(getCombinedId());
        int color = attacker.getReward() != null ? attacker.getReward().getColor() : 0xFFFFFF;
        eb.setColor(color);
        eb.setThumbnail("https://raw.githubusercontent.com/WFCD/genesis-assets/master/img/invasion.png");
        StringBuilder description = new StringBuilder();
        description.append("**").append(desc).append("** at **").append(node).append(String.format("**\n> %.2f", completion))
                .append("% complete (").append(count).append("/").append(requiredRuns).append(")\n");
        String attackerReward = "No reward";
        String attackerItemString = attacker.getReward() != null ? attacker.getReward().getItemString() : null;
        if (attackerItemString != null && !attackerItemString.isBlank()) {
            attackerReward = attackerItemString;
        }
        description.append(attacker.getFaction()).append(" (Attacking)\n> ").append(attackerReward).append("\n");
        String defenderReward = "No reward";
        String defenderItemString = defender.getReward() != null ? defender.getReward().getItemString() : null;
        if (defenderItemString != null && !defenderItemString.isBlank()) {
            defenderReward = defenderItemString;
        }
        description.append(defender.getFaction()).append(" (Defending)\n> ").append(defenderReward).append("\n");
        eb.setDescription(description.toString());

        return eb.build();
    }

    @Override
    public String toString() {
        return "Invasion{" +
                "id='" + id + '\'' +
                ", desc='" + desc + '\'' +
                ", description='" + description + '\'' +
                ", node='" + node + '\'' +
                ", vsInfestation=" + vsInfestation +
                ", completed=" + completed +
                ", completion=" + completion +
                ", attacker=" + attacker +
                ", defender=" + defender +
                '}';
    }

    public static class InvasionParticipant {
        private String faction;
        private InvasionReward reward;

        public String getFaction() {
            return faction;
        }

        public InvasionReward getReward() {
            return reward;
        }


        @Override
        public String toString() {
            return "InvasionParticipant{" +
                    "faction='" + faction + '\'' +
                    ", reward=" + reward +
                    '}';
        }

        public static class InvasionReward {
            private String thumbnail;
            private int color;
            private int credits;
            private String itemString;
            private InvasionItem[] countedItems;

            public String getItemString() {
                return itemString;
            }

            public String getItemKey() {
                return countedItems[0].getKey();
            }

            public int getColor() {
                return color;
            }

            @Override
            public String toString() {
                return "InvasionReward{" +
                        "thumbnail='" + thumbnail + '\'' +
                        ", color=" + color +
                        ", credits=" + credits +
                        ", itemString='" + itemString + '\'' +
                        '}';
            }

            public static class InvasionItem {
                private int count;
                private String key;

                public String getKey() {
                    return key;
                }

                public int getCount() {
                    return count;
                }
            }
        }

    }
}
