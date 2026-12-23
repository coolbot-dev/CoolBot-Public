package dev.coolbot.bot.interactions.commands.trollcommands;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DMSpamUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.DMSpam;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class DMSpamCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        if (!TrollPolicy.allowed(gc != null && gc.isTrollCommands(), ctx.getMember(), ctx.getOptions("user").getAsMember(), net.dv8tion.jda.api.Permission.MODERATE_MEMBERS)) {
            ctx.respond("DMSpam is disabled or this user is protected!");
            return;
        }


        int count = ctx.getOptions("amount").getAsInt();
        if (count > 50 || count < 1) {
            count = 1;
            ctx.respond("Count out of bounds (1-50), setting to 1!");
        }

        String dmMessage;
        try {
            dmMessage = ctx.getOptions("message").getAsString();
        } catch (NullPointerException e) {
            dmMessage = "DMSpam";
        }
        String GUID = UUID.randomUUID().toString();
        DMSpam spam = new DMSpam(ctx.getOptions("user").getAsUser().getId(), dmMessage, count, GUID);
        DMSpamUtils.addDmSpamToDB(spam);
        Bot.dmSpamManager.startSpam(GUID);

        ctx.respondE("Started DMSpam!");

    }

    @Override
    public List<OptionData> getOptions() {
        ArrayList<OptionData> optionData = new ArrayList<>();
        optionData.add(new OptionData(OptionType.USER, "user", "The user to ping", true));
        optionData.add(new OptionData(OptionType.INTEGER, "amount", "The amount of times to ping the user", true));
        optionData.add(new OptionData(OptionType.STRING, "message", "The message to send the user", false));
        return optionData;
    }

    @Override
    public String getName() {
        return "dmspam";
    }

    @Override
    public String getHelp() {
        return "DMs the user specified x amount of times with a message, max 50\nUsage: /dmspam <discordID> <amountToDM> <message> OR !dmspam cancel <UUID>";
    }
}
