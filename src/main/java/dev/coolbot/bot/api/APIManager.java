package dev.coolbot.bot.api;

import com.google.gson.Gson;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.owner.BotUpdateCommand;
import dev.coolbot.bot.api.v1.API_V1;
import dev.coolbot.bot.api.v1.middleware.BotProtectionMiddleware;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.TrackrKill;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.TrackrPublish;
import dev.coolbot.bot.utils.VersionUtils;
import dev.samstevens.totp.code.HashingAlgorithm;
import dev.samstevens.totp.exceptions.QrGenerationException;
import dev.samstevens.totp.qr.QrData;
import dev.samstevens.totp.qr.QrGenerator;
import dev.samstevens.totp.qr.ZxingPngQrGenerator;
import static dev.samstevens.totp.util.Utils.getDataUriForImage;
import se.michaelthelin.spotify.model_objects.credentials.AuthorizationCodeCredentials;
import se.michaelthelin.spotify.requests.authorization.authorization_code.AuthorizationCodeRequest;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import spark.Spark;
import spark.Service;
import static spark.Spark.get;
import static spark.Spark.post;
import spark.embeddedserver.EmbeddedServers;
import spark.embeddedserver.jetty.EmbeddedJettyFactory;

import java.util.*;
import java.util.stream.Collectors;

public class APIManager {

    private static final Gson gson = GsonUtils.getGson();
    /** CoolBot RSI Scraper extension ID – default for CORS when config.rsiExtensionId is not set. */
    private static final String DEFAULT_RSI_EXTENSION_ID = "emjkmeknelneooaicpnmajjjmdlkpbbf";
    private static final String GZIP_SERVER_IDENTIFIER = "coolbot-gzip-jetty";
    private static volatile boolean compressionConfigured = false;

    private static String extensionOriginForCors(spark.Request request) {
        String extId = Bot.config != null ? Bot.config.getRsiExtensionId() : null;
        if (extId != null && !extId.isBlank()) {
            return "chrome-extension://" + extId.trim();
        }
        String origin = request.headers("Origin");
        if (origin != null && origin.startsWith("chrome-extension://")) {
            return origin;
        }
        return "chrome-extension://" + DEFAULT_RSI_EXTENSION_ID;
    }

    private static Set<String> websocketAllowedOrigins() {
        List<String> configured = Bot.config != null ? Bot.config.getWebsocketAllowedOrigins() : null;
        if (configured == null || configured.isEmpty()) {
            configured = Bot.config != null
                    ? Bot.config.getWebsocketAllowedOrigins()
                    : List.of("https://coolbot.dev", "http://localhost:5173");
        }
        return configured.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(origin -> !origin.isBlank())
                .collect(Collectors.toSet());
    }

    private static boolean isWebSocketUpgradeRequest(spark.Request request) {
        if (request == null) {
            return false;
        }
        String upgrade = request.headers("Upgrade");
        String connection = request.headers("Connection");
        return upgrade != null
                && "websocket".equalsIgnoreCase(upgrade)
                && connection != null
                && connection.toLowerCase(Locale.ROOT).contains("upgrade");
    }

    private static boolean isAllowedWebSocketOrigin(String originHeader) {
        if (originHeader == null || originHeader.isBlank()) {
            return false;
        }
        String normalized = originHeader.trim();
        return websocketAllowedOrigins().contains(normalized);
    }

    String styleAndHeader = "<style>" +
            "@import url('https://fonts.googleapis.com/css2?family=Poppins:wght@300;400;500;600;800&family=VT323&display=swap');\n" +
            ":root { --primary: #1aac83; --error: #e7195a; }" +
            "body { background: #353535; color: #D2D7DF; margin: 0px; font-family: \"Poppins\";}" +
            "header { background: #FECC4E; color: #353535; }" +
            "header .container { max-width: 1920px; margin: 10px auto; padding: 10px 20px; display: flex; align-items: normal; justify-content: left; color: #D2D7DF; }" +
            "header a { color: #353535; text-decoration: none; }" +
            ".pages{ max-width: 1400px; padding: 20px; margin: 0 auto; }" +
            "h1 { margin-left: 10px; }" +
            "p { margin-left:10px; }" +
            "img { margin-left:10px; }" +
            "</style>" +
            "<header><div classname=\"container\"><h1>" + Bot.config.apiURL.replace("https://", "") + "</h1></div></header>";

    /**
     * The APIManager class handles the API endpoints and requests for the application.
     * It provides methods to manage the API and handle specific API calls.
     */
    public APIManager() {
        Log.format(LogLevel.INFO, "API Manager Startup complete! Available at %s", Bot.config.apiURL);
        // Optional bind address (-Dcoolbot.api.bind=127.0.0.1 or COOLBOT_API_BIND). Unset keeps Spark's default
        // (all interfaces) so existing deployments behave as before; set it when running behind a proxy/tunnel.
        String apiBind = System.getProperty("coolbot.api.bind", System.getenv("COOLBOT_API_BIND"));
        if (apiBind != null && !apiBind.isBlank()) {
            Spark.ipAddress(apiBind.trim());
            Log.info("API bound to " + apiBind.trim());
        }
        configureResponseCompression();
        ApiErrorHandlers.registerGlobal();

        Log.info("WebSocket allowed origins: " + websocketAllowedOrigins());

        Spark.webSocket("/ws/dashboard", dev.coolbot.bot.api.realtime.DashboardWebSocket.class);
        
        // Configure Spark thread names - try immediately and also schedule delayed attempts
        configureSparkThreadNames();

        // Handle CORS preflight for extension upload before any other filter (so preflight always gets 204 + CORS)
        Spark.before((request, response) -> {
            String path = request.pathInfo();
            if (path != null && path.equals("/api/v1/guilds/rsi-compare/upload-html-from-extension")) {
                String allowOrigin = extensionOriginForCors(request);
                if (allowOrigin != null) {
                    response.header("Access-Control-Allow-Origin", allowOrigin);
                }
                response.header("Access-Control-Allow-Methods", "POST, OPTIONS");
                response.header("Access-Control-Allow-Headers", "Content-Type, X-RSI-Upload-Token");
                response.header("Access-Control-Max-Age", "86400");
                if ("OPTIONS".equalsIgnoreCase(request.requestMethod())) {
                    response.status(204);
                    Spark.halt(204);
                }
            }
        });

        Spark.before("/ws/dashboard", (request, response) -> {
            boolean isUpgrade = isWebSocketUpgradeRequest(request);
            String origin = request.headers("Origin");

            if (!isUpgrade) {
                return;
            }

            if (!isAllowedWebSocketOrigin(origin)) {
                Log.format(LogLevel.FATAL, "[WS] FORBIDDEN_ORIGIN: WebSocket rejected from %s | Origin: %s | Allowed: %s",
                    request.ip(), origin, websocketAllowedOrigins());
                response.status(403);
                response.type("application/json");
                Spark.halt(403, "{\"error\":\"FORBIDDEN_ORIGIN\",\"message\":\"WebSocket origin not allowed\"}");
            }
        });
        
        // Initialize global bot protection middleware for all routes
        final BotProtectionMiddleware botProtection = new BotProtectionMiddleware();
        Spark.before((request, response) -> {
            Object result = botProtection.handle(request, response);
            if (result != null) {
                Spark.halt(response.status(), result.toString());
            }
        });
        
        // Fail fast with 503 on API routes while MongoDB is down. /health is gated too (before the v1
        // auth middleware, which needs the DB) so probes get an immediate, explicit DATABASE_UNAVAILABLE.
        Spark.before((request, response) -> {
            String path = request.pathInfo();
            if (dev.coolbot.bot.utils.DbHealth.isHealthy() || path == null || !path.startsWith("/api/")
                    || "OPTIONS".equalsIgnoreCase(request.requestMethod())
                    || path.endsWith("/status")) {
                return;
            }
            response.status(503);
            response.type("application/json");
            Spark.halt(503, dev.coolbot.bot.utils.DbHealth.apiErrorJson());
        });

        // Schedule periodic cleanup of bot protection data
        Bot.scheduler.scheduleAtFixedRate(() -> {
            try {
                BotProtectionMiddleware.cleanup();
            } catch (Exception e) {
                Log.error("Failed to cleanup bot protection: " + e.getMessage());
            }
        }, 10, 10, java.util.concurrent.TimeUnit.MINUTES);
        
        // Periodically rename any qtp threads (catches new threads that get created)
        Bot.scheduler.scheduleAtFixedRate(() -> {
            renameExistingQtpThreads();
        }, 5, 5, java.util.concurrent.TimeUnit.SECONDS);

        // Lightweight health endpoint outside /api/v1 middleware chain.
        // Intentionally minimal and local-only so probes cannot trigger rate limits or external API calls.
        get("/api/health", (req, res) -> {
            res.type("application/json");
            long now = System.currentTimeMillis();
            Map<String, Object> health = new LinkedHashMap<>();
            boolean dbHealthy = dev.coolbot.bot.utils.DbHealth.isHealthy();
            health.put("status", dbHealthy ? "healthy" : "degraded");
            health.put("database", dbHealthy ? "healthy" : "unavailable");
            health.put("timestamp", now);
            VersionUtils.putVersionFields(health);
            health.put("uptime_ms", Bot.startTime > 0 ? (now - Bot.startTime) : 0);
            return gson.toJson(health);
        });

        API_V1 apiV1 = new API_V1();
        dev.coolbot.bot.api.v2.API_V2 apiV2 = new dev.coolbot.bot.api.v2.API_V2();
        dev.coolbot.bot.api.v3.API_V3 apiV3 = new dev.coolbot.bot.api.v3.API_V3();
        get("/spotify_redirect", (req, res) -> {
            String reqCode = req.queryParams("code");
            AuthorizationCodeRequest authorizationCodeRequest = Bot.spotifyApi.authorizationCode(reqCode)
                    .build();
            final AuthorizationCodeCredentials credentials = authorizationCodeRequest.execute();

            return styleAndHeader + String.format("<p>Enter the following command to the bot to finish linking<br>/spotify link access:%s refresh:%s", credentials.getAccessToken(), credentials.getRefreshToken());
        });

        post("/register-kill", (req, res) -> {
            try{
                String auth = req.headers("Authorization");
                UserConfig userConfig = UsersUtils.findUserByTrackr(auth.split(" ")[1]);
                if(userConfig == null){
                    res.status(401);
                    return res;
                }
                TrackrKill kill = gson.fromJson(req.body(), TrackrKill.class);

                kill.setUserID(userConfig.getSnowflakeID());
                kill.setSnowflakeID(kill.getHash());

                Optional<TrackrKill> trackrKillByID = DBUtils.findTrackrKillByID(kill.getSnowflakeID());
                if(trackrKillByID.isPresent()){
                    return 200;
                }
                kill.updateSelf();
                TrackrPublish trackrPublish = new TrackrPublish(kill);
                new Thread(trackrPublish).start();
                res.status(200);
                return res;
            } catch (Exception e){
                Log.logStackTrace(e);
                res.status(500);
                return res;
            }

        });     

        // GitHub Actions webhook: POST (no body required). Lists S3 builds/ for CoolBot2-2.x.x.jar,
        // compares latest to current version; if newer, DMs the bot owner with a "Do update" button.
        post("/webhooks/update-check", (req, res) -> {
            res.type("application/json");
            try {
                String latestFromS3 = dev.coolbot.bot.utils.UpdateUtils.getLatestVersionFromS3();
                if (latestFromS3 == null) {
                    res.status(200);
                    return "{\"ok\": true, \"notified\": false, \"reason\": \"s3_unavailable_or_no_builds\"}";
                }
                final String versionForNotify = latestFromS3;
                String currentRaw = VersionUtils.getCoreVersion();
                if (currentRaw.isEmpty()) {
                    res.status(200);
                    return "{\"ok\": true, \"notified\": false, \"reason\": \"unknown_current\"}";
                }
                String[] newParts = versionForNotify.split("\\.");
                String[] currentParts = currentRaw.split("\\.");
                int cmp = BotUpdateCommand.compareVersions(newParts, currentParts);
                if (cmp <= 0) {
                    res.status(200);
                    return "{\"ok\": true, \"notified\": false, \"reason\": \"already_current\", \"current\": \"" + currentRaw + "\", \"latest_on_s3\": \"" + versionForNotify + "\"}";
                }
                String ownerId = Bot.config.getOwnerID();
                if (ownerId == null || ownerId.isEmpty()) {
                    res.status(200);
                    return "{\"ok\": true, \"notified\": false, \"reason\": \"no_owner_configured\"}";
                }
                String customId = "owner_update_confirm_" + versionForNotify;
                Bot.jda.retrieveUserById(ownerId).queue(owner -> {
                    if (owner == null) {
                        Log.error("Update webhook: owner " + ownerId + " not found; cannot send DM.");
                        return;
                    }
                    String msg = "**CoolBot update available**\n\nNew version: **" + versionForNotify + "** (current: " + currentRaw + ").\nClick below to update.";
                    owner.openPrivateChannel().queue(channel ->
                        channel.sendMessage(msg).setComponents(ActionRow.of(Button.primary(customId, "Do update"))).queue(
                            success -> Log.format(LogLevel.API, "Sent update-notify DM to owner for version %s", versionForNotify),
                            failure -> Log.error("Failed to send update DM to owner: " + failure.getMessage())
                        ), failure -> Log.error("Could not open DM channel for owner: " + failure.getMessage()));
                }, failure -> Log.error("Update webhook: failed to retrieve owner: " + failure.getMessage()));
                res.status(200);
                return "{\"ok\": true, \"notified\": true, \"version\": \"" + versionForNotify + "\"}";
            } catch (Exception e) {
                Log.logStackTrace(e);
                res.status(500);
                return "{\"ok\": false, \"error\": \"Internal error\"}";
            }
        });

        get("/users/totp/:userId/:hash", (req, res) -> {
            UserConfig userConfig = UsersUtils.findUserByID(req.params(":userId"));
            if (userConfig.getTempTOTPSalt().equals(req.params(":hash"))) {

                QrData data = new QrData.Builder()
                        .label(userConfig.getUserID())
                        .secret(userConfig.getTOTPSecret())
                        .issuer(Bot.config != null ? Bot.config.getBotDisplayName() : "CoolBot")
                        .algorithm(HashingAlgorithm.SHA1)
                        .digits(6)
                        .period(30)
                        .build();

                QrGenerator gen = new ZxingPngQrGenerator();
                byte[] imageData;
                try {
                    imageData = gen.generate(data);
                } catch (QrGenerationException e) {
                    res.status(500);
                    return res;
                }
                String mimeType = gen.getImageMimeType();
                String dataUri = getDataUriForImage(imageData, mimeType);


                String TOTPQrAndString = "<img src=\"" + dataUri + "\"/>" +
                        "<br>" +
                        "<p>   Your TOTP string is: " + userConfig.getTOTPSecret() + "</p>";

                return styleAndHeader + TOTPQrAndString;


            } else {
                return styleAndHeader + "<p>Invalid URL!</p>";
            }

        });
        }

    private static synchronized void configureResponseCompression() {
        if (compressionConfigured) {
            return;
        }

        EmbeddedServers.add(
                GZIP_SERVER_IDENTIFIER,
                new EmbeddedJettyFactory(new CompressedJettyServerFactory())
        );
        try {
            java.lang.reflect.Method getInstanceMethod = Spark.class.getDeclaredMethod("getInstance");
            getInstanceMethod.setAccessible(true);
            Service sparkService = (Service) getInstanceMethod.invoke(null);
            sparkService.embeddedServerIdentifier(GZIP_SERVER_IDENTIFIER);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to configure Spark compression", e);
        }
        compressionConfigured = true;
    }

    /**
     * Configures Spark's embedded Jetty server thread names.
     * This replaces the default "qtp########-##" naming with "CB-API-Thread-N".
     * Since SparkJava doesn't expose the thread pool configuration directly,
     * we rename existing threads that match the qtp pattern.
     */
    private void configureSparkThreadNames() {
        // Rename threads after a short delay to ensure Spark has initialized
        Bot.scheduler.schedule(() -> {
            renameExistingQtpThreads();
        }, 500, java.util.concurrent.TimeUnit.MILLISECONDS);
    }
    
    private static int nextThreadNumber = 1;
    
    /**
     * Renames existing threads that match the qtp pattern to use the new naming scheme.
     */
    private void renameExistingQtpThreads() {
        try {
            Thread[] allThreads = getAllThreads();
            
            int renamedCount = 0;
            for (Thread thread : allThreads) {
                String threadName = thread.getName();
                // Match qtp pattern: qtp followed by numbers, dash, numbers (e.g., qtp12345678-23)
                if (threadName != null && threadName.matches("qtp\\d+-\\d+")) {
                    try {
                        // Extract the number after the dash to preserve thread ordering
                        String numberPart = threadName.substring(threadName.lastIndexOf('-') + 1);
                        thread.setName("CB-API-Thread-" + numberPart);
                        renamedCount++;
                    } catch (Exception e) {
                        // If extraction fails, use sequential numbering
                        try {
                            thread.setName("CB-API-Thread-" + nextThreadNumber++);
                            renamedCount++;
                        } catch (Exception e2) {
                            // Ignore rename failures
                        }
                    }
                }
            }
            
            if (renamedCount > 0) {
                Log.info("Renamed " + renamedCount + " Spark threads from qtp* to CB-API-Thread-*");
            }
        } catch (Exception e) {
            // Ignore errors in thread renaming
        }
    }
    
    /**
     * Gets all threads in the current thread group.
     */
    private Thread[] getAllThreads() {
        ThreadGroup rootGroup = Thread.currentThread().getThreadGroup();
        while (rootGroup.getParent() != null) {
            rootGroup = rootGroup.getParent();
        }
        Thread[] threads = new Thread[rootGroup.activeCount() * 2];
        int count = rootGroup.enumerate(threads, true);
        return java.util.Arrays.copyOf(threads, count);
    }

}
