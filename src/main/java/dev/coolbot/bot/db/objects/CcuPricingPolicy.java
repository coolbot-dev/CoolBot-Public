package dev.coolbot.bot.db.objects;

import java.util.ArrayList;
import java.util.List;

/**
 * Pricing policy for CCU community listings.
 * Determines how purchaseUsd is calculated from pledge + saving.
 */
public class CcuPricingPolicy {
    public double pledgeCutoffUsd;
    public double baseFeeLowUsd;
    public double baseFeeHighUsd;
    public List<SavingsThreshold> savingsThresholds = new ArrayList<>();
    public boolean roundToHalfDollar;

    public static class SavingsThreshold {
        public double maxSavingInclusive;
        public double rate;
    }
}
