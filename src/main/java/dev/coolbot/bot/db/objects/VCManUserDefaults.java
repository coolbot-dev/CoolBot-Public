package dev.coolbot.bot.db.objects;

public class VCManUserDefaults extends DBObject {

    private String guildId;
    private String userId;
    private String defaultName;
    private Integer defaultLimit;

    public VCManUserDefaults(String guildId, String userId) {
        super(getDefaultsId(guildId, userId));
        this.guildId = guildId;
        this.userId = userId;
    }

    public static String getDefaultsId(String guildId, String userId) {
        return guildId + ":" + userId;
    }

    public String getGuildId() {
        return guildId;
    }

    public VCManUserDefaults setGuildId(String guildId) {
        this.guildId = guildId;
        return this;
    }

    public String getUserId() {
        return userId;
    }

    public VCManUserDefaults setUserId(String userId) {
        this.userId = userId;
        return this;
    }

    public String getDefaultName() {
        return defaultName;
    }

    public VCManUserDefaults setDefaultName(String defaultName) {
        this.defaultName = defaultName;
        return this;
    }

    public Integer getDefaultLimit() {
        return defaultLimit;
    }

    public VCManUserDefaults setDefaultLimit(Integer defaultLimit) {
        this.defaultLimit = defaultLimit;
        return this;
    }

    public boolean hasDefaultName() {
        return defaultName != null && !defaultName.isBlank();
    }

    public boolean hasDefaultLimit() {
        return defaultLimit != null;
    }
}
