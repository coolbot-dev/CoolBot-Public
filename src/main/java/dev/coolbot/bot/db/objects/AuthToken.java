package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;

import java.util.Date;
import java.util.HashSet;
import java.util.Set;

public class AuthToken {

    boolean enabled;
    /**
     * The ID, a BASE64 string
     */
    private final String id;
    private final Set<AuthTokenGrant> authorizedTypes;
    private int uses;
    private int maxUses;
    private long lastUsed;


    /**
     * Create a new FeatureAuth
     *
     * @param id
     */
    public AuthToken(String id) {
        this.id = id;
        this.authorizedTypes = new HashSet<>();
        uses = 0;
        maxUses = -1;
        lastUsed = 0L;
        enabled = true;
    }

    public static AuthToken invalid() {
        return new AuthToken("invalid");
    }

    public Set<AuthTokenGrant> getAuthorizedTypes() {
        return authorizedTypes;
    }

    public boolean hasType(AuthTokenGrant type) {
        return authorizedTypes.stream().anyMatch(setType -> setType.equals(type));
    }

    public boolean addType(AuthTokenGrant type) {
        if (authorizedTypes.stream().anyMatch(setType -> setType.equals(type))) {
            return false;
        } else {
            authorizedTypes.add(type);
            FeatureAuthUtils.updateFeatureAuth(this);
            return true;
        }
    }

    public boolean removeType(AuthTokenGrant type) {
        boolean remove = authorizedTypes.remove(type);
        if (remove) {
            FeatureAuthUtils.updateFeatureAuth(this);
        }
        return remove;
    }

    public int getMaxUses() {
        return maxUses;
    }

    public AuthToken setMaxUses(int maxUses) {
        this.maxUses = maxUses;
        FeatureAuthUtils.updateFeatureAuth(this);
        return this;
    }

    public String getId() {
        return id;
    }

    public boolean canUse() {
        return isValid() && (uses < maxUses || maxUses == -1) && enabled;
    }

    public int getUses() {
        return uses;
    }

    public long getLastUsed() {
        return lastUsed;
    }

    public void use() {
        uses++;
        lastUsed = new Date().getTime();
        if (isValid()) {
            if(id != "1"){
                FeatureAuthUtils.updateFeatureAuth(this);
            }

        }

    }

    public boolean isValid() {
        return !id.equals("invalid");
    }

    public int getUsesLeft() {
        if (maxUses == -1) {
            return -1;
        } else {
            return maxUses - uses;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }


}
