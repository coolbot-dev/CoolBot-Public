package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.db.dbutils.VCManUserDefaultsUtils;
import dev.coolbot.bot.db.objects.VCManUserDefaults;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCDefaultNameCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCManUserDefaults defaults = VCManUserDefaultsUtils.getOrCreateDefaults(ctx.getGuild().getId(), ctx.getUser().getId());
        OptionMapping nameOption = ctx.getOptions("name");
        if (nameOption == null) {
            defaults.setDefaultName(null);
            VCManUserDefaultsUtils.saveDefaults(defaults);
            ctx.respondE("Cleared your default voice channel name.");
            return;
        }

        String rawName = nameOption.getAsString().trim();
        String name = rawName.length() > 100 ? rawName.substring(0, 100) : rawName;
        defaults.setDefaultName(name);
        VCManUserDefaultsUtils.saveDefaults(defaults);
        ctx.respondE("Set your default voice channel name to `" + name + "`.");
    }

    @Override
    public String getName() {
        return "vc defaultname";
    }

    @Override
    public String getHelp() {
        return "Set your default temporary voice channel name. Omit the name to clear it.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "name", "Default name. Omit to clear it.", false)
            .setMinLength(1)
            .setMaxLength(100));
    }
}
