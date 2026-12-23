package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.FeatureAuthUtils;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.managers.guild.guildsync.GuildSyncConfig;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.VCManagerRouteSupport;

import java.util.*;

public class GuildConfig extends DBObject {
    private transient org.bson.Document persistedSnapshot;

    public org.bson.Document persistedSnapshot() { return persistedSnapshot; }
    public void capturePersistedSnapshot(org.bson.Document document) {
        persistedSnapshot = org.bson.Document.parse(document.toJson());
    }

    public GuildSyncConfig syncConfig;
    public Map<String, String> autoNick;
    public Map<String, Tag> tagMap;
    public int count;
    public Set<GuildFeature> features;
    private String ownerID;
    private String prefix;
    private Set<String> authTokens;
    private Map<String, Map<String, Object>> storage;
    private List<VCManagerRouteSupport.Route> vcManagerRoutes;
    /** Text channel for bot system messages (federation events, relay failures). Resolved at runtime when unset; see {@link dev.coolbot.bot.services.BotNotificationsChannelResolver}. */
    private String botNotificationsChannelId;

    public GuildConfig(String guildID) {
        super(guildID);
        this.prefix = Bot.config != null ? Bot.config.getPrefix() : "!";
        this.syncConfig = new GuildSyncConfig();
        this.autoNick = new HashMap<>();
        this.tagMap = new HashMap<>();
        this.count = 0;
        this.features = new HashSet<>();
        this.authTokens = new HashSet<>();
        this.storage = new HashMap<>();
        this.vcManagerRoutes = new ArrayList<>();
    }

    public String getVCCategoryID() {
        return getVCManagerRoutes().stream()
            .map(VCManagerRouteSupport.Route::categoryId)
            .findFirst()
            .orElse(getFeature(GuildFeatureType.VCMAN).getOption("category").getValue());
    }

    public String getVCChannelID() {
        return getVCManagerRoutes().stream()
            .map(VCManagerRouteSupport.Route::joinChannelId)
            .findFirst()
            .orElse(getFeature(GuildFeatureType.VCMAN).getOption("voice_channel").getValue());
    }

    public boolean isVcMan() {
        return getFeature(GuildFeatureType.VCMAN).enabled;
    }

    public List<VCManagerRouteSupport.Route> getVCManagerRoutes() {
        return VCManagerRouteSupport.getRoutes(this);
    }

    public List<VCManagerRouteSupport.Route> getStoredVCManagerRoutes() {
        if (vcManagerRoutes == null) {
            vcManagerRoutes = new ArrayList<>();
        }
        return vcManagerRoutes;
    }

    public GuildConfig setVCManagerRoutes(List<VCManagerRouteSupport.Route> vcManagerRoutes) {
        this.vcManagerRoutes = vcManagerRoutes == null ? new ArrayList<>() : new ArrayList<>(vcManagerRoutes);
        return this;
    }

    public String getBotNotificationsChannelId() {
        return botNotificationsChannelId;
    }

    public void setBotNotificationsChannelId(String botNotificationsChannelId) {
        this.botNotificationsChannelId = botNotificationsChannelId;
    }


    public String getStarboardChannelID() {
        return getFeature(GuildFeatureType.STARBOARD).getOption("channel").getValue();
    }


    public boolean isStarboard() {
        return getFeature(GuildFeatureType.STARBOARD).enabled;
    }

    public String getSpotifyChannelID() {
        return getFeature(GuildFeatureType.SPOTIFY).getOption("channel").getValue();
    }

    public boolean isSpotify() {
        return getFeature(GuildFeatureType.SPOTIFY).enabled;
    }

    public boolean isTrollCommands() {
        return getFeature(GuildFeatureType.TROLLCOMMANDS).enabled;
    }

    public boolean isLog() {
        return getFeature(GuildFeatureType.LOG).enabled;
    }

    public boolean isErrorOnlyLog() {
        return getFeature(GuildFeatureType.LOG).enabled && Boolean.parseBoolean(getFeature(GuildFeatureType.LOG).getOption("errors_only").getValue());
    }

    public String getLogChannel() {
        return getFeature(GuildFeatureType.LOG).getOption("channel").getValue();
    }

    public String getGuildID() {
        return snowflakeID;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public boolean isWarframe() {
        return true;
    }


    public int getVolume() {
        return getFeature(GuildFeatureType.AUDIO).getOption("volume").getValueAsInt();
    }

    public GuildConfig setVolume(int volume) {
        GuildFeature feature = getFeature(GuildFeatureType.AUDIO);
        FeatureOption volumeOpt = feature.getOption("volume");
        volumeOpt.setValue(String.valueOf(volume));
        feature.setOption(volumeOpt);
        updateFeature(feature);
        return this;
    }

    public String getOwnerID() {
        return ownerID;
    }

    public GuildConfig setOwnerID(String ownerID) {
        this.ownerID = ownerID;
        return this;
    }

    public Set<AuthToken> getAuthTokens() {
        if (authTokens == null) {
            authTokens = new HashSet<>();
            updateSelf();
        }
        Set<AuthToken> authSet = new HashSet<>();
        authTokens.forEach(id -> authSet.add(FeatureAuthUtils.findFeatureAuth(id)));
        return authSet;
    }

    public Optional<AuthToken> getAuthTokenByID(String id2) {
        if (authTokens == null) {
            authTokens = new HashSet<>();
            updateSelf();
        }

        Optional<String> idOptional = authTokens.stream().filter(id -> id.equals(id2)).findFirst();
        if (idOptional.isPresent()) {
            return Optional.of(FeatureAuthUtils.findFeatureAuth(idOptional.get()));
        } else {
            return Optional.empty();
        }
    }

    public boolean removeAuthTokenByID(String id2) {
        if (authTokens == null) {
            authTokens = new HashSet<>();
            updateSelf();
        }
        return authTokens.removeIf(id -> id.equals(id2)) || authTokens.removeIf(id -> GeneralUtils.censorString(id).equals(id2));
    }

    public AuthToken getTokenWithType(AuthTokenGrant type) {
        if (authTokens == null) {
            return AuthToken.invalid();
        } else {
            for (String tokenID : authTokens) {
                AuthToken token = FeatureAuthUtils.findFeatureAuth(tokenID);
                if (token.hasType(type) && token.canUse()) {
                    return token;
                }
            }
        }
        return AuthToken.invalid();
    }

    public boolean addAuthToken(AuthToken token) {
        if (authTokens == null) {
            authTokens = new HashSet<>();
        }
        if (token.isValid()) {
            authTokens.add(token.getId());
            updateSelf();
            return true;
        }
        return false;
    }

    public String getAutoJoinRoleID() {
        return getFeature(GuildFeatureType.AUTOROLE).getOption("role").getValue();
    }

    public String[] get24Tags() {
        List<String> names = new ArrayList<>();
        int i = 0;
        for (String name : tagMap.keySet()) {
            i++;
            names.add(name);
            if (i > 24) {
                break;
            }
        }
        return names.toArray(new String[0]);
    }

    public void updateFeature(GuildFeature feature) {
        updateFeature(feature, true);
    }

    public void updateFeature(GuildFeature feature, boolean update) {
        if (this.features == null) {
            this.features = new HashSet<>();
        }
        this.features.removeIf(existing -> existing != feature && existing.getType() == feature.getType());
        this.features.add(feature);
        if (update) {
            updateSelf();
        }
    }

    public GuildFeature getFeature(GuildFeatureType type) {
        if (features == null) {
            features = new HashSet<>();
        }
        Optional<GuildFeature> first = features.stream().filter(feature -> {
            if (feature.getType() != null) {
                return feature.getType().equals(type);
            } else {
                return false;
            }
        }).findFirst();
        if (first.isEmpty()) {
            Set<FeatureOption> defaults = new HashSet<>();
            type.options().forEach(option -> defaults.add(option.copy()));
            GuildFeature added=new GuildFeature(type.name().toLowerCase(), defaults);
            updateFeature(added);
            return getFeature(type);

        } else {
            return first.get();
        }

    }

    public GuildFeature getFeature(String type) {
        return getFeature(GuildFeatureType.valueOf(type));
    }

    /**
     * Set a guild silo (HashMap)
     * <strong>DOES NOT UPDATE, call updateSelf() or update some other way!</strong>
     *
     * @param key   The key in the top level guild storage
     * @param value The silo (HashMap) to store in the toplevel storage
     * @return The updated guild config
     */
    public GuildConfig setStorage(String key, Map<String, Object> value) {
        if (storage == null) {
            storage = new HashMap<>();
        }
        storage.put(key, value);
        return this;
    }

    public GuildConfig setTagMap(Map<String, Tag> tagMap) {
        this.tagMap = tagMap;
        return this;
    }

    public Map<String, Tag> getTagMap() {
        if(tagMap == null){
            return new HashMap<>();
        }
        return tagMap;
    }

    /**
     * Retrieve the silo (HashMap) stored in the guild's toplevel storage
     *
     * @param key The key in the toplevel guild storage map
     * @return The 'silo' at the specified key
     */
    public Map<String, Object> getStorage(String key) {
        if (storage == null) {
            storage = new HashMap<>();
        }
        storage.computeIfAbsent(key, k -> new HashMap<>());
        return storage.get(key);
    }

    /**
     * Store a value in a guild silo (HashMap)
     * <strong>DOES NOT UPDATE, call updateSelf() or update some other way!</strong>
     *
     * @param key       The key in the toplevel guild storage map
     * @param storedKey The key in the silo (HashMap) stored within the top level map
     * @param value     The value to put in the map
     * @return The updated guild config
     */
    public GuildConfig putStorageItem(String key, String storedKey, Object value) {
        if (storage == null) {
            storage = new HashMap<>();
        }
        Map<String, Object> storedMap = storage.get(key);
        if (storedMap == null) {
            storedMap = new HashMap<>();
        }
        storedMap.put(storedKey, value);
        storage.put(key, storedMap);
        return this;
    }

    public Object getStorageItem(String key, String storedKey) {
        if (storage == null) {
            storage = new HashMap<>();
        }
        Map<String, Object> storedMap = storage.get(key);
        if (storedMap == null) {
            storedMap = new HashMap<>();
        }
        return storedMap.get(storedKey);

    }

    public void setFeatures(Set<GuildFeature> features) {
        this.features = features;
    }

    public GuildConfig initFeatures() {
        Set<GuildFeature> feat = new HashSet<>();
        for (GuildFeatureType type : GuildFeatureType.values()) {
            GuildFeature feature = getFeature(type);
            if(type.options() == null){
                continue;
            }
            for(FeatureOption opt : type.options()){
                if(feature.getOption(opt.getName()).getName().equals("Unknown")){
                    feature.setOption(opt.copy());
                }
            }
            feat.add(feature);
        }
        features = feat;
        return this;
    }

    public Set<GuildFeature> getFeatures() {
        return features;
    }

    @Override
    public String toString() {
        return "GuildConfig{" +
                "syncConfig=" + syncConfig +
                ", autoNick=" + autoNick +
                ", tagMap=" + tagMap +
                ", count=" + count +
                ", features=" + features +
                ", ownerID='" + ownerID + '\'' +
                ", prefix='" + prefix + '\'' +
                ", authTokens=" + authTokens +
                ", storage=" + storage +
                '}';
    }
}

