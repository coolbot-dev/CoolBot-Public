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

public class LoanCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String userId = ctx.getUser().getId();
        long amount = ctx.getOptions("amount").getAsLong();
        
        if (amount <= 0) {
            ctx.respondE("Loan amount must be greater than 0.");
            return;
        }
        
        EconProfile profile = EconProfileUtils.findEconProfileByID(userId);
        profile.calculateInterest();
        
        if (profile.hasLoan()) {
            ctx.respondE("You already have an active loan. Please repay it before taking a new loan.");
            return;
        }
        
        // Amount comes in as dollars from user, convert to cents
        long amountCents = amount * 100;
        
        if (!profile.canTakeLoan(amountCents)) {
            long limit = profile.getAvailableLoanLimit();
            ctx.respondE(String.format("Loan amount exceeds your available limit of **$%.2f**.", limit / 100.0));
            return;
        }
        
        // Determine interest rate (based on dollars for thresholds)
        double interestRate;
        if (amount < 1000) {
            interestRate = 0.05; // 5% daily
        } else if (amount < 5000) {
            interestRate = 0.07; // 7% daily
        } else {
            interestRate = 0.10; // 10% daily
        }
        
        profile.takeLoan(amountCents, interestRate);
        EconProfileUtils.updateEconProfile(profile);
        
        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            EconFeedUtil.sendLoanTaken(ctx.getGuild().getId(), userId, amountCents, interestRate);
        }
        
        ctx.respondE(String.format("You took out a loan of **$%.2f** at **%.0f%% daily interest**.", 
                amountCents / 100.0, interestRate * 100));
    }

    @Override
    public String getName() {
        return "gamble loan";
    }

    @Override
    public String getHelp() {
        return "Take out a loan from the bank";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.INTEGER, "amount", "Loan amount", true)
                .setMinValue(1)
        );
    }
}

