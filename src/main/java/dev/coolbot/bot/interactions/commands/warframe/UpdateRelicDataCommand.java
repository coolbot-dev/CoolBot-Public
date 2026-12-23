package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.File;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static dev.coolbot.bot.utils.Log.error;

public class UpdateRelicDataCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        CompletableFuture<File> future = ctx.getOptions("attachment").getAsAttachment().getProxy().downloadToFile(new File(Bot.config.getDirectory() + Bot.fileSep + "Warframe" + Bot.fileSep + "unvaulted.json"));
        future.exceptionally(error -> { // handle possible errors
            error(error.toString());
            return null;
        });
        ctx.respond("Uploaded data saved as `unvaulted.json`!");
    }

    @Override
    public String getName() {
        return "wf updaterelics";
    }

    @Override
    public String getHelp() {
        return "Uploads the attached file to be used when determining if a relic is vaulted or not\nUsage: /updaterelics";
    }

    @Override
    public String category() {
        return "Warframe";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.ATTACHMENT, "attachemnt", "The JSON file of unvaulted relics", true));
    }
}
