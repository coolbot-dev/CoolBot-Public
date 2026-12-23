package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

public class EconFeedUtil {
    
    /**
     * Send a feed message to the economy feed channel if configured
     * @param guildId The guild ID
     * @param message The message to send
     */
    public static void sendFeedMessage(String guildId, String message) {
        if (guildId == null || message == null) {
            return;
        }
        
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return;
        }
        
        var guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) {
            return;
        }
        
        var economyFeature = guildConfig.getFeature(GuildFeatureType.ECONOMY);
        if (!economyFeature.isEnabled()) {
            return;
        }
        
        var feedChannelOption = economyFeature.getOption("feed_channel");
        if (feedChannelOption == null || feedChannelOption.getValue() == null || feedChannelOption.getValue().equals("DEFAULT_VALUE")) {
            return;
        }
        
        TextChannel feedChannel = guild.getTextChannelById(feedChannelOption.getValue());
        if (feedChannel != null) {
            feedChannel.sendMessage(message).queue();
        }
    }
    
    /**
     * Send a game win feed message
     */
    public static void sendGameWin(String guildId, String userId, String gameName, long winnings) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        sendFeedMessage(guildId, mention + " won **$" + String.format("%,.2f", winnings / 100.0) + "** playing " + gameName);
    }
    
    /**
     * Send a game loss feed message
     */
    public static void sendGameLoss(String guildId, String userId, String gameName, long loss) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        sendFeedMessage(guildId, mention + " lost **$" + String.format("%,.2f", loss / 100.0) + "** playing " + gameName);
    }
    
    /**
     * Send a daily reward feed message
     */
    public static void sendDailyReward(String guildId, String userId, long amount) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        sendFeedMessage(guildId, mention + " got **$" + String.format("%,.2f", amount / 100.0) + "** from daily");
    }
    
    /**
     * Send a payment feed message
     */
    public static void sendPayment(String guildId, String fromUserId, String toUserId, long amount) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var fromMember = guild.getMemberById(fromUserId);
        String fromMention = fromMember != null ? fromMember.getAsMention() : "<@" + fromUserId + ">";
        
        var toMember = guild.getMemberById(toUserId);
        String toMention = toMember != null ? toMember.getAsMention() : "<@" + toUserId + ">";
        
        sendFeedMessage(guildId, fromMention + " paid " + toMention + " **$" + String.format("%,.2f", amount / 100.0) + "**");
    }
    
    /**
     * Send a loan taken feed message
     */
    public static void sendLoanTaken(String guildId, String userId, long amount, double interestRate) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        sendFeedMessage(guildId, mention + " took out a loan of **$" + String.format("%,.2f", amount / 100.0) + "** at **" + String.format("%.0f", interestRate * 100) + "%%** daily interest");
    }
    
    /**
     * Send a loan repayment feed message
     */
    public static void sendLoanRepaid(String guildId, String userId, long amount, boolean fullyRepaid) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        if (fullyRepaid) {
            sendFeedMessage(guildId, mention + " fully repaid their loan of **$" + String.format("%,.2f", amount / 100.0) + "**");
        } else {
            sendFeedMessage(guildId, mention + " repaid **$" + String.format("%,.2f", amount / 100.0) + "** towards their loan");
        }
    }
    
    /**
     * Send a balance adjustment feed message (owner/admin action)
     */
    public static void sendBalanceAdjustment(String guildId, String userId, long amount, String reason) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        String changeText = amount >= 0 ? 
            "received **$" + String.format("%,.2f", amount / 100.0) + "**" : 
            "lost **$" + String.format("%,.2f", Math.abs(amount) / 100.0) + "**";
        
        sendFeedMessage(guildId, mention + " " + changeText + " (admin adjustment: " + reason + ")");
    }
    
    /**
     * Send a stock purchase feed message
     * @param totalCostCents Total cost in cents
     */
    public static void sendStockBuy(String guildId, String userId, String ticker, int quantity, long totalCostCents) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        sendFeedMessage(guildId, mention + " bought **" + quantity + " shares** of **" + ticker + "** for **$" + String.format("%,.2f", totalCostCents / 100.0) + "**");
    }
    
    /**
     * Send a stock sale feed message
     * @param netProceedsCents Net proceeds in cents (after tax)
     * @param taxPaidCents Tax paid in cents
     */
    public static void sendStockSell(String guildId, String userId, String ticker, int quantity, long netProceedsCents, long taxPaidCents) {
        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) return;
        
        var member = guild.getMemberById(userId);
        String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
        
        String message = mention + " sold **" + quantity + " shares** of **" + ticker + "** for **$" + String.format("%,.2f", netProceedsCents / 100.0) + "**";
        if (taxPaidCents > 0) {
            message += " (tax: **$" + String.format("%,.2f", taxPaidCents / 100.0) + "**)";
        }
        sendFeedMessage(guildId, message);
    }
}

