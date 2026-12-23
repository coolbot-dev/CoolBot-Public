package dev.coolbot.bot.api.v2.dto;

import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.VCTimelineChannel;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class RosterSummaryDTO {
    private String snowflakeID;
    private String name;
    private String description;
    private String mediaUrl;
    private long startTime;
    private String location;
    private int roleCount;
    private APIMember organizer;
    private int signedUpCount;
    private Integer attendedCount; // Only for archives
    private Long durationSeconds;  // Only for archives (computed from voiceTimelines)
    private boolean draft;
    private boolean template;
    private boolean archived;
    
    public RosterSummaryDTO(Roster roster) {
        this.snowflakeID = roster.getSnowflakeID();
        this.name = roster.getName();
        this.description = roster.getDescription();
        this.mediaUrl = roster.getMediaUrl();
        this.startTime = roster.getStartTime();
        this.location = roster.getRondevous();
        this.draft = roster.isDraft();
        this.template = roster.isTemplate();
        this.archived = roster.isArchived();
        
        // Calculate role count
        if (roster.getRoles() != null) {
            this.roleCount = roster.getRoles().size();
        } else {
            this.roleCount = 0;
        }
        
        // Set organizer - get owner from roster
        this.organizer = roster.getOwner();
        
        // Calculate signed up count (total members across all roles)
        this.signedUpCount = 0;
        if (roster.getRoles() != null) {
            for (Roster.RosterRole role : roster.getRoles().values()) {
                if (role.getMemberIDs() != null) {
                    this.signedUpCount += role.getMemberIDs().size();
                }
            }
        }
        
        // Calculate attended count (from voice timelines) - only for archives
        this.attendedCount = null;
        if (roster.getVoiceTimelines() != null && !roster.getVoiceTimelines().isEmpty()) {
            Set<String> users = new HashSet<>();
            for (VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
                Map<String, List<VCTimelineChannel.VCTimelineEvent>> events = timeline.getEvents();
                    users.addAll(events.keySet());
            }
            this.attendedCount = users.size();
        }
        
        // Calculate duration (from voice timelines) - only for archives
        this.durationSeconds = null;
        if (roster.getVoiceTimelines() != null && !roster.getVoiceTimelines().isEmpty()) {
            long min = Long.MAX_VALUE;
            long max = Long.MIN_VALUE;
            for (VCTimelineChannel timeline : roster.getVoiceTimelines().values()) {
                if (timeline.getEvents() == null) continue;
                for (List<VCTimelineChannel.VCTimelineEvent> events : timeline.getEvents().values()) {
                    if (events == null) continue;
                    for (VCTimelineChannel.VCTimelineEvent event : events) {
                        String ts = event.getTimestamp();
                        if (ts == null || ts.isBlank()) continue;
                        try {
                            long epochMs = ZonedDateTime.parse(ts).toInstant().toEpochMilli();
                            min = Math.min(min, epochMs);
                            max = Math.max(max, epochMs);
                        } catch (Exception e) {
                            // skip unparseable
                        }
                    }
                }
            }
            if (min != Long.MAX_VALUE && max != Long.MIN_VALUE) {
                this.durationSeconds = (max - min) / 1000;
            }
        }
    }
    
    // Getters
    public String getSnowflakeID() { return snowflakeID; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getMediaUrl() { return mediaUrl; }
    public long getStartTime() { return startTime; }
    public String getLocation() { return location; }
    public int getRoleCount() { return roleCount; }
    public APIMember getOrganizer() { return organizer; }
    public int getSignedUpCount() { return signedUpCount; }
    public Integer getAttendedCount() { return attendedCount; }
    public Long getDurationSeconds() { return durationSeconds; }
    public boolean isDraft() { return draft; }
    public boolean isTemplate() { return template; }
    public boolean isArchived() { return archived; }
}

