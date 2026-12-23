package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.db.dbutils.VCManUserDefaultsUtils;
import dev.coolbot.bot.db.objects.VCManUserDefaults;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCDefaultLimitCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCManUserDefaults defaults = VCManUserDefaultsUtils.getOrCreateDefaults(ctx.getGuild().getId(), ctx.getUser().getId());
        OptionMapping limitOption = ctx.getOptions("limit");
        if (limitOption == null) {
            defaults.setDefaultLimit(null);
            VCManUserDefaultsUtils.saveDefaults(defaults);
            ctx.respondE("Cleared your default voice channel limit.");
            return;
        }

        int limit = limitOption.getAsInt();
        defaults.setDefaultLimit(limit);
        VCManUserDefaultsUtils.saveDefaults(defaults);
        ctx.respondE(limit == 0
            ? "Your temporary voice channels will now be unlimited by default."
            : "Set your default voice channel limit to `" + limit + "`.");
    }

    @Override
    public String getName() {
        return "vc defaultlimit";
    }

    @Override
    public String getHelp() {
        return "Set your default temporary voice channel user limit. Omit the limit to clear it.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.INTEGER, "limit", "0 for unlimited, otherwise 1-99. Omit to clear it.", false)
            .setMinValue(0)
            .setMaxValue(99));
    }
}
