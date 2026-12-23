package dev.coolbot.bot.interactions.commands.game.starcitizen;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.ExhangEmbedRunnable;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class SCExecHangarPersistentCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        int events = 5;
        try {
            events = ctx.getOptions("events").getAsInt();
        } catch (Exception e){

        }
        EmbedBuilder builder = ExhangEmbedRunnable.createExhangEmbed(events);
        int finalEvents = events;

        ctx.getChannel().sendMessageEmbeds(builder.build()).setComponents(ActionRow.of(Button.primary("exhang_refresh", "Refresh"))).queue(message -> {
            ctx.getGuildConfig().putStorageItem("persistent-exhang", ctx.getChannel().getId() + ":" + message.getId(), String.valueOf(finalEvents)).updateSelf();
        });
        ctx.respondE("Sent!");

    }

    @Override
    public String getName() {
        return "persistentexhang";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "events", "The maximum number of events to return")
                .setMaxValue(60)
                .setMinValue(5));
    }

    @Override
    public String getHelp() {
        return "Get the status of the executive hangar, and update every 2 minutes";
    }

    @Override
    public String category() {
        return "Star Ctizen";
    }

}
