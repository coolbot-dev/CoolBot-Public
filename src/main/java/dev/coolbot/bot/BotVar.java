package dev.coolbot.bot;

public class BotVar{
    VarType type;
    String value;

    public BotVar(VarType type, String value) {
        this.type = type;
        this.value = value;
    }

    public VarType getType() {
        return type;
    }

    public Object getValue() {
        return value;
    }


    public int asInt(){
        return Integer.parseInt(value.toString());
    }

    public String asString(){
        return value.toString();
    }

    public void setValue(String value) {
        this.value = value;
    }


    public enum VarType {
        AI_CHAT_TIMEOUT(240),
        AI_CHAT_RETENTION(30),
        AI_CHAT_MODEL("gpt-4-turbo"),
        AI_CHAT3_5_RETENTION(60),
        AI_CHAT3_5_MODEL("gpt-3.5-turbo"),
        AI_ANSWER_TIMEOUT(120),
        AI_ANSWER_RETENTION(8),
        AI_ANSWER_MODEL("gpt-4-turbo"),
        AI_CODE_TIMEOUT(300),
        AI_CODE_RETENTION(30),
        AI_CODE_MODEL("gpt-4-turbo"),
        SC_HANGAR_OPEN_TIME("2025-06-19T14:22:19.041-04:00"),
        SC_HANGAR_AVAILABLE(false),
        /** Per-cycle drift (ms) added to the 185 minute design cycle. Default 699 reproduces the legacy hardcoded durations. */
        SC_HANGAR_CYCLE_DRIFT_MS(699),
        /** Hourly (jittered) sync of open time / drift / patch info from exec.xyxyll.com. */
        SC_HANGAR_AUTO_SYNC(true),
        /** Human readable "Updated ... for Star Citizen Patch ..." line scraped from the exec hangar site. */
        SC_HANGAR_PATCH_INFO(""),
        /** ISO-8601 instant of the last successful sync with the exec hangar site (empty = never). */
        SC_HANGAR_LAST_SYNC("");

        final Object defaultValue;

        VarType(Object defaultValue){
            this.defaultValue = defaultValue;
        }

        public Object getDefaultValue() {
            return defaultValue;
        }
    }
}
