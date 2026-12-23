package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import java.io.File;
import java.net.URISyntaxException;
import java.security.CodeSource;

/**
 * Utility class for finding the current JAR file.
 */
public class JarUtils {
    
    /**
     * Gets the JAR file that the current process is running from.
     * @return The JAR file, or null if not found or not running from a JAR
     */
    public static File getCurrentJarFile() {
        try {
            CodeSource codeSource = Bot.class.getProtectionDomain().getCodeSource();
            if (codeSource != null) {
                File jarFile = new File(codeSource.getLocation().toURI().getPath());
                if (jarFile.exists() && jarFile.getName().endsWith(".jar")) {
                    return jarFile;
                }
            }
        } catch (URISyntaxException e) {
            Log.debug("Could not determine JAR file location: " + e.getMessage());
        } catch (Exception e) {
            Log.debug("Error getting JAR file: " + e.getMessage());
        }
        return null;
    }
    
    /**
     * Gets the JAR file name that the current process is running from.
     * Falls back to "CoolBot.jar" if not found.
     * @return The JAR file name
     */
    public static String getCurrentJarFileName() {
        File jarFile = getCurrentJarFile();
        if (jarFile != null) {
            return jarFile.getName();
        }
        // Fallback to default
        return "CoolBot.jar";
    }
}

