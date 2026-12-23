package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * A single vote slot on the calendar: one scheduled run with its own vote close time.
 * Collection: roster_vote_slots.
 */
public class RosterVoteSlot extends DBObject {

    public static final String STATUS_OPEN = "open";
    public static final String STATUS_CLOSED = "closed";
    public static final String STATUS_POSTED = "posted";

    private String guildId;
    /** Discord user id of the member who created this vote slot (dashboard). Used as organizer when the winning roster is posted. */
    private String ownerUserId;
    /** When this roster run is scheduled (unix ms). */
    private Long scheduledAtMs;
    /** When voting ends for this slot (unix ms). Default 24h before scheduledAt. */
    private Long voteClosesAtMs;
    private List<String> templateIds = new ArrayList<>();
    private String status = STATUS_OPEN;
    /** After close: winning template id. */
    private String winnerTemplateId;
    /** After post: roster id that was created and posted. */
    private String postedRosterId;

    public RosterVoteSlot(String guildId) {
        super(java.util.UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.guildId = guildId;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getOwnerUserId() {
        return ownerUserId;
    }

    public void setOwnerUserId(String ownerUserId) {
        this.ownerUserId = ownerUserId;
    }

    public Long getScheduledAtMs() {
        return scheduledAtMs;
    }

    public void setScheduledAtMs(Long scheduledAtMs) {
        this.scheduledAtMs = scheduledAtMs;
    }

    public Long getVoteClosesAtMs() {
        return voteClosesAtMs;
    }

    public void setVoteClosesAtMs(Long voteClosesAtMs) {
        this.voteClosesAtMs = voteClosesAtMs;
    }

    public List<String> getTemplateIds() {
        return templateIds != null ? templateIds : new ArrayList<>();
    }

    public void setTemplateIds(List<String> templateIds) {
        this.templateIds = templateIds != null ? templateIds : new ArrayList<>();
    }

    public String getStatus() {
        return status != null ? status : STATUS_OPEN;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getWinnerTemplateId() {
        return winnerTemplateId;
    }

    public void setWinnerTemplateId(String winnerTemplateId) {
        this.winnerTemplateId = winnerTemplateId;
    }

    public String getPostedRosterId() {
        return postedRosterId;
    }

    public void setPostedRosterId(String postedRosterId) {
        this.postedRosterId = postedRosterId;
    }
}
