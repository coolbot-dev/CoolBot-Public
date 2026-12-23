package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.utils.spotify.CBTrack;

import java.util.*;

public class UserStorage extends DBObject {
    private Set<String> wfNotified;
    private Map<String, SpotifySong> songs;
    private Set<CBTrack> tracks;
    private Map<String, Integer> marketAlerts;
    private String lastSongString;
    private Set<CBTimer> timers;
    private long lastSongTime;
    private List<String> startedTickets = new ArrayList<>();
    private Map<Integer, Integer> compBoards;

    public UserStorage(String userID) {
        super(userID);
        wfNotified = new HashSet<>();
        songs = new HashMap<>();
        tracks = new HashSet<>();
        lastSongString = "";
        lastSongTime = 0L;
        timers = new HashSet<>();
        startedTickets = new ArrayList<>();
        compBoards = new HashMap<>();
    }


    public Set<String> getWfNotified() {
        return wfNotified;
    }

    public UserStorage addWfNotified(String id) {
        if (wfNotified == null) {
            wfNotified = new HashSet<>();
        }
        wfNotified.add(id);
        return this;
    }

    public Map<String, SpotifySong> getSongs() {
        return songs;
    }

    public UserStorage setSongs(Map<String, SpotifySong> songs) {
        this.songs = songs;
        return this;
    }

    public UserStorage addSong(String songString) {
        if (songs == null) {
            songs = new HashMap<>();
        }
        if (songs.get(songString) == null) {
            songs.put(songString, new SpotifySong(songString, 1));
        } else {
            songs.put(songString, songs.put(songString, new SpotifySong(songString, 1)));
        }
        return this;
    }

    public boolean wasNotified(String id) {
        if (wfNotified == null) {
            return false;
        }
        return wfNotified.contains(id);
    }

    public String getLastSongString() {
        return lastSongString;
    }

    public UserStorage setLastSongString(String lastSongString) {
        this.lastSongString = lastSongString;
        return this;
    }

    public long getLastSongTime() {
        return lastSongTime;
    }

    public UserStorage setLastSongTime(long lastSongTime) {
        this.lastSongTime = lastSongTime;
        return this;
    }

    public UserStorage addAlert(String urlName, int price) {
        if (marketAlerts == null) {
            marketAlerts = new HashMap<>();
        }
        marketAlerts.put(urlName, price);
        return this;
    }

    public int getAlert(String urlName) {
        if (marketAlerts == null) {
            marketAlerts = new HashMap<>();
        }
        if (marketAlerts.get(urlName) != null) {
            return marketAlerts.get(urlName);
        }
        return -1;
    }

    public Map<String, Integer> getAlerts() {
        if (marketAlerts == null) {
            marketAlerts = new HashMap<>();
        }
        return marketAlerts;
    }

    public UserStorage removeAlert(String urlName) {
        if (marketAlerts == null) {
            marketAlerts = new HashMap<>();
            return this;
        }
        if (marketAlerts.get(urlName) != null) {
            marketAlerts.remove(urlName);
        }
        return this;
    }

    public Set<CBTimer> getTimers() {
        if(timers == null){
            timers = new HashSet<>();
        }
        return timers;
    }

    public UserStorage setTimers(Set<CBTimer> timers) {
        this.timers = timers;
        return this;
    }

    public UserStorage addTimer(CBTimer timer){
        if(timers == null){
            timers = new HashSet<>();
        }


        timers.add(timer);
        return this;

    }
    public CBTimer getTimer(String nameORID){
        if(timers == null){
            return null;
        }
        for (CBTimer timer : timers) {
            if(timer.getName().equalsIgnoreCase(nameORID) || timer.getId().equalsIgnoreCase(nameORID)){
                return timer;
            }
        }
         return null;
    }

    public UserStorage setTimer(CBTimer timer){
        timers.removeIf(sTimer -> sTimer.getId().equalsIgnoreCase(timer.getId()));
        timers.add(timer);

        return this;

    }

    public Set<CBTrack> getTracks() {
        if(this.tracks == null){
            return new HashSet<>();
        }
        return tracks;
    }
    public UserStorage setTracks(Set<CBTrack> tracks){
        this.tracks = tracks;
        return this;
    }

    /** Composite key: one open waiting ticket per category per guild. Key format "guildId:categoryId". */
    public static String startedTicketKey(String guildId, String categoryId) {
        return guildId + ":" + categoryId;
    }

    public UserStorage addStartedTicket(String guildId, String categoryId) {
        if (startedTickets == null) {
            startedTickets = new ArrayList<>();
        }
        startedTickets.add(startedTicketKey(guildId, categoryId));
        return this;
    }

    public UserStorage removeStartedTicket(String guildId, String categoryId) {
        if (startedTickets == null) {
            startedTickets = new ArrayList<>();
        }
        startedTickets.remove(startedTicketKey(guildId, categoryId));
        return this;
    }

    public boolean hasStartedTicket(String guildId, String categoryId) {
        if (startedTickets == null) {
            startedTickets = new ArrayList<>();
        }
        return startedTickets.contains(startedTicketKey(guildId, categoryId));
    }

    public int getCompboard(int boardNum){
        if(compBoards == null){
            compBoards = new HashMap<>();
        }
        Integer count = compBoards.get(boardNum);
        if(count == null){
            count = 0;
        }

        return count;
    }

    public UserStorage incrementCompboard(int boardNum){
        if(compBoards == null){
            compBoards = new HashMap<>();
        }
        Integer count = compBoards.get(boardNum);
        if(count == null){
            count = 0;
        }

        compBoards.put(boardNum, count + 1);
        return this;
    }
    public UserStorage decrementCompboard(int boardNum){
        if(compBoards == null){
            compBoards = new HashMap<>();
        }
        Integer count = compBoards.get(boardNum);
        if(count == null){
            count = 0;
        }

        count = count - 1;
        if (count < 0){
            count = 0;
        }
        compBoards.put(boardNum, count);
        return this;
    }

    public UserStorage useCompboardSet(){
        if(compBoards == null){
            compBoards = new HashMap<>();
        }
        for(int i = 1; i < 8; i++){
            decrementCompboard(i);
        }
        return this;
    }

    public Map<Integer, Integer> getCompBoards() {
        if(compBoards == null){
            compBoards = new HashMap<>();
            for (int i = 1; i < 8; i++){
                compBoards.put(i, 0);
            }
        }

        return compBoards;
    }

    public UserStorage setCompBoards(Map<Integer, Integer> compBoards) {
        this.compBoards = compBoards;
        return this;
    }
}
