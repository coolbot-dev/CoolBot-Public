package dev.coolbot.bot.db.objects;

import org.jetbrains.annotations.NotNull;

import java.util.Date;
import java.util.Map;

public class SpotifySong implements Comparable<SpotifySong> {
    private String songName;
    private String albumName;
    private String artistName;
    private int timesPlayed;
    private long lastListened;

    public SpotifySong(String songString, int timesPlayed) {
        this.timesPlayed = timesPlayed;
        this.songName = songString.substring(0, songString.indexOf("` on `")).replaceAll("`", "");
        this.albumName = songString.substring(songString.indexOf("` on `") + 5, songString.indexOf("` by `")).replaceAll("`", "");
        this.artistName = songString.substring(songString.indexOf("` by `") + 5).replaceAll("`", "");
    }
    public SpotifySong(String songName, String albumName, String artistName, int timesPlayed) {
        this.timesPlayed = timesPlayed;
        this.songName = songName;
        this.albumName = albumName;
        this.artistName = artistName;
    }

    public SpotifySong() {

    }

    public static SpotifySong fromOld(String songString, int timesPlayed) {
        SpotifySong song = new SpotifySong();
        song.timesPlayed = timesPlayed;
        song.songName = songString.substring(0, songString.indexOf("` on `")).replaceAll("`", "");
        song.albumName = songString.substring(songString.indexOf("` on `") + 5, songString.indexOf("` by `")).replaceAll("`", "");
        song.artistName = songString.substring(songString.indexOf("` by `") + 5).replaceAll("`", "");
        return song;
    }

    public String toString() {
        return "`" + songName + "` on `" + albumName + "` by `" + artistName + "`";
    }

    public int getTimesPlayed() {
        return timesPlayed;
    }

    public SpotifySong setTimesPlayed(int timesPlayed) {
        this.timesPlayed = timesPlayed;
        return this;
    }

    public SpotifySong addTimePlayed() {
        timesPlayed++;
        lastListened = new Date().getTime();
        return this;
    }

    public Map.Entry<String, Integer> toOld() {
        return Map.entry("", timesPlayed);
    }


    @Override
    public int compareTo(@NotNull SpotifySong o) {
        return Integer.compare(timesPlayed, o.timesPlayed);
    }
}
