package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

import static dev.coolbot.bot.utils.GeneralUtils.capitalizeString;

public class Drop {
    public String name;
    public String link;

    public String getLink() {
        return link;
    }

    public String getName() {
        return name;
    }

    public String getUrl_name() {
        String[] relic = link.split("_");
        return capitalizeString(relic[0]) + "_" + capitalizeString(relic[1]);
    }

    public String toString() {
        return name + " : " + link;
    }
}
