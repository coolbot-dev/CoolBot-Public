package dev.coolbot.bot.interactions.commands.game.starcitizen;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.ExhangEmbedRunnable;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class SCExecHangarCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        int events = 5;
        try {
            events = ctx.getOptions("events").getAsInt();
        } catch (Exception e){

        }
        EmbedBuilder builder = ExhangEmbedRunnable.createExhangEmbed(events);
        ctx.getEvent().replyEmbeds(builder.build()).setComponents(ActionRow.of(Button.primary("exhang_refresh", "Refresh"), EmbedUtils.delBtn(ctx.getAuthorId()))).queue();

    }

    @Override
    public String getName() {
        return "exhang";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "events", "The maximum number of events to return")
                .setMaxValue(60)
                .setMinValue(5));
    }

    @Override
    public String getHelp() {
        return "Get the current status of the Executive Hangar";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public String category() {
        return "Star Ctizen";
    }
}
