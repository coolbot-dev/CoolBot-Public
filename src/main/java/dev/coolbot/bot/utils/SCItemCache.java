package dev.coolbot.bot.utils;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.Set;

public class SCItemCache
{
    private final Properties configProp = new Properties();

    private SCItemCache()
    {
        //Private constructor to restrict new instances
        InputStream in = null;
        try {
            in = new FileInputStream(FileUtils.getFile("sc_global.ini"));
        } catch (FileNotFoundException e) {
            Log.logStackTrace(e);
        }
        System.out.println("Reading all properties from the file");
        try {
            configProp.load(in);
        } catch (IOException e) {
            Log.logStackTrace(e);
        }
    }

    //Bill Pugh Solution for singleton pattern
    private static class LazyHolder
    {
        private static final SCItemCache INSTANCE = new SCItemCache();
    }

    public static SCItemCache getInstance()
    {
        return LazyHolder.INSTANCE;
    }

    public String getProperty(String key){
        return configProp.getProperty(key);
    }

    public Set<String> getAllPropertyNames(){
        return configProp.stringPropertyNames();
    }

    public boolean containsKey(String key){
        return configProp.containsKey(key);
    }
}
