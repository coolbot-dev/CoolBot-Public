package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-guild public roster showcase config. Key: guildId (stored as snowflakeID).
 * Collection: roster_showcase_config.
 * Max 10 rosters; each can be from roster or roster_archive.
 */
public class RosterShowcaseConfig extends DBObject {

    private String guildId;
    private String pageTitle;
    private String pageDescription;
    private String logoUrl;
    private List<RosterShowcaseEntry> rosters = new ArrayList<>();

    public RosterShowcaseConfig(String guildId) {
        super(guildId);
        this.guildId = guildId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getPageTitle() {
        return pageTitle;
    }

    public void setPageTitle(String pageTitle) {
        this.pageTitle = pageTitle;
    }

    public String getPageDescription() {
        return pageDescription;
    }

    public void setPageDescription(String pageDescription) {
        this.pageDescription = pageDescription;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public void setLogoUrl(String logoUrl) {
        this.logoUrl = logoUrl;
    }

    public List<RosterShowcaseEntry> getRosters() {
        return rosters != null ? rosters : new ArrayList<>();
    }

    public void setRosters(List<RosterShowcaseEntry> rosters) {
        this.rosters = rosters != null ? rosters : new ArrayList<>();
    }

    /** Single roster entry in the showcase (max 10 total). */
    public static class RosterShowcaseEntry {
        private String rosterId;
        private Boolean showCount;
        private Boolean showDuration;
        private Boolean showDate;

        public RosterShowcaseEntry() {}

        public RosterShowcaseEntry(String rosterId, Boolean showCount, Boolean showDuration, Boolean showDate) {
            this.rosterId = rosterId;
            this.showCount = showCount != null ? showCount : false;
            this.showDuration = showDuration != null ? showDuration : false;
            this.showDate = showDate != null ? showDate : false;
        }

        public String getRosterId() {
            return rosterId;
        }

        public void setRosterId(String rosterId) {
            this.rosterId = rosterId;
        }

        public boolean isShowCount() {
            return showCount != null && showCount;
        }

        public void setShowCount(Boolean showCount) {
            this.showCount = showCount;
        }

        public boolean isShowDuration() {
            return showDuration != null && showDuration;
        }

        public void setShowDuration(Boolean showDuration) {
            this.showDuration = showDuration;
        }

        public boolean isShowDate() {
            return showDate != null && showDate;
        }

        public void setShowDate(Boolean showDate) {
            this.showDate = showDate;
        }
    }
}
