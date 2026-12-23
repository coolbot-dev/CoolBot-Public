package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

public class DropItem {
    private String item_name;
    private String description;
    private String wiki_link;
    private Drop[] drop;

    public String getItem_name() {
        return item_name;
    }

    public Drop[] getDrops() {
        return drop;
    }

    public String getWiki_link() {
        return wiki_link;
    }

    public void setWiki_link(String wiki_link) {
        this.wiki_link = wiki_link;
    }
}
