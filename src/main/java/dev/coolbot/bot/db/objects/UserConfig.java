package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.db.dbutils.DBUtils;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

public class UserConfig extends DBObject {

    Map<String, Boolean> switches;
    private boolean alerts;
    private boolean protect;
    private int messagesSent;
    private String dashId;
    private Set<String> fnWatchItems;
    private Set<String> wfWatchFissures;
    private Set<String> notifiedFissures;
    private boolean steelPathFissures;
    private String TOTPSecret;
    private String tempTOTPSalt;
    private long lastSongTime;
    private List<Todo> todos;
    private long muteFissuresUntil;
    private String lastSeen;
    private String spotifyAccessCode;
    private String spotifyRefreshCode;
    private String trackrToken;
    private String timezone;

    public UserConfig(String userID) {
        super(userID);
        this.alerts = true;
        this.protect = false;
        this.messagesSent = 0;
        this.TOTPSecret = "";
        this.tempTOTPSalt = "";
        this.lastSongTime = 0;
        this.todos = new ArrayList<>();
        this.fnWatchItems = new HashSet<>();
        this.wfWatchFissures = new HashSet<>();
        notifiedFissures = new HashSet<>();
        this.steelPathFissures = false;
        this.muteFissuresUntil = 0;
        this.switches = new HashMap<>();
        this.trackrToken = null;
    }

    public UserConfig setTrackrToken(String trackrToken) {
        this.trackrToken = trackrToken;
        return this;
    }

    public String getTrackrToken() {
        return trackrToken;
    }

    @Override
    public int getCurrentVersion() {
        return 2;
    }

    public String getUserID() {
        return snowflakeID;
    }

    public void setUserID(String userID) {
        this.snowflakeID = userID;
    }


    public boolean isAlerts() {
        return alerts;
    }

    public void setAlerts(boolean alerts) {
        this.alerts = alerts;
    }

    public boolean isProtect() {
        return protect;
    }


    public void addMessageSent() {
        this.messagesSent++;
    }


    public List<Todo> getTodos() {
        if (todos == null) {
            todos = new ArrayList<>();
        }
        return todos;
    }

    public Todo getTodo(String id) {
        if (todos == null) {
            todos = new ArrayList<>();
        }
        return todos.stream()
                .filter(t -> t.getId().equals(id))
                .findFirst()
                .orElse(null);
    }

    public boolean removeTodo(String id) {
        if (todos == null) {
            todos = new ArrayList<>();
            return false;
        }
        return todos.removeIf(t -> t.getId().equals(id));
    }

    public UserConfig addTodo(Todo todo) {
        if (todos == null) {
            todos = new ArrayList<>();
        }
        todos.add(todo);
        return this;
    }

    public UserConfig addTodo(String content) {
        return addTodo(new Todo(content));
    }

    public UserConfig addTodo(String content, String messageLink) {
        return addTodo(new Todo(content, messageLink));
    }

    public UserConfig toggleTodo(String id) {
        if (todos == null) {
            todos = new ArrayList<>();
        }
        Todo todo = getTodo(id);
        if (todo != null) {
            todo.setCompleted(!todo.isCompleted());
        }
        return this;
    }

    public String getTOTPSecret() {
        return TOTPSecret;
    }

    public void setTOTPSecret(String newSecret) {
        this.TOTPSecret = newSecret;
    }

    public String getTempTOTPSalt() {
        return tempTOTPSalt;
    }

    public void setTempTOTPSalt(String tempTOTPSalt) {
        this.tempTOTPSalt = tempTOTPSalt;
    }

    public long getLastSongTime() {
        return lastSongTime;
    }

    public void setLastSongTime(long lastSongTime) {
        this.lastSongTime = lastSongTime;
    }

    public String[] get24Todos() {
        List<String> names = new ArrayList<>();
        if (todos == null) {
            todos = new ArrayList<>();
        }
        int i = 0;
        for (Todo todo : todos) {
            i++;
            names.add(todo.getContent());
            if (i > 24) {
                break;
            }
        }
        if (names.isEmpty()) {
            names.add("None found!");
        }
        return names.toArray(new String[0]);
    }

    public String getDashId() {
        return dashId;
    }

    public UserConfig setDashId(String dashId) {
        this.dashId = dashId;
        return this;
    }

    public Set<String> getFnWatchItems() {
        if (fnWatchItems == null) {
            fnWatchItems = new HashSet<>();
            updateSelf(false);
        }
        return fnWatchItems;
    }


    public UserConfig addFnWatchItem(String fnWatchItem) {
        if (fnWatchItems == null) {
            fnWatchItems = new HashSet<>();
        }
        fnWatchItems.add(fnWatchItem);
        return this;
    }

    public UserConfig removeFnWatchItem(String fnWatchItem) {
        if (fnWatchItems == null) {
            fnWatchItems = new HashSet<>();
        }
        fnWatchItems.remove(fnWatchItem);
        return this;
    }

    public UserConfig addWfWatchFissure(String wfWatchItem) {
        if (wfWatchFissures == null) {
            wfWatchFissures = new HashSet<>();
        }
        wfWatchFissures.add(wfWatchItem);
        return this;
    }

    public UserConfig removeWfWatchFissure(String wfWatchItem) {
        if (wfWatchFissures == null) {
            wfWatchFissures = new HashSet<>();
        }
        wfWatchFissures.remove(wfWatchItem);
        return this;
    }

    public boolean isSteelPathFissures() {
        return steelPathFissures;
    }

    public UserConfig setSteelPathFissures(boolean steelPathFissures) {
        this.steelPathFissures = steelPathFissures;
        return this;
    }

    public boolean isWarframeAlerts() {
        return !getWfWatchFissures().isEmpty();
    }

    public Set<String> getWfWatchFissures() {
        if (wfWatchFissures == null) {
            wfWatchFissures = new HashSet<>();
        }
        return wfWatchFissures;
    }

    public Set<String> getNotifiedFissures() {
        if (notifiedFissures == null) {
            notifiedFissures = new HashSet<>();
        }
        return notifiedFissures;
    }

    public long getMuteFissuresUntil() {
        return muteFissuresUntil;
    }

    public UserConfig setMuteFissuresUntil(long muteFissuresUntil) {
        this.muteFissuresUntil = muteFissuresUntil;
        return this;
    }

    public UserConfig setSwitch(String key, boolean enabled) {
        if (switches == null) {
            switches = new HashMap<>();
        }
        switches.put(key, enabled);
        return this;
    }

    public boolean isSwitch(String key) {
        if (switches == null) {
            return false;
        }
        if (switches.get(key) == null) {
            return false;
        }
        return switches.get(key);
    }

    public ZonedDateTime getLastSeen() {
        if(lastSeen == null){
            return ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneId.of("UTC"));
        }
        return ZonedDateTime.parse(lastSeen);
    }

    public UserConfig setLastSeen(ZonedDateTime zdt) {
        this.lastSeen = zdt.toString();
        return this;
    }

    public UserStorage getStorage() {
        return DBUtils.findStorageById(getSnowflakeID());
    }

    public Optional<String> getSpotifyAccessCode() {
        return Optional.ofNullable(spotifyAccessCode);
    }

    public UserConfig setSpotifyAccessCode(String spotifyAccessCode) {
        this.spotifyAccessCode = spotifyAccessCode;
        return this;
    }

    public Optional<String> getSpotifyRefreshCode() {
        return Optional.ofNullable(spotifyRefreshCode);
    }

    public UserConfig setSpotifyRefreshCode(String spotifyRefreshCode) {
        this.spotifyRefreshCode = spotifyRefreshCode;
        return this;
    }

    /** User's timezone (IANA id, e.g. America/New_York). Used by AI to show times in user's local time. */
    public String getTimezone() {
        return timezone;
    }

    public UserConfig setTimezone(String timezone) {
        this.timezone = (timezone != null && !timezone.isBlank()) ? timezone.trim() : null;
        return this;
    }
}
