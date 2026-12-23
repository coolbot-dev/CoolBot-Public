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

public class PayCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String senderId = ctx.getUser().getId();
        String recipientId = ctx.getOptions("user").getAsUser().getId();
        long amount = ctx.getOptions("amount").getAsLong();
        
        if (amount <= 0) {
            ctx.respondE("Amount must be greater than 0.");
            return;
        }
        
        if (senderId.equals(recipientId)) {
            ctx.respondE("You cannot pay yourself.");
            return;
        }
        
        EconProfile senderProfile = EconProfileUtils.findEconProfileByID(senderId);
        EconProfile recipientProfile = EconProfileUtils.findEconProfileByID(recipientId);
        
        // Calculate interest before transaction
        senderProfile.calculateInterest();
        recipientProfile.calculateInterest();
        
        // Amount comes in as dollars from user, convert to cents
        long amountCents = amount * 100;
        
        // Check if sender has sufficient balance (cannot pay with negative balance)
        if (senderProfile.getBalance() < amountCents) {
            ctx.respondE(String.format("Insufficient balance. You have **$%.2f** but need **$%.2f** to pay.", 
                    senderProfile.getBalance() / 100.0, amountCents / 100.0));
            return;
        }
        
        // Transfer (amount is already in cents)
        senderProfile.subtractBalance(amountCents);
        recipientProfile.addBalance(amountCents);
        
        EconProfileUtils.updateEconProfile(senderProfile);
        EconProfileUtils.updateEconProfile(recipientProfile);
        
        // Send feed notification if in guild
        if (ctx.isFromGuild() && ctx.getGuild() != null) {
            EconFeedUtil.sendPayment(ctx.getGuild().getId(), senderId, recipientId, amount);
        }
        
        ctx.respondE(String.format("You paid **$%.2f** to %s.", amountCents / 100.0, ctx.getOptions("user").getAsUser().getAsMention()));
    }

    @Override
    public String getName() {
        return "gamble pay";
    }

    @Override
    public String getHelp() {
        return "Transfer money to another user";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
            new OptionData(OptionType.USER, "user", "User to pay", true),
            new OptionData(OptionType.INTEGER, "amount", "Amount to pay", true)
                .setMinValue(1)
        );
    }
}

