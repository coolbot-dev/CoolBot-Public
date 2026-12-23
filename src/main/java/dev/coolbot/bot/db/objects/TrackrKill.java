package dev.coolbot.bot.db.objects;


public class TrackrKill extends DBObject{
    private String victim_ship;
    private String victim;
    private String enlisted;
    private String rsi;
    private String weapon;
    private String method;
    private String gamemode;
    private String loadout_ship;
    private String game_version;
    private String trackr_version;
    private String location;
    private String time;
    private String hash;
    private String pfp_url;
    private String org_slug;
    private String org_name;
    private boolean posted;
    private String userID;
    private boolean attemptedSearch;


    public TrackrKill(String snowflakeID){
        super(snowflakeID);
        attemptedSearch = false;
    }


    public boolean isAttemptedSearch() {
        return attemptedSearch;
    }

    public TrackrKill setAttemptedSearch(boolean attemptedSearch) {
        this.attemptedSearch = attemptedSearch;
        return this;
    }

    public String getOrg_name() {
        return org_name;
    }

    public String getOrg_slug() {
        return org_slug;
    }

    public String getPfp_url() {
        return pfp_url;
    }

    public TrackrKill setUserID(String userID){
        this.userID = userID;
        return this;
    }

    public String getLocation() {
        return location;
    }

    public TrackrKill setSnowflakeID(String snowflakeID){
        this.snowflakeID = snowflakeID;
        return this;
    }

    public String getEnlisted() {
        return enlisted;
    }



    public String getVictim() {
        return victim;
    }

    public String getVictim_ship() {
        return victim_ship;
    }

    public String getUserID() {
        return userID;
    }

    public String getTime() {
        return time;
    }

    public String getMethod() {
        return method;
    }

    public String getLoadout_ship() {
        return loadout_ship;
    }

    public String getWeapon() {
        return weapon;
    }

    public String getHash(){
        return hash;
    }

    public String getGamemode() {
        return gamemode;
    }

    public String getGame_version() {
        return game_version;
    }

    public String getTrackr_version() {
        return trackr_version;
    }

    public boolean isPosted() {
        return posted;
    }

    public TrackrKill setPosted(boolean posted) {
        this.posted = posted;
        return this;
    }

    public TrackrKill setPfp_url(String pfp_url) {
        this.pfp_url = pfp_url;
        return this;
    }

    public TrackrKill setOrg_name(String org_name) {
        this.org_name = org_name;
        return this;
    }

    public TrackrKill setOrg_slug(String org_slug) {
        this.org_slug = org_slug;
        return this;
    }

    public TrackrKill setWeapon(String weapon) {
        this.weapon = weapon;
        return this;
    }

    public TrackrKill setVictim_ship(String victim_ship) {
        this.victim_ship = victim_ship;
        return this;
    }

    public TrackrKill setLoadout_ship(String loadout_ship) {
        this.loadout_ship = loadout_ship;
        return this;
    }

    @Override
    public String toString() {
        return "TrackrKill{" +
                "victim_ship='" + victim_ship + '\'' +
                ", victim='" + victim + '\'' +
                ", enlisted='" + enlisted + '\'' +
                ", rsi='" + rsi + '\'' +
                ", weapon='" + weapon + '\'' +
                ", method='" + method + '\'' +
                ", gamemode='" + gamemode + '\'' +
                ", loadout_ship='" + loadout_ship + '\'' +
                ", game_version='" + game_version + '\'' +
                ", trackr_version='" + trackr_version + '\'' +
                ", time='" + time + '\'' +
                ", hash='" + hash + '\'' +
                ", posted=" + posted +
                ", userID='" + userID + '\'' +
                '}';
    }
}
