package dev.coolbot.bot.db.objects;

import java.time.Instant;
import java.util.UUID;

public class CBTimer {
    private String  start;
    private String  end;
    private String name;
    private String id;

    public CBTimer(String name){
        id = UUID.randomUUID().toString();
        start = Instant.now().toString();
        this.name = name;
    }

    public void setStart(Instant start) {
        this.start = start.toString();
    }

    public void setEnd(Instant end) {
        this.end = end.toString();
    }

    public void setName(String name) {
        this.name = name;
    }

    public Instant getStart() {
        return Instant.parse(start);
    }

    public Instant getEnd() {
        return Instant.parse(end);
    }

    public String getName() {
        return name;
    }

    public long getDeltaMS(){
        return getEnd().toEpochMilli() - getStart().toEpochMilli();
    }

    public String getId() {
        return id;
    }

    @Override
    public boolean equals(Object obj) {
        CBTimer timer = (CBTimer) obj;
        return this.getId().equals(timer.getId());
    }
}
