package dev.coolbot.bot.interactions.commands.warframe.apiobjects;

public class SetItem {
    DropItem en;
    private String icon_format;
    private int mastery_level;
    private int trading_tax;
    private int quantity_for_set;
    private String url_name;
    private String[] tags;
    private String sub_icon;
    private String id;
    private int ducats;
    private String thumb;
    private boolean set_root;
    private String icon;

    public DropItem getDropItem() {
        return en;
    }


    public String getUrl_name() {
        return url_name;
    }

    public void setUrl_name(String url_name) {
        this.url_name = url_name;
    }

    public int getDucats() {
        return ducats;
    }

    public void setDucats(int ducats) {
        this.ducats = ducats;
    }

    public String getThumb() {
        return thumb;
    }

    public void setThumb(String thumb) {
        this.thumb = thumb;
    }

    public String getSub_icon() {
        return sub_icon;
    }

    public void setSub_icon(String sub_icon) {
        this.sub_icon = sub_icon;
    }
}
