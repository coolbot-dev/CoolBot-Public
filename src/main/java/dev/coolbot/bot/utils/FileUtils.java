package dev.coolbot.bot.utils;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.coolbot.bot.Bot;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

import static dev.coolbot.bot.utils.Log.logInfo;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public final class FileUtils {

    /**
     * Returns the most recently modified file in the given directory that contains the specified name.
     *
     * @param directoryFilePath the path to the directory
     * @param name              the name to search for
     * @return the most recently modified file that contains the specified name, or null if no matching file is found
     */
    public static File getLastModified(String directoryFilePath, String name) {
        File directory = new File(directoryFilePath);
        File[] files = directory.listFiles(File::isFile);
        long lastModifiedTime = Long.MIN_VALUE;
        File chosenFile = null;

        if (files != null) {
            for (File file : files) {
                if (file.lastModified() > lastModifiedTime && file.getName().contains(name)) {
                    chosenFile = file;
                    lastModifiedTime = file.lastModified();
                }
            }
        }
        return chosenFile;
    }

    /**
     * Returns a File object with the given fileName by appending it to the directory path obtained from Bot.config.getDirectory().
     * The resulting file path is directory + Bot.fileSep + fileName.
     *
     * @param fileName the name of the file
     * @return a File object representing the file with the given fileName
     */
    public static File getFile(String fileName) {
        String directory = Bot.config.getDirectory();
        return new File(directory + Bot.fileSep + fileName);
    }

    /**
     * Writes the provided data as a JSON string to a file with the specified fileName.
     * The file is created in the directory obtained from Bot.config.getDirectory().
     *
     * @param fileName the name of the file to be written
     * @param data     an array of objects to be converted to JSON
     * @return true if the data was successfully written to the file, false otherwise
     */
    public static boolean writeToJson(String fileName, Object... data) {
        try {
            String directory = Bot.config.getDirectory();
            File file = new File(directory + Bot.fileSep + fileName);

            PrintStream write = null;
            try {
                file.createNewFile();
                write = new PrintStream(file);

            } catch (Exception e) {
                Log.logStackTrace(e);
                return false;
            }
            Gson gson = new GsonBuilder().serializeNulls().setPrettyPrinting().setLenient().serializeSpecialFloatingPointValues().create();
            write.print(gson.toJson(data));
            write.close();
            return true;
        } catch (Exception e){
            logStackTrace(e);
            return false;
        }

    }

    /**
     * Writes the provided data as a string to a file with the specified fileName.
     * The file is created in the directory obtained from Bot.config.getDirectory().
     *
     * @param fileName the name of the file to be written
     * @param data     the data to be written to the file as a string
     * @return a File object representing the file that was written, or null if an error occurred
     */
    public static File writeToStr(String fileName, String data) {
        String directory = Bot.config.getDirectory();
        File file = new File(directory + Bot.fileSep + fileName);

        PrintStream write = null;
        try {
            file.createNewFile();
            write = new PrintStream(file);

        } catch (Exception e) {
            Log.logStackTrace(e);
            return null;
        }
        write.print(data);
        write.close();
        return file;
    }

    /**
     * Writes the provided data as a JSON string to a file with the specified fileName.
     * The file is created in the directory obtained from Bot.config.getDirectory().
     *
     * @param fileName the name of the file to be written
     * @param dir      the directory where the file should be created
     * @param data     an array of objects to be converted to JSON
     * @return true if the data was successfully written to the file, false otherwise
     */
    public static boolean writeToJson(String fileName, String dir, Object... data) {
        String directory = Bot.config.getDirectory();
        File file = new File(directory + Bot.fileSep + dir + Bot.fileSep + fileName);

        PrintStream write = null;
        try {
            file.createNewFile();
            write = new PrintStream(file);

        } catch (Exception e) {
            Log.logStackTrace(e);
            return false;
        }
        Gson gson = new GsonBuilder().serializeNulls().setPrettyPrinting().setLenient().serializeSpecialFloatingPointValues().create();
        write.print(gson.toJson(data));
        write.close();
        return true;
    }

    /**
     * Creates directories for various file storage locations used by the bot.
     * If the directory path is not specified in the configuration, a default directory path is used.
     */
    public static void createDirectories() {
        String directory;
        try {
            directory = Bot.config.getDirectory();
        } catch (NullPointerException e) {
            directory = System.getProperty("user.home") + Bot.fileSep + "CoolBot2";
        }

        try {
            Files.createDirectories(Paths.get(directory));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Emotes"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Warframe"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Clips"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Logs"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Spotify"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "MiscLongMessages"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "GPTLogs"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Assets"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Assets" + Bot.fileSep + "Spotify"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Assets" + Bot.fileSep + "Dalle"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Assets" + Bot.fileSep + "Roster"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "DBTransactions"));
            Files.createDirectories(Paths.get(directory + Bot.fileSep + "Tickets"));

        } catch (IOException e) {
            System.err.println("[CoolBot config] Failed to create config directories: " + e.getMessage());
        }
    }

    /**
     * Deletes all the files in the "Clips" directory.
     */
    public static void purgeClips() {
        File directory = new File(Bot.config.getDirectory() + Bot.fileSep + "Clips");
        File[] files = directory.listFiles(File::isFile);
        for (File f : files) {
            f.delete();
            logInfo("Clip: " + f.getName() + " deleted!");
        }
    }

    public static void cleanDirectory(String dire, int max){
        String directory = Bot.config.getDirectory();
        File dir = new File(directory + Bot.fileSep + dire);
        File[] files = dir.listFiles(File::isFile);
        if(files == null){
            return;
        }


        if(files.length < max){
            return;
        }
        // Sort files by last modified time in descending order (newest first)
        // Use a more robust comparator to avoid "Comparison method violates its general contract" error
        Arrays.sort(files, (f1, f2) -> {
            long time1 = f1.lastModified();
            long time2 = f2.lastModified();
            // Handle equal timestamps by comparing file names for consistent ordering
            if (time1 == time2) {
                return f2.getName().compareTo(f1.getName());
            }
            return Long.compare(time2, time1); // Descending order
        });
        int count = 0;
        for (File file : files) {
            count++;
            if(count >= max){
                file.delete();
            }
        }

    }
}
