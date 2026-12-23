package dev.coolbot.bot.interactions.commands.warframe.apiobjects;


public class ItemList {
    Item[] items;

    public String toString() {
        return String.valueOf(items.length);
    }

    public Item[] getItems() {
        return items;
    }


}
