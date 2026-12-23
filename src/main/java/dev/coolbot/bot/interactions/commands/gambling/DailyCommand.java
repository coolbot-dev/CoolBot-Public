package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EconFeedUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Random;

public class DailyCommand extends CommandBase {
    private static final long DAILY_COOLDOWN = 24 * 60 * 60 * 1000; // 24 hours in milliseconds
    private static final Random random = new Random();

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String userId = ctx.getUser().getId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        
        long currentTime = System.currentTimeMillis();
        long timeSinceLastClaim = currentTime - profile.getLastDailyClaim();
        
        if (timeSinceLastClaim < DAILY_COOLDOWN && profile.getLastDailyClaim() != 0) {
            long hoursRemaining = (DAILY_COOLDOWN - timeSinceLastClaim) / (60 * 60 * 1000);
            long minutesRemaining = ((DAILY_COOLDOWN - timeSinceLastClaim) % (60 * 60 * 1000)) / (60 * 1000);
            ctx.respondE(String.format("You must wait **%d hours and %d minutes** before claiming your next daily reward.", 
                    hoursRemaining, minutesRemaining));
            return;
        }
        
        // Award random amount between $750-$2,500 (in cents: 75000-250000)
        long rewardDollars = 750 + random.nextInt(1751);
        long reward = rewardDollars * 100; // Convert to cents
        profile.addBalance(reward);
        profile.setLastDailyClaim(currentTime);
        EconProfileUtils.updateEconProfile(profile);
        
        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            EconFeedUtil.sendDailyReward(ctx.getGuild().getId(), userId, reward);
        }
        
        ctx.respondE(String.format("You claimed your daily reward of **$%.2f**!", reward / 100.0));
    }

    @Override
    public String getName() {
        return "gamble daily";
    }

    @Override
    public String getHelp() {
        return "Claim your daily reward ($750-$2,500, once per 24 hours)";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of();
    }
}

