package dev.coolbot.bot.api.v2.dto.template;

import java.util.ArrayList;
import java.util.List;

/**
 * Xenon-compatible channel: id = template-local channel id, parent_id = template-local category id (0 = none).
 * type: 0 = GUILD_TEXT, 2 = VOICE, 4 = CATEGORY.
 */
public class XenonChannel {
    private int id;
    private int type;
    private String name;
    private int position;
    private String topic;
    private int bitrate;
    private int user_limit;
    private boolean nsfw;
    private int rate_limit_per_user;
    private int parent_id;
    private int default_auto_archive_duration;
    private List<XenonPermissionOverwrite> permission_overwrites;

    public XenonChannel() {
        this.topic = "";
        this.bitrate = 64000;
        this.user_limit = 0;
        this.permission_overwrites = new ArrayList<>();
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public int getType() { return type; }
    public void setType(int type) { this.type = type; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public String getTopic() { return topic != null ? topic : ""; }
    public void setTopic(String topic) { this.topic = topic; }
    public int getBitrate() { return bitrate; }
    public void setBitrate(int bitrate) { this.bitrate = bitrate; }
    public int getUser_limit() { return user_limit; }
    public void setUser_limit(int user_limit) { this.user_limit = user_limit; }
    public boolean isNsfw() { return nsfw; }
    public void setNsfw(boolean nsfw) { this.nsfw = nsfw; }
    public int getRate_limit_per_user() { return rate_limit_per_user; }
    public void setRate_limit_per_user(int rate_limit_per_user) { this.rate_limit_per_user = rate_limit_per_user; }
    public int getParent_id() { return parent_id; }
    public void setParent_id(int parent_id) { this.parent_id = parent_id; }
    public int getDefault_auto_archive_duration() { return default_auto_archive_duration; }
    public void setDefault_auto_archive_duration(int default_auto_archive_duration) { this.default_auto_archive_duration = default_auto_archive_duration; }
    public List<XenonPermissionOverwrite> getPermission_overwrites() { return permission_overwrites; }
    public void setPermission_overwrites(List<XenonPermissionOverwrite> permission_overwrites) { this.permission_overwrites = permission_overwrites != null ? permission_overwrites : new ArrayList<>(); }
}
