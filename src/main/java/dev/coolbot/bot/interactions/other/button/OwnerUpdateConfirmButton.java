package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.UpdateUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Handles the "Do update" button sent to the owner when the update webhook finds a newer build on S3.
 * Button custom id: owner_update_confirm_2.56.3 (version 2.x.x). S3 objects are CoolBot2-2.x.x.jar.
 */
public class OwnerUpdateConfirmButton implements IButtonInteraction {

    private static final String PREFIX = "owner_update_confirm_";

    @Override
    public void handle(ButtonInteractionContext ctx) {
        if (!ctx.getAuthorId().equals(Bot.config.getOwnerID())) {
            ctx.respond("Only the bot owner can use this button.", true);
            return;
        }
        String id = ctx.getId();
        if (id == null || !id.startsWith(PREFIX)) {
            ctx.respond("Invalid button.", true);
            return;
        }
        String versionDisplay = id.substring(PREFIX.length());
        if (versionDisplay.isEmpty()) {
            ctx.respond("Missing version in button.", true);
            return;
        }
        // UpdateUtils and S3 use "2-2.56.3" so JAR is CoolBot2-2.56.3.jar
        String version = "2-" + versionDisplay;

        ctx.getEvent().getHook().sendMessage("Starting update to " + versionDisplay + "...").setEphemeral(true).queue(msg -> {
            Bot.scheduler.execute(() -> runUpdate(ctx, version, versionDisplay));
        });
    }

    private void runUpdate(ButtonInteractionContext ctx, String version, String versionDisplay) {
        try {
            Path loc = Path.of("CoolBot" + version + ".jar");
            java.io.File skipDownloadFile = new java.io.File(System.getProperty("user.dir"), "CB_SKIP_UPDATE_DOWNLOAD");
            boolean skipDownload = Files.exists(skipDownloadFile.toPath()) && Files.exists(loc);

            if (!skipDownload) {
                if (Files.exists(loc)) {
                    try {
                        Files.delete(loc);
                    } catch (IOException e) {
                        Log.logStackTrace(e);
                        ctx.getEvent().getHook().sendMessage("Error deleting old JAR.").setEphemeral(true).queue();
                        return;
                    }
                }
                if (!UpdateUtils.downloadUpdatedJAR(version)) {
                    ctx.getEvent().getHook().sendMessage("Failed to download update JAR.").setEphemeral(true).queue();
                    return;
                }
            }
            if (Files.exists(Path.of("CoolBot-Updater.jar"))) {
                try {
                    Files.delete(Path.of("CoolBot-Updater.jar"));
                } catch (IOException e) {
                    Log.logStackTrace(e);
                }
            }
            if (!Files.exists(loc)) {
                ctx.getEvent().getHook().sendMessage("Update JAR not found after download.").setEphemeral(true).queue();
                return;
            }
            if (!UpdateUtils.downloadUpdaterJAR()) {
                ctx.getEvent().getHook().sendMessage("Failed to download updater JAR.").setEphemeral(true).queue();
                return;
            }
            ctx.getEvent().getHook().sendMessage("Shutting down and restarting...").setEphemeral(true).queue(success -> {
                UpdateUtils.doUpdate(version);
            });
        } catch (Exception e) {
            Log.logStackTrace(e);
            try {
                ctx.getEvent().getHook().sendMessage("Error during update: " + e.getMessage()).setEphemeral(true).queue();
            } catch (Exception ignored) {}
        }
    }

    @Override
    public String getName() {
        return "owner_update_confirm";
    }

    @Override
    public boolean canDefer() {
        return true;
    }
}
