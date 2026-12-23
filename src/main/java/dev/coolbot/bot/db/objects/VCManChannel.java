package dev.coolbot.bot.db.objects;

import java.util.HashSet;
import java.util.Set;

public class VCManChannel extends DBObject {


    private Set<String> userList;
    private String activity;
    private String name;
    private String ownerId;
    private String sourceChannelId;
    private String categoryId;
    private boolean customName;
    private boolean relayOptIn;
    public boolean isRelayOptIn(){return relayOptIn;}
    private long lastRenameAtMs;

    public VCManChannel(String snowflakeID, String ownerId, String name, String activity, String sourceChannelId, String categoryId) {
        super(snowflakeID);
        this.name = name;
        this.userList = new HashSet<>();
        this.userList.add(ownerId);
        this.ownerId = ownerId;
        this.activity = activity;
        this.sourceChannelId = sourceChannelId;
        this.categoryId = categoryId;
        this.customName = false;
        this.lastRenameAtMs = 0L;
    }


    public String getActivity() {
        return activity;
    }

    public VCManChannel setActivity(String activity) {
        this.activity = activity;
        return this;
    }

    @Override
    public VCManChannel setSnowflakeID(String snowflakeID) {
        this.snowflakeID = snowflakeID;
        return this;
    }

    public Set<String> getUserList() {
        return userList;
    }

    public VCManChannel setUserList(Set<String> userList) {
        this.userList = userList;
        return this;
    }

    public String getName() {
        return name;
    }

    public VCManChannel setName(String name) {
        this.name = name;
        return this;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public VCManChannel setOwnerId(String ownerId) {
        this.ownerId = ownerId;
        return this;
    }

    public String getSourceChannelId() {
        return sourceChannelId;
    }

    public VCManChannel setSourceChannelId(String sourceChannelId) {
        this.sourceChannelId = sourceChannelId;
        return this;
    }

    public String getCategoryId() {
        return categoryId;
    }

    public VCManChannel setCategoryId(String categoryId) {
        this.categoryId = categoryId;
        return this;
    }

    public boolean isCustomName() {
        return customName;
    }

    public VCManChannel setCustomName(boolean customName) {
        this.customName = customName;
        return this;
    }

    public long getLastRenameAtMs() {
        return lastRenameAtMs;
    }

    public VCManChannel setLastRenameAtMs(long lastRenameAtMs) {
        this.lastRenameAtMs = lastRenameAtMs;
        return this;
    }
}
