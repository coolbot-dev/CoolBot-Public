package dev.coolbot.bot.utils;

import com.mongodb.MongoException;
import com.mongodb.MongoTimeoutException;
import com.mongodb.event.ClusterDescriptionChangedEvent;
import com.mongodb.event.ClusterListener;

import dev.coolbot.bot.Bot;
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback;
import org.bson.Document;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks MongoDB availability from the driver's cluster events plus a periodic ping.
 * Handlers use {@link #isHealthy()} to fail fast with a friendly message instead of stalling on
 * driver timeouts, and the owner is DMed when the state flips to unhealthy (and when it recovers).
 */
public final class DbHealth implements ClusterListener {
    public static final DbHealth LISTENER = new DbHealth();

    private static final AtomicBoolean healthy = new AtomicBoolean(true);
    private static volatile long unhealthySince = 0L;

    private static final ExecutorService PROBE_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CB-DB-Probe");
        t.setDaemon(true);
        return t;
    });
    private static Future<Boolean> probeInFlight;

    private static volatile com.mongodb.client.MongoDatabase rawDatabase;
    private static volatile boolean seenWritable = false;

    private DbHealth() {
    }

    /**
     * Wraps the database so that, while it is flagged unhealthy, every operation fails immediately with a
     * MongoTimeoutException instead of blocking the caller (often the JDA gateway thread) for the driver's
     * server-selection timeout. The raw database is kept for the health probe.
     */
    public static com.mongodb.client.MongoDatabase guard(com.mongodb.client.MongoDatabase raw) {
        rawDatabase = raw;
        return (com.mongodb.client.MongoDatabase) java.lang.reflect.Proxy.newProxyInstance(
                com.mongodb.client.MongoDatabase.class.getClassLoader(),
                new Class<?>[]{com.mongodb.client.MongoDatabase.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    boolean metadataOnly = (name.startsWith("get") && !name.equals("getCollection")) || name.startsWith("with")
                            || name.equals("toString") || name.equals("hashCode") || name.equals("equals");
                    if (!metadataOnly && !healthy.get()) {
                        throw new MongoTimeoutException("Database unavailable (failing fast)");
                    }
                    try {
                        return method.invoke(raw, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    public static boolean isHealthy() {
        return healthy.get();
    }

    /** Message shown to users when the database cannot be reached. */
    public static String userMessage() {
        String owner = Bot.config != null ? Bot.config.getOwnerID() : null;
        String ping = owner != null && owner.matches("[0-9]+") ? "<@" + owner + ">" : "the bot owner";
        // 1% of the time, go full chatbot-meme panic
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (rng.nextInt(100) == 0) {
            if (rng.nextBoolean()) {
                String siren = "🚨🚨🚨";
                String megaphone = "📢📢📢";
                return siren + " ATTENTION USER " + siren + " THIS IS THE BOT SPEAKING " + megaphone
                        + " YOU HAVE ENTERED DISCONNECTED DATABASE AIRSPACE 📡❌📡❌"
                        + " TURN BACK IMMEDIATELY 🛑🛑🛑"
                        + " YOUR INTERACTION HAS NOT BEEN AUTHORIZED TO PROCEED 🫵🫵🫵"
                        + " CEASE ALL BUTTON PRESSING AND CONTACT " + ping + " IMMEDIATELY 📞📞📞"
                        + " I REPEAT " + megaphone + " CEASE ALL BUTTON PRESSING AND CONTACT " + ping
                        + " 😭🙏😭🙏"
                        + " YOU ARE CLICKING AT YOUR OWN DISAPPOINTMENT 💀💀💀 " + siren;
            }
            return "🚨🚨🚨 **EMERGENCY EMERGENCY** 🚨🚨🚨\n"
                    + "the database has been **FOUND DEAD** 💀 in the server room. "
                    + "this is NOT a drill. all hands on deck. someone please message " + ping + " IMMEDIATELY "
                    + "before the whole bot goes down with it 😭🙏";
        }
        return "The bot's database is currently unavailable, please message " + ping + ".";
    }

    /**
     * Called when {@code Bot.isReady} is false. Interactions are normally dropped then (the old process answers
     * during a zero-downtime update), but if the database is down and this is not a handoff we must still reply.
     */
    public static boolean shouldAnswerWhileNotReady() {
        boolean answer = !Bot.inUpdateScenario && !isHealthy();
        if (!answer && LogThrottle.shouldLog("ignoring-not-ready", 30_000)) {
            Log.warn("Ignoring interactions: Bot.isReady=false (inUpdateScenario=" + Bot.inUpdateScenario
                    + ", readyEventInitializationComplete=" + Bot.readyEventInitializationComplete + ")");
        }
        return answer;
    }

    /** JSON body for API responses while the database is down. */
    public static String apiErrorJson() {
        return dev.coolbot.bot.api.v1.ApiResponse.error("DATABASE_UNAVAILABLE",
                "The database is currently unavailable. Please contact the bot owner.");
    }

    /** True if the throwable (or a cause) is a MongoDB connectivity failure. */
    public static boolean isDbOutage(Throwable t) {
        for (int depth = 0; t != null && depth < 8; depth++, t = t.getCause()) {
            if (t instanceof MongoTimeoutException
                    || t instanceof com.mongodb.MongoSocketException
                    || t instanceof com.mongodb.MongoSocketReadTimeoutException
                    || t instanceof com.mongodb.MongoNotPrimaryException
                    || t instanceof com.mongodb.MongoNodeIsRecoveringException
                    || (t instanceof MongoException && t.getClass().getName().contains("MongoSocket"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * If the database is down, replies ephemerally with {@link #userMessage()} and returns true so the caller can stop.
     */
    public static boolean rejectIfUnhealthy(IReplyCallback event) {
        if (isHealthy()) {
            return false;
        }
        replyOutage(event);
        return true;
    }

    public static void replyOutage(IReplyCallback event) {
        try {
            if (!event.isAcknowledged()) {
                event.reply(userMessage()).setEphemeral(true)
                        .queue(ok -> {}, err -> Log.warn("Outage reply failed: " + err.getMessage()));
            } else {
                event.getHook().sendMessage(userMessage()).setEphemeral(true)
                        .queue(ok -> {}, err -> Log.warn("Outage reply failed: " + err.getMessage()));
            }
        } catch (Exception e) {
            Log.warn("Failed to send database outage reply: " + e.getMessage());
        }
    }

    @Override
    public void clusterDescriptionChanged(ClusterDescriptionChangedEvent event) {
        // Reads and writes both need a primary on this single-node replica set
        boolean writable = event.getNewDescription().hasWritableServer();
        if (writable) {
            seenWritable = true;
        } else if (!seenWritable) {
            // The driver's first description lists servers as unknown while it discovers the topology;
            // do not treat that as an outage (the periodic ping covers a database that is down at startup).
            return;
        }
        setHealthy(writable, event.getNewDescription().getShortDescription());
    }

    /** Flips the health state and notifies the owner on transitions. Safe to call from any thread. */
    public static void setHealthy(boolean nowHealthy, String detail) {
        boolean was = healthy.getAndSet(nowHealthy);
        if (was == nowHealthy) {
            return;
        }
        if (!nowHealthy) {
            unhealthySince = System.currentTimeMillis();
            Log.error("MongoDB is unhealthy: " + detail);
            if (LogThrottle.shouldLog("db-unhealthy-dm", 60_000)) {
                notifyOwner("🚨 **CoolBot database is unhealthy** (host `" + hostName() + "`). "
                        + "Commands and API calls are failing fast until it recovers.\n`" + detail + "`");
            }
        } else {
            long downSeconds = unhealthySince == 0 ? 0 : (System.currentTimeMillis() - unhealthySince) / 1000;
            Log.info("MongoDB recovered after " + downSeconds + "s");
            notifyOwner("✅ **CoolBot database recovered** after " + downSeconds + "s.");
        }
    }

    /** Call when a database operation threw; flips to unhealthy immediately if it was a connectivity failure. */
    public static void reportFailure(Throwable t) {
        if (isDbOutage(t)) {
            setHealthy(false, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /**
     * Pings MongoDB, waiting at most {@code timeoutMs}. A probe that is still hanging counts as a failure and is
     * reused rather than stacking up more pings.
     */
    public static boolean probe(long timeoutMs) {
        com.mongodb.client.MongoDatabase db = rawDatabase != null ? rawDatabase : Bot.database;
        if (db == null) {
            return true;
        }
        Future<Boolean> f;
        synchronized (PROBE_EXECUTOR) {
            if (probeInFlight == null || probeInFlight.isDone()) {
                probeInFlight = PROBE_EXECUTOR.submit(() -> {
                    db.runCommand(new Document("ping", 1));
                    return true;
                });
            }
            f = probeInFlight;
        }
        try {
            return f.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            return false;
        }
    }

    /** Starts the periodic ping that keeps the state accurate even when no driver event arrives. */
    public static void startProbe() {
        ScheduledExecutorService ses = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "CB-DB-Health");
            t.setDaemon(true);
            return t;
        });
        ses.scheduleWithFixedDelay(() -> {
            try {
                boolean ok = probe(2000);
                setHealthy(ok, ok ? "ping ok" : "ping failed or timed out");
            } catch (Exception e) {
                Log.warn("DB health probe error: " + e.getMessage());
            }
        }, 3, 3, TimeUnit.SECONDS);
    }

    /**
     * Safety net for an interaction whose handler is stuck on a database call: if it has not been acknowledged
     * shortly before Discord's 3s deadline and the database is unreachable, send the outage reply ourselves.
     */
    public static void watchInteraction(IReplyCallback event) {
        Bot.scheduler.schedule(() -> {
            try {
                if (event.isAcknowledged()) {
                    return;
                }
                if (!isHealthy() || !probe(400)) {
                    setHealthy(false, "interaction not acknowledged and database probe failed");
                    replyOutage(event);
                }
            } catch (Exception e) {
                Log.warn("DB interaction watchdog error: " + e.getMessage());
            }
        }, 2000, TimeUnit.MILLISECONDS);
    }

    private static String hostName() {
        try {
            return java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static void notifyOwner(String message) {
        // Never block the driver's event thread; JDA may not be up yet at startup
        DbExecutor.execute(() -> {
            try {
                String ownerId = Bot.config != null ? Bot.config.getOwnerID() : null;
                if (Bot.jda == null || ownerId == null || !ownerId.matches("[0-9]+")) {
                    Log.warn("Cannot DM owner about database state change (JDA or owner id unavailable)");
                    return;
                }
                Bot.jda.retrieveUserById(ownerId)
                        .flatMap(u -> u.openPrivateChannel())
                        .flatMap(ch -> ch.sendMessage(message))
                        .queue(ok -> {}, err -> Log.warn("Failed to DM owner about database state: " + err.getMessage()));
            } catch (Exception e) {
                Log.warn("Failed to DM owner about database state: " + e.getMessage());
            }
        });
    }
}
