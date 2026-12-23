package dev.coolbot.bot.services.analytics;

import dev.coolbot.bot.db.objects.AnalyticsConfig;
import dev.coolbot.bot.db.objects.UserAnalytics;

import java.util.Map;

/**
 * Stateless helpers for scoring and derived metrics.
 */
public class AnalyticsCalculator {

    public static final class VoiceScoreTotals {
        public long voiceActive;
        public long voiceDeafMuted;
        public long voiceAlone;
        public long rosterActive;
        public long rosterDeafMuted;
        public long rosterAlone;
    }

    /**
     * Per-bucket voice scoring: if any split field is non-zero, treat stored voiceSeconds/rosterVoiceSeconds as active-only;
     * otherwise legacy bucket (entire voiceSeconds counted as active).
     */
    public static void accumulateVoiceTotalsForScore(UserAnalytics.BucketCounts c, VoiceScoreTotals acc) {
        if (c == null) {
            return;
        }
        boolean split = c.getVoiceDeafMutedSeconds() > 0 || c.getVoiceAloneSeconds() > 0
                || c.getRosterVoiceDeafMutedSeconds() > 0 || c.getRosterVoiceAloneSeconds() > 0;
        if (split) {
            acc.voiceActive += c.getVoiceSeconds();
            acc.voiceDeafMuted += c.getVoiceDeafMutedSeconds();
            acc.voiceAlone += c.getVoiceAloneSeconds();
            acc.rosterActive += c.getRosterVoiceSeconds();
            acc.rosterDeafMuted += c.getRosterVoiceDeafMutedSeconds();
            acc.rosterAlone += c.getRosterVoiceAloneSeconds();
        } else {
            acc.voiceActive += c.getVoiceSeconds();
            acc.rosterActive += c.getRosterVoiceSeconds();
        }
    }

    public static double computeEngagementScoreRaw(
            AnalyticsConfig cfg,
            long basicCount,
            long msgCount,
            long richCount,
            long reactionCount,
            VoiceScoreTotals voice,
            double consistencyPercent,
            double richnessShare,
            Map<Integer, Long> hourlyMsgCounts,
            Map<Integer, Long> hourlyReactionCounts
    ) {
        double total = 0.0;
        total += cfg.getWeightBasicMessage() * basicCount;
        total += cfg.getWeightMessage() * msgCount;
        total += cfg.getWeightRichMessage() * richCount;
        total += cfg.getWeightReactionAdd() * reactionCount;
        total += cfg.getWeightVoicePerMinute() * (voice.voiceActive / 60.0);
        total += cfg.getWeightVoiceDeafMutedPerMinute() * (voice.voiceDeafMuted / 60.0);
        total += cfg.getWeightVoiceAlonePerMinute() * (voice.voiceAlone / 60.0);
        total += cfg.getRosterVoiceMinute() * (voice.rosterActive / 60.0);
        total += cfg.getRosterVoiceDeafMutedPerMinute() * (voice.rosterDeafMuted / 60.0);
        total += cfg.getRosterVoiceAlonePerMinute() * (voice.rosterAlone / 60.0);
        return total;
    }

    /**
     * Legacy wrapper: two totals only (all counted as active voice).
     */
    public static double computeEngagementScoreRaw(
            AnalyticsConfig cfg,
            long basicCount,
            long msgCount,
            long richCount,
            long reactionCount,
            long voiceSeconds,
            long rosterVoiceSeconds,
            double consistencyPercent,
            double richnessShare,
            Map<Integer, Long> hourlyMsgCounts,
            Map<Integer, Long> hourlyReactionCounts
    ) {
        VoiceScoreTotals v = new VoiceScoreTotals();
        v.voiceActive = voiceSeconds;
        v.rosterActive = rosterVoiceSeconds;
        return computeEngagementScoreRaw(cfg, basicCount, msgCount, richCount, reactionCount, v,
                consistencyPercent, richnessShare, hourlyMsgCounts, hourlyReactionCounts);
    }
}
