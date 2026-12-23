package dev.coolbot.bot.api.v2.dto.template;

import java.util.ArrayList;
import java.util.List;

/**
 * Xenon-compatible guild template payload (inner "data" shape).
 * Guild-level settings + roles + channels with template-local ids.
 */
public class XenonTemplateData {
    private String name;
    private String description;
    private String region;
    private int verification_level;
    private int default_message_notifications;
    private int explicit_content_filter;
    private String preferred_locale;
    private int afk_channel_id;
    private int afk_timeout;
    private int system_channel_id;
    private int system_channel_flags;
    private List<XenonRole> roles;
    private List<XenonChannel> channels;

    public XenonTemplateData() {
        this.description = "";
        this.region = "us-east";
        this.roles = new ArrayList<>();
        this.channels = new ArrayList<>();
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description != null ? description : ""; }
    public String getRegion() { return region; }
    public void setRegion(String region) { this.region = region != null ? region : "us-east"; }
    public int getVerification_level() { return verification_level; }
    public void setVerification_level(int verification_level) { this.verification_level = verification_level; }
    public int getDefault_message_notifications() { return default_message_notifications; }
    public void setDefault_message_notifications(int default_message_notifications) { this.default_message_notifications = default_message_notifications; }
    public int getExplicit_content_filter() { return explicit_content_filter; }
    public void setExplicit_content_filter(int explicit_content_filter) { this.explicit_content_filter = explicit_content_filter; }
    public String getPreferred_locale() { return preferred_locale; }
    public void setPreferred_locale(String preferred_locale) { this.preferred_locale = preferred_locale != null ? preferred_locale : "en-US"; }
    public int getAfk_channel_id() { return afk_channel_id; }
    public void setAfk_channel_id(int afk_channel_id) { this.afk_channel_id = afk_channel_id; }
    public int getAfk_timeout() { return afk_timeout; }
    public void setAfk_timeout(int afk_timeout) { this.afk_timeout = afk_timeout; }
    public int getSystem_channel_id() { return system_channel_id; }
    public void setSystem_channel_id(int system_channel_id) { this.system_channel_id = system_channel_id; }
    public int getSystem_channel_flags() { return system_channel_flags; }
    public void setSystem_channel_flags(int system_channel_flags) { this.system_channel_flags = system_channel_flags; }
    public List<XenonRole> getRoles() { return roles; }
    public void setRoles(List<XenonRole> roles) { this.roles = roles != null ? roles : new ArrayList<>(); }
    public List<XenonChannel> getChannels() { return channels; }
    public void setChannels(List<XenonChannel> channels) { this.channels = channels != null ? channels : new ArrayList<>(); }
}
