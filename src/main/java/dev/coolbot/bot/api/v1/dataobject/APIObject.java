package dev.coolbot.bot.api.v1.dataobject;

public class APIObject {
    boolean valid = true;
    int version = 1;
    private String object_id;
    private String object_name;
    private APIObjectType type;

    /**
     * Version 1 API Object
     *
     * @param object_id   The ID, typically discord snowflake
     * @param object_name The name of the object
     * @param type        the {@link APIObjectType} of the object
     */
    public APIObject(String object_id, String object_name, APIObjectType type) {
        this.object_id = object_id;
        this.object_name = object_name;
        this.type = type;
    }

    public APIObject() {
    }

    public APIObject(boolean valid) {
        this.object_id = "invalid";
        this.valid = valid;
    }

    /** Discord snowflake for this object (e.g. user id for members). */
    public String getObject_id() {
        return object_id;
    }
}
