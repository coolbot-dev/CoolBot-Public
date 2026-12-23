package dev.coolbot.bot.interactions.commands.warframe;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.wf.WarframeAPI;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

import static dev.coolbot.bot.utils.EmbedUtils.getBPbuilder;

public class FissureCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        WarframeAPI wfAPI = new WarframeAPI();
        String tier = ctx.getOptions("tier").getAsString();
        List<MessageEmbed> voidFissures = WarframeAPI.getVoidFissures(tier);

        if (voidFissures.isEmpty()) {
            ctx.reply("There are no active fissures for tier `" + tier + "`");
            return;
        }

        ButtonEmbedPaginator.Builder pbuilder = getBPbuilder();
        pbuilder.addItems(voidFissures);
        ctx.getEvent().reply("Currently active Void Fissures").queue(e -> e.retrieveOriginal().queue(message -> {
            pbuilder.build().paginate(message, 1);
        }));
    }

    @Override
    public String getName() {
        return "wf fissure";
    }

    @Override
    public String getHelp() {
        return "Returns the current void fissures/storms\nUsage: /fissure <tier>";
    }

    @Override
    public String category() {
        return "Warframe";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "tier", "The tier of the fissure", true)
                .addChoice("Lith", "Lith")
                .addChoice("Meso", "Meso")
                .addChoice("Neo", "Neo")
                .addChoice("Axi", "Axi")
                .addChoice("Requiem", "Requiem"));
    }

}
