package dev.coolbot.bot.services.rsi;

/**
 * RSI organization member as parsed from HTML.
 */
public class RsiMember {

    private String handle;
    private String rank;
    private String orgStatus; // main, affiliate
    private String visibility; // visible, hidden, redacted
    /**
     * True when the handle is a parser-generated placeholder (e.g. hidden/redacted entry without a handle in HTML).
     * Synthetic handles are kept for reporting, but should not be used for matching to Discord members.
     */
    private boolean syntheticHandle;
    /** RSI member/citizen id from data-member-id on li.member-item (used by setRank API). */
    private String memberId;

    /** No-arg constructor for Gson deserialization (e.g. stored roster in RsiCompareConfig). */
    public RsiMember() {}

    public RsiMember(String handle, String rank, String orgStatus, String visibility) {
        this(handle, rank, orgStatus, visibility, false, null);
    }

    public RsiMember(String handle, String rank, String orgStatus, String visibility, boolean syntheticHandle) {
        this(handle, rank, orgStatus, visibility, syntheticHandle, null);
    }

    public RsiMember(String handle, String rank, String orgStatus, String visibility, boolean syntheticHandle, String memberId) {
        this.handle = handle;
        this.rank = rank != null ? rank : "Member";
        this.orgStatus = orgStatus != null ? orgStatus : "affiliate";
        this.visibility = visibility != null ? visibility : "visible";
        this.syntheticHandle = syntheticHandle;
        this.memberId = memberId;
    }

    public String getHandle() { return handle; }
    public void setHandle(String handle) { this.handle = handle; }

    public String getRank() { return rank; }
    public void setRank(String rank) { this.rank = rank; }

    public String getOrgStatus() { return orgStatus; }
    public void setOrgStatus(String orgStatus) { this.orgStatus = orgStatus; }

    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }

    public boolean isSyntheticHandle() { return syntheticHandle; }
    public void setSyntheticHandle(boolean syntheticHandle) { this.syntheticHandle = syntheticHandle; }

    public String getMemberId() { return memberId; }
    public void setMemberId(String memberId) { this.memberId = memberId; }
}
