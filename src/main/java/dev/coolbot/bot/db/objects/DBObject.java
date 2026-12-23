package dev.coolbot.bot.db.objects;

import static dev.coolbot.bot.db.dbutils.DBUtils.updateObjInDB;
import static dev.coolbot.bot.utils.GsonUtils.getGson;

/**
 * Represents a generic database object.
 */
public class DBObject {
    public String snowflakeID;
    public int version;
    boolean readOnly = false;
    private transient long lastUpdated; // transient to avoid GSON conflicts with subclasses

    public DBObject(String snowflakeID) {
        this.snowflakeID = snowflakeID;
        version = 2;
    }

    public void setLastUpdated(long lastUpdated) {
        this.lastUpdated = lastUpdated;
    }

    public long getLastUpdated() {
        return lastUpdated;
    }

    public String getSnowflakeID() {
        return snowflakeID;
    }

    public DBObject setSnowflakeID(String snowflakeID) {
        this.snowflakeID = snowflakeID;
        return this;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    /**
     * Updates the current database object in the database.
     * If the object is read-only, it prints a warning message.
     *
     * @param log Determines whether to log the update action or not.
     */
    public void updateSelf(boolean log) {
        if (readOnly) {
            System.out.println("An attempt was made to update a read-only database object!");
        } else {
            updateObjInDB(this, log);
        }
    }

    public DBObject updateSelf() {
        updateSelf(true);
        return this;
    }

    /**
     * Converts the object to JSON string representation using Gson library.
     *
     * @return the JSON string representation of the object
     */
    public String toJson() {
        return getGson().toJson(this);
    }

    /**
     * Converts the object to JSON string representation using Gson library.
     *
     * @return the JSON string representation of the object
     */
    public String toString() {
        return getGson().toJson(this);
    }

    public int getCurrentVersion() {
        return version;
    }
}
