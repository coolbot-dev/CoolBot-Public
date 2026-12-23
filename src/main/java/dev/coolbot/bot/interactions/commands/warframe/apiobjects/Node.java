package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import com.google.gson.annotations.SerializedName;

public class Node {
    private String enemy;
    private String type;
    @SerializedName("value")
    private String name;

    public String getName() {
        return name;
    }

    public String getEnemy() {
        return enemy;
    }

    public String getType() {
        return type;
    }

    @Override
    public String toString() {
        return "Node{" +
                "enemy='" + enemy + '\'' +
                ", type='" + type + '\'' +
                ", name='" + name + '\'' +
                '}';
    }
}
