package dev.coolbot.bot;

import dev.coolbot.bot.utils.ConfigUtils;
import dev.coolbot.bot.utils.HashingUtil;
import dev.coolbot.bot.utils.LogLevel;

import java.util.*;

public class BotConfig {

    public boolean isPublicOnInternet;
    public String apiURL;
    public boolean connect;
    public String issuesURL;
    private String dashboardURL;
    private String botDisplayName;
    /** Optional public label suffix, e.g. {@code OSS} → shown as {@code (OSS)} after version strings. */
    private String versionDisplaySuffix;
    private String token;
    private String directory;
    private String prefix;
    private String ownerID;
    private String databaseURL;
    private String databaseName;
    private String openRouterAPIKey;
    private String dalleAPIKey;
    private Boolean aiFeaturesEnabled;
    private boolean isOAI;
    private String cdnURL;
    private S3Config S3Config;
    private boolean doMFA;
    private String APIBearerToken;
    private String JWTSecret;
    private LogLevel logLevel;
    private boolean ansiLogFile;
    private String FNAPIKey;
    private boolean fnCommands;
    private String dashMongoURI;
    private String urbanAPIKey;
    private Set<BotVar> vars;
    private String spotifyClientSecret;
    private String spotifyClientId;
    private String finnhubAPIKey;
    private String wheelofnamesAPIKey;
    private String braveSearchAPIKey;
    private List<String> additionalTokens;
    private String rsiExtensionId;
    private List<String> websocketAllowedOrigins;
    private long voteGreenCheckEmojiId;
    private long voteRedCrossEmojiId;
    private String aiMentionExampleUserId;

    public void restoreDefaultConfig() {
        this.token = "TOKEN_HERE";
        this.directory = System.getProperty("user.home") + Bot.fileSep + "Documents" + Bot.fileSep + "CoolBot2";
        this.prefix = "!";
        this.ownerID = "OWNERID_HERE";
        this.databaseURL = "mongodb://localhost:27017";
        this.databaseName = "Production";
        this.openRouterAPIKey = "OPENROUTER_API_KEY";
        this.dalleAPIKey = "OPENAI_API_KEY";
        this.aiFeaturesEnabled = true;
        this.isOAI = false;
        this.isPublicOnInternet = false;
        this.cdnURL = "https://cdn.coolbot.dev/coolbot/assets/";
        this.apiURL = "https://api.coolbot.dev";
        this.APIBearerToken = HashingUtil.getNextSalt(48);
        this.JWTSecret = HashingUtil.getNextSalt(48);
        this.S3Config = new S3Config("KEY", "SECRET");
        this.doMFA = false;
        this.connect = false;
        this.issuesURL = "https://github.com/coolbot-dev/CoolBot-Public/issues";
        this.dashboardURL = "https://coolbot.dev";
        this.botDisplayName = "CoolBot";
        this.versionDisplaySuffix = "OSS";
        this.logLevel = LogLevel.INFO;
        this.ansiLogFile = false;
        this.FNAPIKey = "FNAPI_KEY_HERE";
        this.fnCommands = false;
        this.dashMongoURI = "MONGODB_DASHBOARD_DB_URI_HERE";
        this.urbanAPIKey = "URBAND_API_KEY_HERE";
        this.vars = new HashSet<>();
        this.spotifyClientSecret = "SPOTIFY_CLIENT_SECRET_HERE";
        this.spotifyClientId = "SPOTIFY_CLIENT_ID_HERE";
        this.finnhubAPIKey = "FINNHUB_API_KEY_HERE";
        this.wheelofnamesAPIKey = "WHEELOFNAMES_API_KEY_HERE";
        this.braveSearchAPIKey = "";
        this.additionalTokens = new ArrayList<>();
        this.rsiExtensionId = "emjkmeknelneooaicpnmajjjmdlkpbbf";
        this.websocketAllowedOrigins = new ArrayList<>(List.of(
            this.dashboardURL,
            "http://localhost:5173"
        ));
        this.voteGreenCheckEmojiId = 1152737397130408046L;
        this.voteRedCrossEmojiId = 1152737381359812618L;
        this.aiMentionExampleUserId = "541292016651468861";
    }

    public String getRsiExtensionId() {
        return rsiExtensionId;
    }

    public void setRsiExtensionId(String rsiExtensionId) {
        this.rsiExtensionId = rsiExtensionId;
    }

    public String getDashboardURL() {
        if (dashboardURL == null || dashboardURL.isBlank()) {
            return "https://coolbot.dev";
        }
        return dashboardURL.replaceAll("/+$", "");
    }

    public void setDashboardURL(String dashboardURL) {
        this.dashboardURL = dashboardURL;
    }

    public String getBotDisplayName() {
        if (botDisplayName == null || botDisplayName.isBlank()) {
            return "CoolBot";
        }
        return botDisplayName;
    }

    public void setBotDisplayName(String botDisplayName) {
        this.botDisplayName = botDisplayName;
    }

    /** Raw suffix from config. Defaults to {@code OSS}; set to empty string to disable. */
    public String getVersionDisplaySuffix() {
        if (versionDisplaySuffix == null) {
            return "OSS";
        }
        return versionDisplaySuffix.trim();
    }

    public void setVersionDisplaySuffix(String versionDisplaySuffix) {
        this.versionDisplaySuffix = versionDisplaySuffix;
    }

    public String getDashboardHost() {
        String url = getDashboardURL();
        try {
            return java.net.URI.create(url).getHost();
        } catch (Exception e) {
            return url.replaceFirst("^https?://", "").replaceAll("/.*$", "");
        }
    }

    public List<String> getWebsocketAllowedOrigins() {
        if (websocketAllowedOrigins == null || websocketAllowedOrigins.isEmpty()) {
            return List.of(getDashboardURL(), "http://localhost:5173");
        }
        return websocketAllowedOrigins;
    }

    public void setWebsocketAllowedOrigins(List<String> websocketAllowedOrigins) {
        if (websocketAllowedOrigins == null) {
            this.websocketAllowedOrigins = new ArrayList<>();
            return;
        }
        this.websocketAllowedOrigins = new ArrayList<>(websocketAllowedOrigins);
    }


    public String getDirectory() {
        return directory;
    }

    public void setDirectory(String directory) {
        this.directory = directory;
    }

    public String getPrefix() {
        return prefix;
    }

    public void setPrefix(String prefix) {
        this.prefix = prefix;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getDatabaseURL() {
        return databaseURL;
    }

    public void setDatabaseURL(String databaseURL) {
        this.databaseURL = databaseURL;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    public void setDatabaseName(String databaseName) {
        this.databaseName = databaseName;
    }

    public String getOwnerID() {
        return ownerID;
    }

    public void setOwnerID(String id) {
        this.ownerID = id;
    }

    public String getOpenRouterAPIKey() {
        return openRouterAPIKey;
    }

    public void setOpenRouterAPIKey(String openRouterAPIKey) {
        this.openRouterAPIKey = openRouterAPIKey;
    }

    public String getDalleAPIKey() {
        return dalleAPIKey;
    }

    public void setDalleAPIKey(String dalleAPIKey) {
        this.dalleAPIKey = dalleAPIKey;
    }

    public boolean isAiFeaturesEnabled() {
        return aiFeaturesEnabled == null || aiFeaturesEnabled;
    }

    public void setAiFeaturesEnabled(Boolean aiFeaturesEnabled) {
        this.aiFeaturesEnabled = aiFeaturesEnabled;
    }

    public String getCdnURL() {
        return cdnURL;
    }

    public void setCdnURL(String cdnURL) {
        this.cdnURL = cdnURL;
    }

    public boolean isOAI() {
        return isOAI;
    }

    public void setOAI(boolean OAI) {
        isOAI = OAI;
    }

    public S3Config getS3Config() {
        return S3Config;
    }

    public void setS3Config(dev.coolbot.bot.S3Config s3Config) {
        S3Config = s3Config;
    }

    public boolean isDoMFA() {
        return doMFA;
    }

    public void setDoMFA(boolean doMFA) {
        this.doMFA = doMFA;
    }

    public String getAPIBearer() {
        return APIBearerToken;
    }

    public void setAPIBearer(String APIBearerToken) {
        this.APIBearerToken = APIBearerToken;
    }

    public String getJWTSecret() {
        return JWTSecret;
    }

    public void setJWTSecret(String JWTSecret) {
        this.JWTSecret = JWTSecret;
    }

    public LogLevel getLogLevel() {
        return logLevel;
    }

    public void setLogLevel(LogLevel logLevel) {
        this.logLevel = logLevel;
    }

    public boolean isAnsiLogFile() {
        return ansiLogFile;
    }

    public void setAnsiLogFile(boolean ansiLogFile) {
        this.ansiLogFile = ansiLogFile;
    }

    public String getFNAPIKey() {
        return FNAPIKey;
    }

    public void setFNAPIKey(String FNAPIKey) {
        this.FNAPIKey = FNAPIKey;
    }

    public boolean isFnCommands() {
        return fnCommands;
    }

    public void setFnCommands(boolean fnCommands) {
        this.fnCommands = fnCommands;
    }

    public String getDashMongoURI() {
        return dashMongoURI;
    }

    public void setDashMongoURI(String dashMongoURI) {
        this.dashMongoURI = dashMongoURI;
    }

    public String getUrbanAPIKey() {
        return urbanAPIKey;
    }

    public void setUrbanAPIKey(String urbanAPIKey) {
        this.urbanAPIKey = urbanAPIKey;
    }

    public BotVar getVar(BotVar.VarType type){
        if(vars == null){
            vars = new HashSet<>();
        }
        Optional<BotVar> first = vars.stream().filter(var -> var.type.equals(type)).findFirst();
        if(first.isPresent()){
            return first.get();
        }

        BotVar var = new BotVar(type, type.getDefaultValue().toString());
        var.setValue(type.getDefaultValue().toString());
        vars.add(var);
        ConfigUtils.saveConfig();
        return var;
    }

    public void setVar(BotVar var){
        if(vars == null){
            vars = new HashSet<>();
        }
        vars.removeIf(varr -> varr.getType().equals(var.getType()));
        vars.add(var);
        ConfigUtils.saveConfig();
    }

    public List<String> getAdditionalTokens(){
        if(additionalTokens == null){
            return List.of();
        }
        return additionalTokens;
    }

    public void setAdditionalTokens(List<String> additionalTokens) {
        if(additionalTokens == null){
            additionalTokens = new ArrayList<>();
        }
        this.additionalTokens = additionalTokens;
        ConfigUtils.saveConfig();
    }

    public String getSpotifyClientSecret() {
        return spotifyClientSecret;
    }

    public void setSpotifyClientSecret(String spotifyClientSecret) {
        this.spotifyClientSecret = spotifyClientSecret;
    }

    public String getSpotifyClientId() {
        return spotifyClientId;
    }

    public void setSpotifyClientId(String spotifyClientId) {
        this.spotifyClientId = spotifyClientId;
    }

    public String getFinnhubAPIKey() {
        return finnhubAPIKey;
    }

    public void setFinnhubAPIKey(String finnhubAPIKey) {
        this.finnhubAPIKey = finnhubAPIKey;
    }

    public String getWheelofnamesAPIKey() {
        return wheelofnamesAPIKey;
    }

    public void setWheelofnamesAPIKey(String wheelofnamesAPIKey) {
        this.wheelofnamesAPIKey = wheelofnamesAPIKey;
    }

    public String getBraveSearchAPIKey() {
        return braveSearchAPIKey != null ? braveSearchAPIKey : "";
    }

    public void setBraveSearchAPIKey(String braveSearchAPIKey) {
        this.braveSearchAPIKey = braveSearchAPIKey;
    }

    public long getVoteGreenCheckEmojiId() {
        return voteGreenCheckEmojiId;
    }

    public void setVoteGreenCheckEmojiId(long voteGreenCheckEmojiId) {
        this.voteGreenCheckEmojiId = voteGreenCheckEmojiId;
    }

    public long getVoteRedCrossEmojiId() {
        return voteRedCrossEmojiId;
    }

    public void setVoteRedCrossEmojiId(long voteRedCrossEmojiId) {
        this.voteRedCrossEmojiId = voteRedCrossEmojiId;
    }

    public String getAiMentionExampleUserId() {
        if (aiMentionExampleUserId == null || aiMentionExampleUserId.isBlank()) {
            return ownerID != null && !ownerID.isBlank() ? ownerID : "USER_ID_HERE";
        }
        return aiMentionExampleUserId;
    }

    public void setAiMentionExampleUserId(String aiMentionExampleUserId) {
        this.aiMentionExampleUserId = aiMentionExampleUserId;
    }
}
