package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildAICreditsUtils;
import dev.coolbot.bot.db.objects.GuildAICredits;
import dev.coolbot.bot.utils.Log;

import java.util.List;

/**
 * Runnable that runs monthly to top up free tokens for all guilds.
 * Runs on the 1st of each month at midnight UTC.
 */
public class AICreditMonthlyResetRunnable implements Runnable {
    
    private final AICreditService creditService;
    
    public AICreditMonthlyResetRunnable() {
        this.creditService = new AICreditService();
    }
    
    @Override
    public void run() {
        Thread.currentThread().setName("AICreditMonthlyReset");
        Log.info("Starting monthly free token top-up for all guilds...");
        
        try {
            // Get all guilds from JDA
            if (Bot.jda == null) {
                Log.warn("JDA is null, skipping monthly credit reset");
                return;
            }
            
            int processed = 0;
            int toppedUp = 0;
            
            // Iterate through all guilds
            for (net.dv8tion.jda.api.entities.Guild guild : Bot.jda.getGuilds()) {
                try {
                    String guildId = guild.getId();
                    
                    // Get or create credits record
                    GuildAICredits credits = GuildAICreditsUtils.getOrCreateGuildAICredits(guildId);
                    
                    // Check if we need to top up (this method handles the logic)
                    long before = credits.getFreeTokensRemaining();
                    creditService.topUpMonthlyFreeTokens(guildId);
                    
                    // Check if tokens were added
                    credits = GuildAICreditsUtils.findGuildAICredits(guildId);
                    if (credits != null) {
                        long after = credits.getFreeTokensRemaining();
                        if (after > before) {
                            toppedUp++;
                            Log.info("Topped up " + (after - before) + " free tokens for guild " + guildId);
                        }
                    }
                    
                    processed++;
                } catch (Exception e) {
                    Log.error("Error processing monthly top-up for guild " + guild.getId() + ": " + e.getMessage());
                    Log.logStackTrace(e);
                }
            }
            
            Log.info("Monthly free token top-up completed. Processed: " + processed + ", Topped up: " + toppedUp);
            
        } catch (Exception e) {
            Log.error("Error in monthly credit reset: " + e.getMessage());
            Log.logStackTrace(e);
        }
    }
}
