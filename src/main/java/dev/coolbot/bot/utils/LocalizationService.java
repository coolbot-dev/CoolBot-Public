package dev.coolbot.bot.utils;

import dev.coolbot.bot.db.dbutils.LocalizationUtils;
import dev.coolbot.bot.db.objects.LocalizationEntry;

/**
 * Service for localizing Star Citizen item and vehicle names.
 * Checks database first, then falls back to file cache, then returns original key if not found.
 */
public class LocalizationService {
    private static final SCItemCache fileCache = SCItemCache.getInstance();
    
    /**
     * Gets the localized weapon name.
     * Priority: 1) Database override, 2) File cache, 3) Original key (no cleaning)
     * 
     * @param key The internal weapon key (may or may not have "item_Name" prefix)
     * @return Localized weapon name or original key if not found
     */
    public static String getWeaponName(String key) {
        if (key == null || key.isEmpty()) {
            return "Unknown Weapon";
        }
        
        if (key.equals("Player")) {
            return "On Foot";
        }
        
        // 1. Check MongoDB localization collection (user submissions and overrides)
        LocalizationEntry dbEntry = LocalizationUtils.findByKey(key, "weapon");
        if (dbEntry != null) {
            return dbEntry.getValue();
        }
        
        // Also try with item_Name prefix if not already present
        if (!key.startsWith("item_Name")) {
            dbEntry = LocalizationUtils.findByKey("item_Name" + key, "weapon");
            if (dbEntry != null) {
                return dbEntry.getValue();
            }
        }
        
        // 2. Try file cache with variations
        String fileValue = tryFileCache(key);
        if (fileValue != null) {
            return fileValue;
        }
        
        // 3. Return original key if not found
        return key;
    }
    
    /**
     * Gets the localized vehicle name.
     * Priority: 1) Database override, 2) File cache, 3) Original key (no cleaning)
     * 
     * @param key The internal vehicle key (may or may not have "vehicle_Name" prefix)
     * @return Localized vehicle name or original key if not found
     */
    public static String getVehicleName(String key) {
        if (key == null || key.isEmpty()) {
            return "Unknown Ship";
        }
        
        if (key.equals("Player")) {
            return "On Foot";
        }
        
        // 1. Check MongoDB localization collection
        LocalizationEntry dbEntry = LocalizationUtils.findByKey(key, "vehicle");
        if (dbEntry != null) {
            return dbEntry.getValue();
        }
        
        // Also try with vehicle_Name prefix if not already present
        if (!key.startsWith("vehicle_Name")) {
            dbEntry = LocalizationUtils.findByKey("vehicle_Name" + key, "vehicle");
            if (dbEntry != null) {
                return dbEntry.getValue();
            }
        }
        
        // 2. Try file cache with variations
        String fileValue = tryVehicleFileCache(key);
        if (fileValue != null) {
            return fileValue;
        }
        
        // 3. Return original key if not found
        return key;
    }
    
    /**
     * Tries to find a weapon in the file cache with various prefixes and suffixes
     */
    private static String tryFileCache(String key) {
        // Try direct lookup
        String value = fileCache.getProperty(key);
        if (value != null) {
            return value;
        }
        
        // Try with item_Name prefix
        if (!key.startsWith("item_Name")) {
            value = fileCache.getProperty("item_Name" + key);
            if (value != null) {
                return value;
            }
        }
        
        // Try with _01 suffix (common pattern in SC files)
        value = fileCache.getProperty(key + "_01");
        if (value != null) {
            return value;
        }
        
        // Try with item_Name prefix and _01 suffix
        if (!key.startsWith("item_Name")) {
            value = fileCache.getProperty("item_Name" + key + "_01");
            if (value != null) {
                return value;
            }
        }
        
        // Try with 01 suffix (no underscore)
        value = fileCache.getProperty(key + "01");
        if (value != null) {
            return value;
        }
        
        // Try with item_Name prefix and 01 suffix
        if (!key.startsWith("item_Name")) {
            value = fileCache.getProperty("item_Name" + key + "01");
            if (value != null) {
                return value;
            }
        }
        
        return null;
    }
    
    /**
     * Tries to find a vehicle in the file cache with various prefixes
     */
    private static String tryVehicleFileCache(String key) {
        // Try direct lookup
        String value = fileCache.getProperty(key);
        if (value != null) {
            return value;
        }
        
        // Try with vehicle_Name prefix
        if (!key.startsWith("vehicle_Name")) {
            value = fileCache.getProperty("vehicle_Name" + key);
            if (value != null) {
                return value;
            }
        }
        
        // Try short version
        value = fileCache.getProperty(key + "_short");
        if (value != null) {
            return value;
        }
        
        // Try with vehicle_Name prefix and _short suffix
        if (!key.startsWith("vehicle_Name")) {
            value = fileCache.getProperty("vehicle_Name" + key + "_short");
            if (value != null) {
                return value;
            }
        }
        
        return null;
    }
}

