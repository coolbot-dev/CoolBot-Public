package dev.coolbot.bot.api.v2.dto.template;

/**
 * Xenon-compatible role: id = template-local role id (0 = @everyone).
 */
public class XenonRole {
    private int id;
    private String name;
    private long permissions;
    private int color;
    private boolean hoist;
    private boolean mentionable;
    private String icon;
    private String unicode_emoji;

    public XenonRole() {
        this.icon = "";
        this.unicode_emoji = "";
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public long getPermissions() { return permissions; }
    public void setPermissions(long permissions) { this.permissions = permissions; }
    public int getColor() { return color; }
    public void setColor(int color) { this.color = color; }
    public boolean isHoist() { return hoist; }
    public void setHoist(boolean hoist) { this.hoist = hoist; }
    public boolean isMentionable() { return mentionable; }
    public void setMentionable(boolean mentionable) { this.mentionable = mentionable; }
    public String getIcon() { return icon != null ? icon : ""; }
    public void setIcon(String icon) { this.icon = icon; }
    public String getUnicode_emoji() { return unicode_emoji != null ? unicode_emoji : ""; }
    public void setUnicode_emoji(String unicode_emoji) { this.unicode_emoji = unicode_emoji; }
}
