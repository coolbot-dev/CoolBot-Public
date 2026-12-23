package dev.coolbot.bot.interactions.commands.gambling;

import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EconFeedUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class RepayCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String userId = ctx.getUser().getId();
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        
        // Calculate interest first
        profile.calculateInterest();
        
        if (!profile.hasLoan()) {
            ctx.respondE("You don't have an active loan to repay.");
            return;
        }
        
        long totalOwed = profile.getLoanAmount() + profile.getLoanInterest();
        long repayAmount;
        
        try {
            repayAmount = ctx.getOptions("amount").getAsLong();
            if (repayAmount <= 0) {
                ctx.respondE("Repayment amount must be greater than 0.");
                return;
            }
            if (repayAmount > totalOwed) {
                repayAmount = totalOwed; // Cap at total owed
            }
        } catch (Exception e) {
            // No amount specified, repay full amount
            repayAmount = totalOwed;
        }
        
        // Cannot repay loan with negative balance
        if (profile.getBalance() < repayAmount) {
            ctx.respondE(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to repay.", 
                    profile.getBalance() / 100.0, repayAmount / 100.0));
            return;
        }
        
        profile.repayLoan(repayAmount);
        EconProfileUtils.updateEconProfile(profile);
        
        boolean isFullyRepaid = !profile.hasLoan();
        
        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            EconFeedUtil.sendLoanRepaid(ctx.getGuild().getId(), userId, repayAmount, isFullyRepaid);
        }
        
        if (profile.hasLoan()) {
            long remaining = profile.getLoanAmount() + profile.getLoanInterest();
            ctx.respondE(String.format("You repaid **$%.2f**. Remaining loan: **$%.2f** ($%.2f principal + $%.2f interest).", 
                    repayAmount / 100.0, remaining / 100.0, profile.getLoanAmount() / 100.0, profile.getLoanInterest() / 100.0));
        } else {
            ctx.respondE(String.format("You fully repaid your loan of **$%.2f**!", repayAmount / 100.0));
        }
    }

    @Override
    public String getName() {
        return "gamble repay";
    }

    @Override
    public String getHelp() {
        return "Repay your loan (partial or full amount)";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.INTEGER, "amount", "Amount to repay (leave empty for full repayment)", false)
                .setMinValue(1)
        );
    }
}

