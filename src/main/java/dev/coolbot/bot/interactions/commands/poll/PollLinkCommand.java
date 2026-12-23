package dev.coolbot.bot.interactions.commands.poll;

import dev.coolbot.bot.db.dbutils.PollUtils;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class PollLinkCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String pollId = ctx.getOptions("pollid").getAsString();
        Optional<Poll> opt = PollUtils.findPollByID(pollId);
        if (opt.isEmpty()) {
            ctx.respondE("Poll not found: " + pollId);
            return;
        }
        Poll template = opt.get();
        if (template.getState() != Poll.State.TEMPLATE) {
            ctx.respondE("Only poll templates can be linked. This poll is not a template.");
            return;
        }
        if (!template.getGuildID().equals(ctx.getGuild().getId())) {
            ctx.respondE("This poll belongs to another server.");
            return;
        }
        if (!PollChecks.canManage(ctx, template)) {
            ctx.respondE("You don't have permission to link this poll.");
            return;
        }

        try {
            Poll instance = cloneTemplateToInstance(template);
            instance.setChannelID(ctx.getChannel().getId());

            TextChannel channel = ctx.getChannel().asTextChannel();
            channel.sendMessage("").useComponentsV2().setComponents(instance.asContainer()).queue(msg -> {
                instance.setMessageID(msg.getId());
                instance.updateSelf();
            });

            ctx.respondE("Poll linked! Refresh the dashboard to see it.");
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respondE("Failed to link poll: " + e.getMessage());
        }
    }

    private Poll cloneTemplateToInstance(Poll template) {
        String json = dev.coolbot.bot.utils.GsonUtils.getGson().toJson(template);
        Poll instance = dev.coolbot.bot.utils.GsonUtils.getGson().fromJson(json, Poll.class);
        instance.setSnowflakeID(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        instance.setState(Poll.State.INSTANCE);
        instance.setParentTemplateId(template.getSnowflakeID());
        instance.setChannelID(null);
        instance.setMessageID(null);
        instance.getChoices().values().forEach(c -> c.setVoterIds(new java.util.HashSet<>()));
        return instance;
    }

    @Override
    public String getName() {
        return "poll link";
    }

    @Override
    public String getHelp() {
        return "Link a poll template to this channel";
    }

    @Override
    public String category() {
        return "Poll";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "pollid", "The ID of the poll template to link", true));
    }
}
