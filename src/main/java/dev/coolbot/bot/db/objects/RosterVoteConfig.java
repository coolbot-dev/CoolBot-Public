package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-guild roster vote config. Key: guildId (stored as snowflakeID).
 * Collection: roster_vote_config.
 * Timeslots and template IDs define vote options (template × timeslot).
 */
public class RosterVoteConfig extends DBObject {

    private String guildId;
    private List<TimeslotEntry> timeslots = new ArrayList<>();
    private List<String> templateIds = new ArrayList<>();
    private Long voteEndTime; // unix ms, optional

    public RosterVoteConfig(String guildId) {
        super(guildId);
        this.guildId = guildId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public List<TimeslotEntry> getTimeslots() {
        return timeslots != null ? timeslots : new ArrayList<>();
    }

    public void setTimeslots(List<TimeslotEntry> timeslots) {
        this.timeslots = timeslots != null ? timeslots : new ArrayList<>();
    }

    public List<String> getTemplateIds() {
        return templateIds != null ? templateIds : new ArrayList<>();
    }

    public void setTemplateIds(List<String> templateIds) {
        this.templateIds = templateIds != null ? templateIds : new ArrayList<>();
    }

    public Long getVoteEndTime() {
        return voteEndTime;
    }

    public void setVoteEndTime(Long voteEndTime) {
        this.voteEndTime = voteEndTime;
    }

    /** Single timeslot option (e.g. "Saturday 8pm UTC"). */
    public static class TimeslotEntry {
        private String id;
        private String label;
        private Long startTime; // unix seconds, optional

        public TimeslotEntry() {}

        public TimeslotEntry(String id, String label, Long startTime) {
            this.id = id;
            this.label = label != null ? label : "";
            this.startTime = startTime;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label != null ? label : "";
        }

        public Long getStartTime() {
            return startTime;
        }

        public void setStartTime(Long startTime) {
            this.startTime = startTime;
        }
    }
}
