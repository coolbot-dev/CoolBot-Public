package dev.coolbot.bot.interactions.commands.owner;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.UpdateUtils;
import dev.coolbot.bot.utils.VersionUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class BotUpdateCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        ctx.getEvent().deferReply(true).queue();
        String vString = ctx.getOptions("version").getAsString();
        String version = "2-" + vString;

        String substring = VersionUtils.getCoreVersion();
        String[] bVerSplit = substring.split("\\.");
        String[] uVerSplit = vString.split("\\.");


        boolean force = false;
        try{
            force = ctx.getOptions("force").getAsBoolean();
        } catch (Exception ignored){}

        int i = compareVersions(uVerSplit, bVerSplit);
        if(force){
            i = 2;
        }

        if(i == -1){
            ctx.respondE("Are you sure you want to upgrade? The new version is older than the current version\nCurrent: "  + substring + "\nNew: " + vString);
            return;
        }
        if(i == 0){
            ctx.respondE("Are you sure you want to upgrade? The new version is the same as the current version\nCurrent: "  + substring + "\nNew: " + vString);
            return;
        }



        Path loc = Path.of("CoolBot" + version + ".jar");
        
        // Check if CB_SKIP_UPDATE_DOWNLOAD file exists (for testing)
        // If file exists and JAR exists, skip download
        java.io.File skipDownloadFile = new java.io.File(System.getProperty("user.dir"), "CB_SKIP_UPDATE_DOWNLOAD");
        Log.logInfo("Checking for CB_SKIP_UPDATE_DOWNLOAD file at: " + skipDownloadFile.getAbsolutePath());
        Log.logInfo("CB_SKIP_UPDATE_DOWNLOAD file exists: " + skipDownloadFile.exists());
        Log.logInfo("Versioned JAR exists: " + Files.exists(loc));
        
        boolean skipDownload = false;
        if (Files.exists(skipDownloadFile.toPath()) && Files.exists(loc)) {
            Log.logInfo("CB_SKIP_UPDATE_DOWNLOAD file found and versioned JAR already exists (" + loc.getFileName() + ") - skipping download (TESTING MODE)");
            skipDownload = true;
        } else if (Files.exists(skipDownloadFile.toPath()) && !Files.exists(loc)) {
            Log.logInfo("CB_SKIP_UPDATE_DOWNLOAD file found but versioned JAR doesn't exist - will download");
        }
        
        boolean downloadUpdatedJAR = true; // Default to true if skipping
        if (!skipDownload) {
            if (Files.exists(loc)) {
                try {
                    Files.delete(loc);
                } catch (IOException e) {
                    Log.logStackTrace(e);
                    ctx.getEvent().getHook().sendMessage("There was an error!").queue();
                    return;
                }
            }
            Log.logInfo("Starting download of new version jar");
            downloadUpdatedJAR = UpdateUtils.downloadUpdatedJAR(version);
        } else {
            Log.logInfo("Skipped download (TESTING MODE - CB_SKIP_UPDATE_DOWNLOAD file present)");
        }
        if (Files.exists(Path.of("CoolBot-Updater.jar"))) {
            try {
                Files.delete(Path.of("CoolBot-Updater.jar"));
            } catch (IOException e) {
                Log.logStackTrace(e);
                ctx.getEvent().getHook().sendMessage("There was an error!").queue();
                return;
            }
        }
        Log.logInfo("Finished download of new version jar");
        if (!Files.exists(loc)) {
            ctx.getEvent().getHook().sendMessage("There was an error downloading the update!").queue();
            return;
        }
        Log.logInfo("Starting download of updater jar");
        boolean downloadUpdaterJAR = UpdateUtils.downloadUpdaterJAR();
        Log.logInfo("Finished download of updater jar");
        Log.logInfo("Doing update");
        if (downloadUpdatedJAR && downloadUpdaterJAR) {
            ctx.getEvent().getHook().sendMessage("Shutting down JDA and restarting... ").queue();
            UpdateUtils.doUpdate(version);
        } else {
            ctx.getEvent().getHook().sendMessage("There was an error! Canceling update!").queue();
        }

    }

    @Override
    public String getName() {
        return "owner update";
    }

    @Override
    public String getHelp() {
        return "Downloads the specified version from s3.coolbot.dev endpoint and updates the bot to that version. \nUsage: /bot update version:version";
    }

    @Override
    public String category() {
        return "Owner";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "version", "The version to update (or downgrade) to, major.minor.revision format", true), new OptionData(OptionType.BOOLEAN, "force", "Force the upgrade"));
    }

    public static int compareVersions(String[] v1Parts, String[] v2Parts) {

        int maxLength = Math.max(v1Parts.length, v2Parts.length);

        for (int i = 0; i < maxLength; i++) {
            int v1Part = i < v1Parts.length ? Integer.parseInt(v1Parts[i]) : 0;
            int v2Part = i < v2Parts.length ? Integer.parseInt(v2Parts[i]) : 0;

            if (v1Part < v2Part) return -1;
            if (v1Part > v2Part) return 1;
        }

        return 0; // versions are equal
    }

}
