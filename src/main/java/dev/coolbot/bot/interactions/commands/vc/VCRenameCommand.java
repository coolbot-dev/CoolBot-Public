package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCRenameCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        VCCommandSupport.ManagedChannelContext context = requireManagedChannel(ctx);
        if (!requireManageAccess(ctx, context)) {
            return;
        }

        long now = System.currentTimeMillis();
        long lastRenameAtMs = context.managedChannel().getLastRenameAtMs();
        long cooldownMs = VCCommandSupport.RENAME_COOLDOWN_SECONDS * 1000L;
        if (lastRenameAtMs > 0 && now - lastRenameAtMs < cooldownMs) {
            long remainingSeconds = (cooldownMs - (now - lastRenameAtMs) + 999) / 1000;
            ctx.respondE("Rename is on cooldown for this channel. Try again in `" + remainingSeconds + "s`.");
            return;
        }

        String rawName = ctx.getOptions("name").getAsString().trim();
        String newName = rawName.length() > 100 ? rawName.substring(0, 100) : rawName;
        context.managedChannel().setName(newName).setCustomName(true).setLastRenameAtMs(now).updateSelf();
        context.channel().getManager()
            .setName(newName)
            .reason(VCCommandSupport.auditReason(ctx, "rename"))
            .queue();
        VCCommandSupport.logCommandEvent(ctx, context, "rename", "New name: `" + newName + "`");
        ctx.respondE("Renamed your voice channel to `" + newName + "`.");
    }

    @Override
    public String getName() {
        return "vc rename";
    }

    @Override
    public String getHelp() {
        return "Rename your temporary voice channel.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "name", "The new voice channel name", true)
            .setMinLength(1)
            .setMaxLength(100));
    }
}
