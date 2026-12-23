package dev.coolbot.bot.services;

import dev.coolbot.bot.db.dbutils.AIUsageEventUtils;
import dev.coolbot.bot.db.dbutils.GuildAICreditsUtils;
import dev.coolbot.bot.db.objects.CreditTransaction;
import dev.coolbot.bot.db.objects.GuildAICredits;
import dev.coolbot.bot.utils.Log;

import static dev.coolbot.bot.services.DefaultFeatureLimits.AI_MONTHLY_FREE_TOKENS;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Service for managing AI credits per guild.
 * Handles free token allocation, credit deduction, and balance management.
 */
public class AICreditService {
    
    /**
     * Result of a credit check/deduction operation.
     */
    public enum CreditCheckResult {
        SUFFICIENT,           // Enough credits available
        INSUFFICIENT,         // Not enough credits
        ERROR                 // Error occurred
    }
    
    /**
     * Check if guild has sufficient credits and deduct them.
     * Free tokens are depleted first, then paid credits.
     * 
     * @param guildId Guild ID
     * @param tokens Number of tokens to deduct (before multiplier)
     * @param modelId Model identifier for multiplier calculation
     * @return CreditCheckResult indicating success or failure
     */
    public CreditCheckResult checkAndDeductCredits(String guildId, long tokens, String modelId) {
        try {
            GuildAICredits credits = GuildAICreditsUtils.getOrCreateGuildAICredits(guildId);
            
            // Ensure free tokens are topped up
            topUpMonthlyFreeTokens(guildId);
            
            // Calculate credits needed (with multiplier)
            double creditsNeeded = AIModelCostConfig.calculateCreditsUsed(tokens, modelId);
            
            // Check if we have enough credits
            double totalAvailable = credits.getFreeTokensRemaining() + credits.getPaidCredits();
            if (totalAvailable < creditsNeeded) {
                return CreditCheckResult.INSUFFICIENT;
            }
            
            // Deduct from free tokens first
            long freeRemaining = credits.getFreeTokensRemaining();
            double creditsToDeduct = creditsNeeded;
            
            if (freeRemaining > 0) {
                double freeToUse = Math.min(freeRemaining, creditsToDeduct);
                credits.setFreeTokensRemaining((long)(freeRemaining - freeToUse));
                creditsToDeduct -= freeToUse;
            }
            
            // Deduct remaining from paid credits
            if (creditsToDeduct > 0) {
                credits.setPaidCredits(credits.getPaidCredits() - creditsToDeduct);
            }
            
            // Update total usage
            credits.setTotalTokensUsed(credits.getTotalTokensUsed() + tokens);
            
            // Save
            GuildAICreditsUtils.updateGuildAICredits(credits);
            
            // Record transaction
            CreditTransaction transaction = new CreditTransaction(
                guildId, 
                "system", 
                "USAGE", 
                -creditsNeeded
            );
            transaction.setDescription("AI usage: " + modelId + " (" + tokens + " tokens)");
            AIUsageEventUtils.saveCreditTransaction(transaction);
            
            return CreditCheckResult.SUFFICIENT;
            
        } catch (Exception e) {
            Log.error("Error checking/deducting credits for guild " + guildId + ": " + e.getMessage());
            Log.logStackTrace(e);
            return CreditCheckResult.ERROR;
        }
    }
    
    /**
     * Get current credit balance for a guild.
     */
    public CreditBalance getCreditBalance(String guildId) {
        GuildAICredits credits = GuildAICreditsUtils.getOrCreateGuildAICredits(guildId);
        topUpMonthlyFreeTokens(guildId); // Ensure topped up
        return new CreditBalance(
            credits.getFreeTokensRemaining(),
            credits.getPaidCredits(),
            credits.getTotalTokensUsed()
        );
    }
    
    /**
     * Top up monthly free tokens to cap (never exceed).
     * Only adds tokens needed to reach the cap.
     */
    public void topUpMonthlyFreeTokens(String guildId) {
        try {
            GuildAICredits credits = GuildAICreditsUtils.getOrCreateGuildAICredits(guildId);
            long now = System.currentTimeMillis();
            
            // Check if we need to reset (new month or first time)
            boolean needsReset = false;
            if (credits.getFreeTokensResetDate() == 0) {
                // First time - set reset date to next month
                needsReset = true;
            } else if (now >= credits.getFreeTokensResetDate()) {
                // Reset date has passed
                needsReset = true;
            }
            
            if (needsReset) {
                // Calculate next reset date (1st of next month)
                ZonedDateTime nowZoned = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault());
                ZonedDateTime nextMonth = nowZoned.plusMonths(1).withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
                credits.setFreeTokensResetDate(nextMonth.toInstant().toEpochMilli());
                
                // Top up to cap (only add what's needed, never exceed)
                long currentFree = credits.getFreeTokensRemaining();
                long cap = AI_MONTHLY_FREE_TOKENS;
                long tokensToAdd = Math.max(0, cap - currentFree);
                
                if (tokensToAdd > 0) {
                    credits.setFreeTokensRemaining(cap);
                    credits.setFreeTokensAllocated(tokensToAdd);
                    
                    // Record transaction
                    CreditTransaction transaction = new CreditTransaction(
                        guildId,
                        "system",
                        "FREE_ALLOCATION",
                        tokensToAdd
                    );
                    transaction.setDescription("Monthly free token allocation");
                    AIUsageEventUtils.saveCreditTransaction(transaction);
                    
                    Log.info("Topped up " + tokensToAdd + " free tokens for guild " + guildId + " (now at cap: " + cap + ")");
                } else {
                    Log.info("Guild " + guildId + " already at free token cap (" + cap + "), no top-up needed");
                }
                
                GuildAICreditsUtils.updateGuildAICredits(credits);
            }
            
        } catch (Exception e) {
            Log.error("Error topping up free tokens for guild " + guildId + ": " + e.getMessage());
            Log.logStackTrace(e);
        }
    }
    
    /**
     * Add purchased credits to a guild.
     */
    public void addCredits(String guildId, double amount, String source, String userId, String stripePaymentIntentId, String stripeSubscriptionId) {
        try {
            GuildAICredits credits = GuildAICreditsUtils.getOrCreateGuildAICredits(guildId);
            credits.setPaidCredits(credits.getPaidCredits() + amount);
            GuildAICreditsUtils.updateGuildAICredits(credits);
            
            // Record transaction
            CreditTransaction transaction = new CreditTransaction(
                guildId,
                userId != null ? userId : "system",
                "PURCHASE",
                amount
            );
            transaction.setDescription(source);
            transaction.setStripePaymentIntentId(stripePaymentIntentId);
            transaction.setStripeSubscriptionId(stripeSubscriptionId);
            AIUsageEventUtils.saveCreditTransaction(transaction);
            
            Log.info("Added " + amount + " credits to guild " + guildId + " from " + source);
            
        } catch (Exception e) {
            Log.error("Error adding credits to guild " + guildId + ": " + e.getMessage());
            Log.logStackTrace(e);
        }
    }
    
    /**
     * Credit balance information.
     */
    public static class CreditBalance {
        private final long freeTokensRemaining;
        private final double paidCredits;
        private final long totalTokensUsed;
        
        public CreditBalance(long freeTokensRemaining, double paidCredits, long totalTokensUsed) {
            this.freeTokensRemaining = freeTokensRemaining;
            this.paidCredits = paidCredits;
            this.totalTokensUsed = totalTokensUsed;
        }
        
        public long getFreeTokensRemaining() { return freeTokensRemaining; }
        public double getPaidCredits() { return paidCredits; }
        public long getTotalTokensUsed() { return totalTokensUsed; }
        public double getTotalAvailable() { return freeTokensRemaining + paidCredits; }
    }

    public long getMonthlyFreeTokenCap(String guildId) {
        return AI_MONTHLY_FREE_TOKENS;
    }
}
