package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

public class UserSpotify extends DBObject {
    private SpotifySong lastSong;
    private long lastSongTime;
    private final List<SpotifySong> songs = new ArrayList<>();
    public UserSpotify(String snowflakeID) {
        super(snowflakeID);
    }

}
