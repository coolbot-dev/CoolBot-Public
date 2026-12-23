package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.services.guildtransfer.GuildExportJob;
import dev.coolbot.bot.services.guildtransfer.GuildExportJobStore;
import dev.coolbot.bot.services.guildtransfer.GuildFullExportService;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Discord guild-owner-only full data export.
 */
public class GuildDataExportCommand extends CommandBase {

    private static final ScheduledExecutorService POLLER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "guild-export-poller");
        t.setDaemon(true);
        return t;
    });

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Member member = ctx.getMember();
        if (member == null || !member.isOwner()) {
            ctx.respondE("Only the Discord server owner can export guild data.");
            return;
        }

        String passphrase = ctx.getOptions("passphrase").getAsString();
        String confirm = ctx.getOptions("confirm").getAsString();
        if (!"EXPORT".equalsIgnoreCase(confirm)) {
            ctx.respondE("Type `EXPORT` in the confirm field to start the export.");
            return;
        }
        if (passphrase.length() < 8) {
            ctx.respondE("Passphrase must be at least 8 characters.");
            return;
        }

        String guildId = ctx.getGuild().getId();
        GuildExportJob job = GuildFullExportService.getInstance()
                .startExport(guildId, ctx.getUser().getId(), passphrase.toCharArray());

        ctx.respondE("Export started. This may take several minutes for large servers. I'll send a download link when it's ready.");

        POLLER.schedule(() -> pollJob(ctx, job.jobId(), 0), 5, TimeUnit.SECONDS);
    }

    private void pollJob(SlashCommandContext ctx, String jobId, int attempt) {
        GuildExportJob job = GuildExportJobStore.getInstance().find(jobId).orElse(null);
        if (job == null) {
            notifyUser(ctx, "Export failed: job not found.");
            return;
        }

        if (job.status() == GuildExportJob.Status.COMPLETED) {
            String apiBase = Bot.config != null ? Bot.config.apiURL : "https://api.coolbot.dev";
            String url = apiBase + "/api/v1/guild-export/download/" + job.downloadToken();
            notifyUser(ctx,
                    "Your guild export is ready.\n"
                            + "Download (one-time link, expires in 1 hour):\n" + url + "\n"
                            + "Import this file from the owner dashboard on your self-hosted CoolBot instance.");
            return;
        }

        if (job.status() == GuildExportJob.Status.FAILED) {
            notifyUser(ctx, "Export failed: " + (job.error() != null ? job.error() : "unknown error"));
            return;
        }

        if (attempt >= 720) {
            notifyUser(ctx, "Export is taking longer than expected. Check the owner dashboard for status.");
            return;
        }

        POLLER.schedule(() -> pollJob(ctx, jobId, attempt + 1), 5, TimeUnit.SECONDS);
    }

    private void notifyUser(SlashCommandContext ctx, String message) {
        ctx.getUser().openPrivateChannel()
                .flatMap(channel -> channel.sendMessage(message))
                .queue(success -> {}, failure -> {
                    ctx.getChannel().sendMessage(ctx.getUser().getAsMention() + " " + message).queue();
                });
    }

    @Override
    public String getName() {
        return "guilddata export";
    }

    @Override
    public String getHelp() {
        return "Export all CoolBot data for this server (guild owner only)";
    }

    @Override
    public String category() {
        return "Guild";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(
                new OptionData(OptionType.STRING, "passphrase", "Encryption passphrase (min 8 chars)", true),
                new OptionData(OptionType.STRING, "confirm", "Type EXPORT to confirm", true)
                        .addChoice("EXPORT", "EXPORT")
        );
    }
}
