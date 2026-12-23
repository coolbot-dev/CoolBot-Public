package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EconFeedUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class RobCommand extends CommandBase {
    private static final Random random = new Random();
    private static final double BASE_ROB_PERCENTAGE = 0.10; // 10%
    private static final double HIGH_BALANCE_PERCENTAGE = 0.15; // 15% for > 100k
    private static final double VERY_HIGH_BALANCE_PERCENTAGE = 0.20; // 20% for > 200k
    private static final long HIGH_BALANCE_THRESHOLD = 10000000; // $100,000.00 in cents
    private static final long VERY_HIGH_BALANCE_THRESHOLD = 20000000; // $200,000.00 in cents
    private static final long ROB_COOLDOWN = 60 * 60 * 1000; // 1 hour in milliseconds
    private static final long MIN_TARGET_BALANCE = 25000; // $250.00 in cents (minimum balance to rob)

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String robberId = ctx.getUser().getId();
        String targetId = ctx.getOptions("user").getAsUser().getId();
        
        if (robberId.equals(targetId)) {
            ctx.respond("You cannot rob yourself.");
            return;
        }
        
        EconProfile robberProfile = EconProfileUtils.findEconProfileByID(robberId);
        EconProfile targetProfile = EconProfileUtils.findEconProfileByID(targetId);
        
        robberProfile.calculateInterest();
        targetProfile.calculateInterest();
        
        // Check cooldown (1 hour)
        long currentTime = System.currentTimeMillis();
        long timeSinceLastRob = currentTime - robberProfile.getLastRob();
        
        if (timeSinceLastRob < ROB_COOLDOWN && robberProfile.getLastRob() != 0) {
            long minutesRemaining = (ROB_COOLDOWN - timeSinceLastRob) / (60 * 1000);
            ctx.respond(String.format("You must wait **%d minutes** before attempting another robbery.", minutesRemaining));
            return;
        }
        
        // Check if target has minimum balance to rob (less than $250 = insta fail)
        if (targetProfile.getBalance() < MIN_TARGET_BALANCE) {
            ctx.respond(String.format("This user doesn't have enough money to rob (minimum $%.2f required).", MIN_TARGET_BALANCE / 100.0));
            return;
        }
        
        // Determine rob percentage based on target's balance
        double robPercentage;
        if (targetProfile.getBalance() >= VERY_HIGH_BALANCE_THRESHOLD) {
            robPercentage = VERY_HIGH_BALANCE_PERCENTAGE; // 20%
        } else if (targetProfile.getBalance() >= HIGH_BALANCE_THRESHOLD) {
            robPercentage = HIGH_BALANCE_PERCENTAGE; // 15%
        } else {
            robPercentage = BASE_ROB_PERCENTAGE; // 10%
        }
        
        // Calculate maximum rob amount
        long maxRobAmount = (long) (targetProfile.getBalance() * robPercentage);
        
        // Generate random amount between 1 and maxRobAmount
        long robAmount = 1 + random.nextInt((int) maxRobAmount);
        
        // Calculate success chance based on new rules:
        // - Robbing someone with less than 250 = Insta fail (already checked above)
        // - If you're in debt = 70% chance
        // - Robbing someone with less than you = 30% chance
        // - Robbing someone with more than you = 40% chance
        long robberBalance = robberProfile.getBalance();
        double successChance;
        
        if (robberProfile.isInDebt()) {
            successChance = 0.70; // 70% chance if in debt
        } else if (robberBalance > targetProfile.getBalance()) {
            successChance = 0.30; // 30% chance if robbing someone with less than you
        } else {
            successChance = 0.40; // 40% chance if robbing someone with more than you
        }
        
        // Determine if robbery is successful
        boolean success = random.nextDouble() < successChance;
        
        // Update last rob timestamp (regardless of success/failure)
        robberProfile.setLastRob(currentTime);
        
        if (success) {
            // Successful robbery
            targetProfile.subtractBalance(robAmount);
            robberProfile.addBalance(robAmount);
            
            EconProfileUtils.updateEconProfile(targetProfile);
            EconProfileUtils.updateEconProfile(robberProfile);
            
            // Send simple feed notification if in guild
            if (ctx.isFromGuild() && ctx.getGuild() != null) {
                var guild = ctx.getGuild();
                var robberMember = guild.getMemberById(robberId);
                var targetMember = guild.getMemberById(targetId);
                String robberMention = robberMember != null ? robberMember.getAsMention() : "<@" + robberId + ">";
                String targetMention = targetMember != null ? targetMember.getAsMention() : "<@" + targetId + ">";
                
                // Send simple feed message
                EconFeedUtil.sendFeedMessage(guild.getId(), robberMention + " robbed " + targetMention + " for **$" + String.format("%,.2f", robAmount / 100.0) + "**");
            }
            
            // Respond with randomized funny message
            String funnyMessage = getRandomSuccessRobMessage(ctx.getUser().getAsMention(), ctx.getOptions("user").getAsUser().getAsMention(), robAmount);
            ctx.respond(funnyMessage);
        } else {
            // Failed robbery - robber loses money and victim gains it
            // Transfer the attempted rob amount from robber to victim (robber can go into debt)
            long amountLost = robAmount;
            
            robberProfile.subtractBalance(amountLost);
            targetProfile.addBalance(amountLost);
            EconProfileUtils.updateEconProfile(robberProfile);
            EconProfileUtils.updateEconProfile(targetProfile);
            
            // Send simple feed notification if in guild
            if (ctx.isFromGuild() && ctx.getGuild() != null) {
                var guild = ctx.getGuild();
                var robberMember = guild.getMemberById(robberId);
                var targetMember = guild.getMemberById(targetId);
                String robberMention = robberMember != null ? robberMember.getAsMention() : "<@" + robberId + ">";
                String targetMention = targetMember != null ? targetMember.getAsMention() : "<@" + targetId + ">";
                
                // Send simple feed message
                EconFeedUtil.sendFeedMessage(guild.getId(), robberMention + "'s robbery backfired! " + targetMention + " gained **$" + String.format("%,.2f", amountLost / 100.0) + "**");
            }
            
            // Respond with randomized funny message
            String funnyMessage = getRandomBackfireRobMessage(ctx.getUser().getAsMention(), ctx.getOptions("user").getAsUser().getAsMention(), amountLost);
            ctx.respond(funnyMessage);
        }
    }

    @Override
    public String getName() {
        return "gamble rob";
    }

    @Override
    public String getHelp() {
        return "Attempt to rob another user (success chance varies based on balances and debt status)";
    }

    private String getRandomSuccessRobMessage(String robberMention, String targetMention, long amount) {
        String amountStr = "**$" + String.format("%,.2f", amount / 100.0) + "**";
        List<String> messages = Arrays.asList(
            robberMention + " pretends to be a hot single in " + targetMention + "'s area, " + targetMention + " falls for it and gets " + amountStr + " stolen from him",
            robberMention + " brought a baseball bat and swung it against " + targetMention + "'s head and robbed him/her for " + amountStr,
            robberMention + " attempts to rob " + targetMention + " and rolls a dice for success, gets a 6 and successfully gets " + amountStr + " from " + targetMention,
            robberMention + " tripped " + targetMention + " on the sidewalk and stole " + amountStr,
            robberMention + " pickpocketed " + targetMention + " and got away with " + amountStr,
            robberMention + " mugged " + targetMention + " in a dark alley and took " + amountStr,
            robberMention + " distracted " + targetMention + " with a magic trick and swiped " + amountStr,
            robberMention + " convinced " + targetMention + " to look the other way and snatched " + amountStr,
            robberMention + " found " + targetMention + "'s wallet on the ground and kept " + amountStr,
            robberMention + " challenged " + targetMention + " to a staring contest and stole " + amountStr + " while they blinked",
            robberMention + " pretended to be " + targetMention + "'s long-lost relative and took " + amountStr,
            robberMention + " swapped " + targetMention + "'s wallet with an empty one and made off with " + amountStr,
            robberMention + " used a banana peel to make " + targetMention + " slip and grabbed " + amountStr,
            robberMention + " told " + targetMention + " there was money on their back and took " + amountStr + " instead",
            robberMention + " offered " + targetMention + " a 'free' sample and charged them " + amountStr,
            robberMention + " convinced " + targetMention + " they dropped " + amountStr + " and kept it",
            robberMention + " used sleight of hand to take " + amountStr + " from " + targetMention,
            robberMention + " found " + targetMention + " sleeping and quietly took " + amountStr,
            robberMention + " challenged " + targetMention + " to rock-paper-scissors and won " + amountStr,
            robberMention + " told " + targetMention + " their shoelace was untied and grabbed " + amountStr + " while they looked down",
            robberMention + " used a fake mustache disguise to rob " + targetMention + " of " + amountStr,
            robberMention + " convinced " + targetMention + " to participate in a 'social experiment' and took " + amountStr,
            robberMention + " found " + targetMention + "'s money clip and decided to 'borrow' " + amountStr,
            robberMention + " distracted " + targetMention + " with a fake fire alarm and stole " + amountStr + " while they evacuated",
            robberMention + " pretended to be a charity collector and " + targetMention + " 'donated' " + amountStr
        );
        return messages.get(random.nextInt(messages.size()));
    }

    private String getRandomBackfireRobMessage(String robberMention, String targetMention, long amount) {
        String amountStr = "**$" + String.format("%,.2f", amount / 100.0) + "**";
        List<String> messages = Arrays.asList(
            robberMention + " was watching a YouTube™ video on how rob someone while robbing " + targetMention + ", however " + targetMention + " robbed " + robberMention + " instead and took " + amountStr + ", leaving " + robberMention + " behind with only his phone with the video on How to rob 101 still playing",
            robberMention + " attempts to rob " + targetMention + " and rolls a dice for initiative, gets a 1 and has to pay " + targetMention + " " + amountStr,
            robberMention + " attempted to rob " + amountStr + " from " + targetMention + ", but while running away, his wallet fell through a big hole in his pants, making " + robberMention + " lose " + amountStr,
            robberMention + " tried to rob " + targetMention + ", but accidentally brought a banana to a gun fight, getting " + robberMention + " robbed for " + amountStr,
            robberMention + " went over to pickpocket " + targetMention + " but accidentally put " + amountStr + " into their pocket rather than taking it out",
            robberMention + " says it's " + targetMention + " robbing season, " + targetMention + " switches it so it's " + robberMention + " robbing season and robs " + robberMention + " for " + amountStr,
            robberMention + " tried to rob " + targetMention + " but tripped over their own shoelaces and dropped " + amountStr + ", which " + targetMention + " promptly picked up",
            robberMention + " attempted to use a fake ID to rob " + targetMention + ", but " + targetMention + " was the one who sold them the fake ID and charged " + amountStr + " more",
            robberMention + " tried to distract " + targetMention + " with a magic trick but messed up the trick, causing " + targetMention + " to rob " + robberMention + " for " + amountStr + " instead",
            robberMention + " attempted to rob " + targetMention + " but their getaway vehicle ran out of gas, and " + targetMention + " charged them " + amountStr + " for the tow",
            robberMention + " tried to rob " + targetMention + " but forgot their mask and " + targetMention + " recognized them, turning the tables and taking " + amountStr,
            robberMention + " attempted to pickpocket " + targetMention + " but grabbed their own wallet by mistake, and " + targetMention + " took " + amountStr + " from it",
            robberMention + " tried to rob " + targetMention + " but their 'weapon' was just a water gun, and " + targetMention + " took " + amountStr + " as compensation for getting wet",
            robberMention + " attempted to rob " + targetMention + " but got lost on the way and had to pay " + targetMention + " " + amountStr + " for directions",
            robberMention + " tried to rob " + targetMention + " but their pants fell down mid-attempt, and " + targetMention + " took " + amountStr + " for the embarrassment"
        );
        return messages.get(random.nextInt(messages.size()));
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.USER, "user", "User to rob", true)
        );
    }
}

