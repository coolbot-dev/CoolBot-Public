package dev.coolbot.bot.db.objects;

import net.dv8tion.jda.api.entities.Member;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class VCTimelineChannel extends DBObject {
    private String name;
    private String guildID;
    private Map<String, List<VCTimelineEvent>> events;
    private String lastEventTime;
    boolean deleted;

    public VCTimelineChannel(String snowflakeId, String name, String guildId){
        super(snowflakeId);
        this.events = new HashMap<>();
        this.name = name;
        this.guildID = guildId;
        this.lastEventTime = ZonedDateTime.now().toString();
        deleted = false;
    }

    public String getGuildID() {
        return guildID;
    }

    public String getLastEventTime() {
        return lastEventTime;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public VCTimelineChannel addEvent(String type, Member member, ZonedDateTime time){
        if(member.getUser().isBot())return this;
        String id = member.getId();
        if(!events.containsKey(id)){
            events.put(id, new ArrayList<>());
        }
        List<VCTimelineEvent> eventsList = events.get(id);

        eventsList.add(new VCTimelineEvent(type, member.getEffectiveName(), member.getEffectiveAvatarUrl(), time.toString()));
        events.put(id, eventsList);
        lastEventTime = time.toString();
        return this;
    }

    public VCTimelineChannel updateName(String newName){
        this.name = newName;
        return this;
    }

    public VCTimelineChannel purgeOldEvents(){
        for(String key : events.keySet()){
            List<VCTimelineEvent> newEventsList = new ArrayList<>();
            ZonedDateTime now = ZonedDateTime.now();
            LocalDateTime localDateTime = now.toLocalDateTime();
            for (VCTimelineEvent event : events.get(key)) {

                if(!ZonedDateTime.parse(event.timestamp).toLocalDateTime().isBefore(localDateTime.minusDays(7))){
                    newEventsList.add(event);
                }
            }
            events.put(key, newEventsList);
        }
        return this;
    }

    public VCTimelineChannel setDeleted(){
        this.deleted = true;
        return this;
    }

    public VCTimelineChannel nullEvents(){
        this.events = null;
        return this;
    }

    public Map<String, List<VCTimelineEvent>> getEvents() {
        return events;
    }

    public class VCTimelineEvent{
        private String type;
        private String username;
        private String avatar;
        private String timestamp;


        public VCTimelineEvent( String type, String username, String avatar, String timestamp){
            this.type = type;
            this.username = username;
            this.avatar = avatar;
            this.timestamp = timestamp;
        }

        public String getType() { return type; }
        public String getTimestamp() { return timestamp; }
        public String getUsername() { return username; }
        public String getAvatar() { return avatar; }
    }
}
