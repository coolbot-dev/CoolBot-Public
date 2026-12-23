package dev.coolbot.bot.db.objects;

import java.util.HashMap;
import java.util.Map;

public class GuildBrandingProfile extends DBObject {
    private String guildId;
    private String nickname;
    private String bio;
    private String avatarUrl;
    private String bannerUrl;
    private boolean resetNickname;
    private boolean resetBio;
    private boolean resetAvatar;
    private boolean resetBanner;
    private Long lastAppliedAt;
    private String lastAppliedBy;
    private String lastApplyStatus;
    private String lastApplyError;
    private Map<String, Object> lastAppliedSnapshot;
    private Map<String, Object> lastApplyResults;

    public GuildBrandingProfile() {
        super(null);
        this.lastAppliedSnapshot = new HashMap<>();
        this.lastApplyResults = new HashMap<>();
    }

    public GuildBrandingProfile(String guildId) {
        super(guildId);
        this.guildId = guildId;
        this.lastAppliedSnapshot = new HashMap<>();
        this.lastApplyResults = new HashMap<>();
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
        this.snowflakeID = guildId;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getBio() {
        return bio;
    }

    public void setBio(String bio) {
        this.bio = bio;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public String getBannerUrl() {
        return bannerUrl;
    }

    public void setBannerUrl(String bannerUrl) {
        this.bannerUrl = bannerUrl;
    }

    public boolean isResetNickname() {
        return resetNickname;
    }

    public void setResetNickname(boolean resetNickname) {
        this.resetNickname = resetNickname;
    }

    public boolean isResetBio() {
        return resetBio;
    }

    public void setResetBio(boolean resetBio) {
        this.resetBio = resetBio;
    }

    public boolean isResetAvatar() {
        return resetAvatar;
    }

    public void setResetAvatar(boolean resetAvatar) {
        this.resetAvatar = resetAvatar;
    }

    public boolean isResetBanner() {
        return resetBanner;
    }

    public void setResetBanner(boolean resetBanner) {
        this.resetBanner = resetBanner;
    }

    public Long getLastAppliedAt() {
        return lastAppliedAt;
    }

    public void setLastAppliedAt(Long lastAppliedAt) {
        this.lastAppliedAt = lastAppliedAt;
    }

    public String getLastAppliedBy() {
        return lastAppliedBy;
    }

    public void setLastAppliedBy(String lastAppliedBy) {
        this.lastAppliedBy = lastAppliedBy;
    }

    public String getLastApplyStatus() {
        return lastApplyStatus;
    }

    public void setLastApplyStatus(String lastApplyStatus) {
        this.lastApplyStatus = lastApplyStatus;
    }

    public String getLastApplyError() {
        return lastApplyError;
    }

    public void setLastApplyError(String lastApplyError) {
        this.lastApplyError = lastApplyError;
    }

    public Map<String, Object> getLastAppliedSnapshot() {
        if (lastAppliedSnapshot == null) {
            lastAppliedSnapshot = new HashMap<>();
        }
        return lastAppliedSnapshot;
    }

    public void setLastAppliedSnapshot(Map<String, Object> lastAppliedSnapshot) {
        this.lastAppliedSnapshot = lastAppliedSnapshot == null ? new HashMap<>() : new HashMap<>(lastAppliedSnapshot);
    }

    public Map<String, Object> getLastApplyResults() {
        if (lastApplyResults == null) {
            lastApplyResults = new HashMap<>();
        }
        return lastApplyResults;
    }

    public void setLastApplyResults(Map<String, Object> lastApplyResults) {
        this.lastApplyResults = lastApplyResults == null ? new HashMap<>() : new HashMap<>(lastApplyResults);
    }

    @Override
    public int getCurrentVersion() {
        return 2;
    }
}
