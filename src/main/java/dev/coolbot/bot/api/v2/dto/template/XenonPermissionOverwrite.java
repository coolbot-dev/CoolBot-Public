package dev.coolbot.bot.api.v2.dto.template;

/**
 * Xenon-compatible permission overwrite: id = template-local role or channel id, type 0 = role, 1 = member.
 */
public class XenonPermissionOverwrite {
    private int id;
    private int type; // 0 = role, 1 = member
    private long allow;
    private long deny;

    public XenonPermissionOverwrite() {}

    public XenonPermissionOverwrite(int id, int type, long allow, long deny) {
        this.id = id;
        this.type = type;
        this.allow = allow;
        this.deny = deny;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public int getType() { return type; }
    public void setType(int type) { this.type = type; }
    public long getAllow() { return allow; }
    public void setAllow(long allow) { this.allow = allow; }
    public long getDeny() { return deny; }
    public void setDeny(long deny) { this.deny = deny; }
}
