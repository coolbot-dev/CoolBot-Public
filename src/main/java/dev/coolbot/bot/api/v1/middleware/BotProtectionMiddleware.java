package dev.coolbot.bot.api.v1.middleware;

import dev.coolbot.bot.utils.Log;
import spark.Request;
import spark.Response;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bot protection middleware that implements fail2ban-like behavior
 * Blocks scanner bots attempting to access common vulnerability paths (WordPress, etc.)
 */
public class BotProtectionMiddleware implements Middleware {
    
    // Known malicious path patterns (scanner bots commonly probe these)
    private static final Set<String> MALICIOUS_PATHS = Set.of(
        "wp-includes", "wp-admin", "wp-content", "xmlrpc.php",
        "wlwmanifest.xml", ".well-known", "administrator", "phpmyadmin",
        "wp-login.php", "readme.html", "license.txt",
        "Joomla", "drupal", "wordpress", "cgi-bin", "env", "php"
    );
    
    // IP-based jail tracking
    private static final Map<String, JailEntry> ipJail = new ConcurrentHashMap<>();
    
    // Configuration
    private static final int STRIKES_BEFORE_JAIL = 1; // How many malicious requests before jailing
    private static final long JAIL_DURATION_MS = 3_600_000 * 24; // 24 hour in jail
    
    private static class JailEntry {
        private final long jailedUntil;
        
        public JailEntry() {
            this.jailedUntil = System.currentTimeMillis() + JAIL_DURATION_MS;
        }
        
        public boolean isJailed() {
            return System.currentTimeMillis() < jailedUntil;
        }
    }
    
    private static class StrikeTracker {
        private int strikes = 0;
        private long lastStrikeTime = 0;
        private static final long STRIKE_RESET_MS = 300_000; // Reset strikes after 5 minutes
        
        public void addStrike() {
            long now = System.currentTimeMillis();
            if (now - lastStrikeTime > STRIKE_RESET_MS) {
                strikes = 0; // Reset strikes if enough time has passed
            }
            strikes++;
            lastStrikeTime = now;
        }
        
        public int getStrikes() {
            long now = System.currentTimeMillis();
            if (now - lastStrikeTime > STRIKE_RESET_MS) {
                return 0; // Expired
            }
            return strikes;
        }
        
        public boolean shouldJail() {
            return getStrikes() >= STRIKES_BEFORE_JAIL;
        }
    }
    
    private static final Map<String, StrikeTracker> strikeTrackers = new ConcurrentHashMap<>();

    private static boolean isHealthPath(String path) {
        if (path == null) return false;
        return "/api/v1/health".equals(path) || "/api/health".equals(path) || "/health".equals(path);
    }
    
    @Override
    public Object handle(Request request, Response response) {
        String ipAddress = ClientAddress.from(request);
        String rawPath = request.pathInfo();
        String path = rawPath != null ? rawPath.toLowerCase() : "";

        // Health checks are always allowed so uptime monitors are not blocked by protection middleware.
        if (isHealthPath(path)) {
            return null;
        }
        
        // Check if IP is already jailed
        JailEntry jail = ipJail.get(ipAddress);
        if (jail != null && jail.isJailed()) {
            // IP is jailed, block the request
            Log.warn(String.format("Blocked request from jailed IP %s to path %s", ipAddress, path));
            request.attribute("_botProtectionBlocked", true); // Flag to skip metrics
            response.status(403);
            response.type("application/json");
            return "{\"error\": \"Forbidden\"}";
        }
        
        // Check if this request is probing for known vulnerable paths
        if (isMaliciousPath(path)) {
            // Add a strike to this IP
            StrikeTracker tracker = strikeTrackers.computeIfAbsent(ipAddress, k -> new StrikeTracker());
            tracker.addStrike();
            
            Log.warn(String.format("Malicious path probe detected: IP %s -> %s (strikes: %d/%d)", 
                    ipAddress, path, tracker.getStrikes(), STRIKES_BEFORE_JAIL));
            
            // Check if we should jail this IP
            if (tracker.shouldJail()) {
                ipJail.put(ipAddress, new JailEntry());
                Log.error(String.format("IP %s JAILED for %d hours due to malicious activity", 
                        ipAddress, JAIL_DURATION_MS / 3_600_000));
                
                // Clean up strike tracker since IP is now jailed
                strikeTrackers.remove(ipAddress);
                
                request.attribute("_botProtectionBlocked", true); // Flag to skip metrics
                response.status(403);
                response.type("application/json");
                return "{\"error\": \"Forbidden\"}";
            }
            
            // Return 404 to not give away that we detected them (also flag to skip metrics)
            request.attribute("_botProtectionBlocked", true); // Flag to skip metrics
            response.status(404);
            response.type("application/json");
            return "{\"error\": \"Not Found\"}";
        }
        
        // Request is fine, allow it through
        return null;
    }
    
    /**
     * Check if a path matches known malicious patterns
     */
    private boolean isMaliciousPath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        
        String lowerPath = path.toLowerCase();
        
        // Check against known malicious patterns
        for (String maliciousPattern : MALICIOUS_PATHS) {
            if (lowerPath.contains(maliciousPattern)) {
                return true;
            }
        }
        
        return false;
    }
    
    /**
     * Manually jail an IP address
     */
    public static void jailIP(String ipAddress) {
        ipJail.put(ipAddress, new JailEntry());
        Log.info(String.format("Manually jailed IP %s", ipAddress));
    }
    
    /**
     * Manually unjail an IP address
     */
    public static void unjailIP(String ipAddress) {
        ipJail.remove(ipAddress);
        strikeTrackers.remove(ipAddress);
        Log.info(String.format("Manually unjailed IP %s", ipAddress));
    }
    
    /**
     * Get bot protection statistics
     */
    public static Map<String, Object> getStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("jailedIPs", ipJail.size());
        stats.put("trackedIPs", strikeTrackers.size());
        stats.put("strikesBeforeJail", STRIKES_BEFORE_JAIL);
        stats.put("jailDurationHours", JAIL_DURATION_MS / 3_600_000);
        
        // Count how many IPs are currently jailed
        long activeJails = ipJail.values().stream().filter(JailEntry::isJailed).count();
        stats.put("activeJails", activeJails);
        
        return stats;
    }
    
    /**
     * Clean up expired jail entries (call periodically)
     */
    public static void cleanup() {
        // Remove expired jail entries
        ipJail.entrySet().removeIf(entry -> !entry.getValue().isJailed());
        
        // Remove old strike trackers
        List<String> expiredTrackers = new ArrayList<>();
        for (Map.Entry<String, StrikeTracker> entry : strikeTrackers.entrySet()) {
            if (entry.getValue().getStrikes() == 0) {
                expiredTrackers.add(entry.getKey());
            }
        }
        for (String ip : expiredTrackers) {
            strikeTrackers.remove(ip);
        }
    }
}

