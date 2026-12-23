package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.HashingUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.samstevens.totp.code.CodeGenerator;
import dev.samstevens.totp.code.CodeVerifier;
import dev.samstevens.totp.code.DefaultCodeGenerator;
import dev.samstevens.totp.code.DefaultCodeVerifier;
import dev.samstevens.totp.secret.DefaultSecretGenerator;
import dev.samstevens.totp.time.SystemTimeProvider;
import dev.samstevens.totp.time.TimeProvider;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.PrivateChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;

import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.utils.Log.logInfo;

public class ResetTOTPCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (!Bot.config.isPublicOnInternet) {
            ctx.respondE("This feature is not enabled.");
            return;
        }
        Member member = ctx.getMember();
        UserConfig userConfig = UsersUtils.findUserByID(member.getId());
        String secret = new DefaultSecretGenerator().generate();
        userConfig.setTOTPSecret(secret);
        userConfig.setTempTOTPSalt(HashingUtil.getNextSalt());
        UsersUtils.updateUserByConfigObject(userConfig);
        ctx.respondE("Sending a DM!");

        PrivateChannel directMessage = ctx.getMember().getUser().openPrivateChannel().complete();
        directMessage.sendMessage("Your TOTP code has been reset, please go to " + Bot.config.apiURL + "/users/totp/" + userConfig.getUserID() + "/" + userConfig.getTempTOTPSalt() + " to view your new QR code." +
                "\nRespond with the code your authenticator app generates here within 5 minutes to complete the process." +
                "\nThe QR code will not be displayed again after confirmation").queue((message -> {
            Bot.waiter.waitForEvent(MessageReceivedEvent.class,
                    (e) -> e.getAuthor().equals(ctx.getAuthor()) && e.getChannel().getId().equals(directMessage.getId()),
                    (e) -> {
                        TimeProvider timeProvider = new SystemTimeProvider();
                        CodeGenerator codeGenerator = new DefaultCodeGenerator();
                        CodeVerifier verifier = new DefaultCodeVerifier(codeGenerator, timeProvider);
                        boolean valid = verifier.isValidCode(secret, e.getMessage().getContentRaw());
                        if (valid) {
                            directMessage.sendMessage("New code confirmed!").queue();
                            logInfo("New TOTP code confirmed for " + ctx.getMember().getId());
                        } else {
                            directMessage.sendMessage("That code is not valid! Please restart from `/reset-mfa`").queue();
                            userConfig.setTOTPSecret("");
                            userConfig.setTempTOTPSalt("");
                        }
                        userConfig.setTempTOTPSalt("");
                        UsersUtils.updateUserByConfigObject(userConfig);
                    },
                    5L, TimeUnit.MINUTES,
                    () -> {
                        directMessage.sendMessage("Timed out, TOTP secret cleared!").queue();
                        userConfig.setTOTPSecret("");
                        userConfig.setTempTOTPSalt("");
                        UsersUtils.updateUserByConfigObject(userConfig);
                    });
        }));


    }

    @Override
    public String getName() {
        return "reset-mfa";
    }

    @Override
    public String category() {
        return "Misc";
    }

    @Override
    public String getHelp() {
        return "Resets the shared TOTP secret between the user and the bot\nUsage: /reset-mfa";
    }
}
