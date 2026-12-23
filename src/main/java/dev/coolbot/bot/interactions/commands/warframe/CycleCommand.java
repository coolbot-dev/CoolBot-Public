package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.*;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.wf.WarframeUtil;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.IOException;
import java.util.List;

public class CycleCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        super.handle(ctx);

        String place = ctx.getOptions("place").getAsString();
        String response = null;
        try {
            response = WarframeUtil.doRequest(String.format("https://api.warframestat.us/pc/%s", place));
        } catch (IOException e) {
            Log.logStackTrace(e);
            ctx.respondEmbed(EmbedUtils.error(e), true);
            return;
        }
        GenericCycle cycle = null;
        switch (place) {
            case "cetusCycle" -> cycle = GsonUtils.fromJson(response, CetusCycle.class);
            case "vallisCycle" -> cycle = GsonUtils.fromJson(response, VallisCycle.class);
            case "cambionCycle" -> cycle = GsonUtils.fromJson(response, CambionCycle.class);
            case "earthCycle" -> cycle = GsonUtils.fromJson(response, EarthCycle.class);
        }
        if (cycle == null) {
            ctx.respondEmbed(EmbedUtils.error(new CommandFailedExecutionException("Response could not be mapped to cycle object")));
            return;
        }
        ctx.respondEmbed(cycle.asEmbed());
    }

    @Override
    public String getName() {
        return "wf cycle";
    }

    @Override
    public String getHelp() {
        return "Get the cycle for a Warframe place";
    }

    @Override
    public String category() {
        return "Warframe";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "place", "The place to get the cycle for", true)
                .addChoice("Plains of Eidolon", "cetusCycle")
                .addChoice("Orb Vallis", "vallisCycle")
                .addChoice("Cambion Drift", "cambionCycle")
                .addChoice("Earth", "earthCycle"));
    }
}
