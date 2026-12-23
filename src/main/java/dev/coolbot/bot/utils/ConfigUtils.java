package dev.coolbot.bot.utils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.BotConfig;
import dev.coolbot.bot.S3Config;

import java.io.*;

public class ConfigUtils {

    public static void loadConfig() {
        loadConfig("");
    }

    /**
     * Loads the configuration file for the bot.
     * If the configuration file does not exist, a new default configuration file is created and saved.
     *
     * @param bak - The backup file extension to load the configuration from (e.g. ".bak").
     */
    public static void loadConfig(String bak) {
        BotConfig config;
        String userHome = System.getProperty("user.home");
        String configPath = userHome + Bot.fileSep + "Documents" + Bot.fileSep + "CoolBot2" + Bot.fileSep + "coolbot.cfg" + bak;
        File botConfig = new File(configPath);
        if (!botConfig.exists()) {
            config = new BotConfig();
            config.restoreDefaultConfig();
            Bot.config = config;
            saveConfig();
        } else {
            try (Reader reader = new FileReader(botConfig)) {
                Gson gson = GsonUtils.getGson();
                config = gson.fromJson(reader, BotConfig.class);
            } catch (IOException e) {
                config = new BotConfig();
                config.restoreDefaultConfig();
            }
        }
        normalizeS3Config(config);
        Bot.config = config;
    }

    /** Gson skips field initializers; restore S3 defaults when region/endpoint/bucket were wiped. */
    private static void normalizeS3Config(BotConfig config) {
        if (config == null) {
            return;
        }
        S3Config s3 = config.getS3Config();
        config.setS3Config(s3 != null ? s3.withDefaults() : new S3Config());
    }

    /**
     * Saves the configuration file for the bot.
     * The configuration file is saved at the default location with an optional backup file extension.
     */
    public static void saveConfig() {
        saveConfig("");
    }

    /**
     * Saves the configuration file for the bot.
     * The configuration file is saved at the default location with an optional backup file extension.
     *
     * @param bak The backup file extension to save the configuration with (e.g. ".bak").
     */
    public static void saveConfig(String bak) {
        normalizeS3Config(Bot.config);
        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

        String userHome = System.getProperty("user.home");
        String configPath = userHome + Bot.fileSep + "Documents" + Bot.fileSep + "CoolBot2" + Bot.fileSep + "coolbot.cfg" + bak;
        File configFile = new File(configPath);
        try {
            writeConfig(gson, configFile);
        } catch (FileNotFoundException e) {
            FileUtils.createDirectories();
            try {
                writeConfig(gson, configFile);
            } catch (FileNotFoundException ex) {
                throw new RuntimeException(ex);
            }
        }
    }

    private static void writeConfig(Gson gson, File configFile) throws FileNotFoundException {
        try (PrintStream write = new PrintStream(configFile)) {
            write.print(gson.toJson(Bot.config));
        }
    }
}
