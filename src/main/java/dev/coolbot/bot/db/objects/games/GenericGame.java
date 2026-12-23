package dev.coolbot.bot.db.objects.games;

import java.util.Date;

import static dev.coolbot.bot.db.dbutils.DBUtils.updateGameObjInDB;

public class GenericGame {
    public String gameID;
    public GameType type;
    public String ownerID;
    public String guildID;
    public String channelID;
    public GameState state;
    public long lastTurn;
    public long createTime;
    public long startTime;
    public long lastUpdated; // Timestamp of last interaction/update


    public GenericGame(String gameID, GameType type, String ownerID, String guildID, String channelID) {
        this.gameID = gameID;
        this.type = type;
        this.ownerID = ownerID;
        this.guildID = guildID;
        this.channelID = channelID;
        long now = new Date().getTime();
        this.createTime = now;
        this.lastUpdated = now;
        this.state = GameState.WAITING;
    }
    
    /**
     * Update the lastUpdated timestamp to current time.
     * Should be called whenever the game is interacted with.
     */
    public void updateLastInteraction() {
        this.lastUpdated = new Date().getTime();
    }

    public void updateSelf(boolean log) {
        updateGameObjInDB(this, log);
    }

    public void updateSelf() {
        updateSelf(true);
    }
}
