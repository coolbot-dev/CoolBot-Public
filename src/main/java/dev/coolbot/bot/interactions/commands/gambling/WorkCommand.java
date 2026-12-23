package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EconFeedUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class WorkCommand extends CommandBase {
    private static final long WORK_COOLDOWN = 30 * 60 * 1000; // 30 minutes in milliseconds
    private static final Random random = new Random();
    private static final long MIN_REWARD = 15000; // $150.00 in cents
    private static final long MAX_REWARD = 90000; // $900.00 in cents

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String userId = ctx.getUser().getId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        long currentTime = System.currentTimeMillis();
        long timeSinceLastWork = currentTime - profile.getLastWork();
        
        if (timeSinceLastWork < WORK_COOLDOWN && profile.getLastWork() != 0) {
            long minutesRemaining = (WORK_COOLDOWN - timeSinceLastWork) / (60 * 1000);
            ctx.respond(String.format("You must wait **%d minutes** before working again.", minutesRemaining), true);
            return;
        }
        
        // Generate weighted reward: lower amounts are more likely
        // Using inverse weighting - lower values have higher probability
        long reward = generateWeightedReward();
        
        profile.addBalance(reward);
        profile.setLastWork(currentTime);
        EconProfileUtils.updateEconProfile(profile);
        
        // Send simple feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            var guild = ctx.getGuild();
            var member = guild.getMemberById(userId);
            String mention = member != null ? member.getAsMention() : "<@" + userId + ">";
            
            // Send simple feed message
            EconFeedUtil.sendFeedMessage(guild.getId(), mention + " earned **$" + String.format("%,.2f", reward / 100.0) + "** from work");
        }
        
        // Respond with randomized funny message
        String funnyMessage = getRandomWorkMessage(ctx.getUser().getAsMention(), reward);
        ctx.respond(funnyMessage);
    }
    
    /**
     * Generates a weighted reward between MIN_REWARD and MAX_REWARD.
     * Lower amounts are more likely (inverse weighting).
     */
    private long generateWeightedReward() {
        // Use a quadratic distribution to favor lower values
        // Generate a value between 0 and 1, then square it to bias towards lower values
        double randomValue = random.nextDouble();
        double weightedValue = randomValue * randomValue; // Square to bias towards 0
        
        // Map to reward range
        long range = MAX_REWARD - MIN_REWARD;
        long reward = MIN_REWARD + (long) (weightedValue * range);
        
        // Ensure we stay within bounds
        return Math.max(MIN_REWARD, Math.min(MAX_REWARD, reward));
    }
    
    private String getRandomWorkMessage(String mention, long amount) {
        String amountStr = "**$" + String.format("%,.2f", amount / 100.0) + "**";
        List<String> messages = Arrays.asList(
            mention + " went through their closet and found " + amountStr + " in an old coat",
            mention + " searched up how UFO works, next day " + mention + " got " + amountStr + " in mailbox to shut up",
            mention + " passed \"Go\" in Monopoly™ and collected " + amountStr,
            "To everyone's surprise, " + mention + " did actually do some work and earned " + amountStr + " from it",
            mention + " stole some drugs and sold them on the black market for " + amountStr,
            mention + " managed to take on a job for the mafia, killing over 7 different people in the process, and earning " + amountStr + " in cash for their efforts",
            mention + " received a bank error in their favour, " + mention + " collected " + amountStr,
            mention + " found " + amountStr + " under the couch cushions",
            mention + " walked into a lamp post and a kind stranger gave them " + amountStr + " for their troubles",
            mention + " sold their soul to the devil for " + amountStr + " (they got a good deal)",
            mention + " discovered " + amountStr + " in a vending machine that didn't take their dollar",
            mention + " found " + amountStr + " taped to the bottom of their keyboard",
            mention + " won " + amountStr + " in a bet about whether the sun would rise today",
            mention + " discovered " + amountStr + " in an envelope labeled \"Do Not Open Until Retirement\" (they opened it anyway)",
            mention + " found " + amountStr + " in a parking meter that had been broken for 10 years",
            mention + " sold their parking spot for " + amountStr + " to someone who really needed it",
            mention + " found " + amountStr + " in a fortune cookie that actually told the truth",
            mention + " returned a shopping cart and someone gave them " + amountStr + " as a reward",
            mention + " found " + amountStr + " in a library book they forgot to return in 2005",
            mention + " won " + amountStr + " in a game of rock-paper-scissors against a pigeon",
            mention + " discovered " + amountStr + " in a vending machine change return slot",
            mention + " found " + amountStr + " in a birthday card they forgot to open from 3 years ago",
            mention + " earned " + amountStr + " by letting a bird use their shoulder as a landing pad",
            mention + " found " + amountStr + " in a jacket pocket from last winter"
        );
        return messages.get(random.nextInt(messages.size()));
    }

    @Override
    public String getName() {
        return "gamble work";
    }

    @Override
    public String getHelp() {
        return "Work to earn money ($150-$900, lower amounts more likely, 30 minute cooldown)";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of();
    }
}

