package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.EconProfileUtils;
import dev.coolbot.bot.db.objects.EconProfile;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EconFeedUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class BalanceAdjustCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!ctx.getUser().getId().equals(Bot.config.getOwnerID())) {
            ctx.respondE("Only the bot owner can use this command.");
            return;
        }

        String targetUserId = ctx.getOptions("user").getAsUser().getId();
        // Amount comes in as dollars from user, convert to cents
        long amountDollars = ctx.getOptions("amount").getAsLong();
        long amount = amountDollars * 100; // Convert to cents
        String reason = ctx.getOptions("reason").getAsString();

        EconProfile profile = EconProfileUtils.findEconProfileByID(targetUserId);
        profile.calculateInterest();

        long oldBalance = profile.getBalance();
        profile.addBalance(amount);
        EconProfileUtils.updateEconProfile(profile);

        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            EconFeedUtil.sendBalanceAdjustment(ctx.getGuild().getId(), targetUserId, amount, reason);
        }

        ctx.respondE(String.format(
            "Balance adjusted for %s\n**Old Balance:** $%,.2f\n**Change:** $%,.2f\n**New Balance:** $%,.2f\n**Reason:** %s",
            ctx.getOptions("user").getAsUser().getAsMention(),
            oldBalance / 100.0,
            amount / 100.0,
            profile.getBalance() / 100.0,
            reason
        ));
    }

    @Override
    public String getName() {
        return "owner setbalance";
    }

    @Override
    public String getHelp() {
        return "Adjust a user's balance (Owner only)";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.USER, "user", "User to adjust balance for", true),
            new OptionData(OptionType.INTEGER, "amount", "Amount to add (can be negative)", true),
            new OptionData(OptionType.STRING, "reason", "Reason for adjustment", true)
        );
    }

    @Override
    public String category() {
        return "Owner";
    }
}


