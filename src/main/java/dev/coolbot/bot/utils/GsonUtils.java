package dev.coolbot.bot.utils;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.LinkedHashSet;
import java.util.Map;

public class GsonUtils {
    // Cached Gson instance - creating new GsonBuilder every time is expensive
    private static final Gson gsonInstance;
    
    static {
        GsonBuilder gsonBuilder = new GsonBuilder();
        gsonBuilder.serializeNulls();
        gsonBuilder.serializeSpecialFloatingPointValues();
        gsonBuilder.enableComplexMapKeySerialization();
        gsonBuilder.addReflectionAccessFilter(ReflectionAccessFilter.BLOCK_ALL_PLATFORM);
        gsonBuilder.registerTypeAdapter(ZonedDateTime.class, new ZonedDateTimeAdapter());
        
        // Register LinkedHashSet adapter to preserve insertion order during serialization/deserialization
        gsonBuilder.registerTypeAdapter(LinkedHashSet.class, new LinkedHashSetAdapter());
        
        gsonInstance = gsonBuilder.create();
    }
    
    /**
     * TypeAdapter for LinkedHashSet to ensure insertion order is preserved.
     * This is critical for LIFO tentative member displacement logic.
     */
    private static class LinkedHashSetAdapter extends TypeAdapter<LinkedHashSet<?>> {
        @Override
        public void write(JsonWriter out, LinkedHashSet<?> value) throws IOException {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.beginArray();
            for (Object item : value) {
                if (item instanceof String) {
                    out.value((String) item);
                } else {
                    // For non-string types, use Gson's default serialization
                    out.jsonValue(gsonInstance.toJson(item));
                }
            }
            out.endArray();
        }

        @Override
        public LinkedHashSet<?> read(JsonReader in) throws IOException {
            LinkedHashSet<Object> set = new LinkedHashSet<>();
            in.beginArray();
            while (in.hasNext()) {
                // Assuming String elements for roster member IDs
                set.add(in.nextString());
            }
            in.endArray();
            return set;
        }
    }
    
    /**
     * Returns a cached Gson instance with custom configuration.
     *
     * @return the Gson instance
     */
    public static Gson getGson() {
        return gsonInstance;
    }

    /**
     * Converts an object to its JSON representation.
     *
     * @param o the object to be converted to JSON
     * @return the JSON representation of the object
     */
    public static String toJson(Object o) {
        return getGson().toJson(o);
    }

    /**
     * Converts JSON string to object of specified class.
     *
     * @param json   the JSON string to be converted
     * @param tClass the class of the desired object
     * @param <T>    the type of the desired object
     * @return the deserialized object
     */
    public static <T> T fromJson(String json, Class<T> tClass) {
        return getGson().fromJson(json, tClass);
    }

    /**
     * Parses a JSON string, retrieves the value associated with a specific key, and converts it to an object of the specified class.
     *
     * @param json   the JSON string to be parsed
     * @param tClass the class of the desired object
     * @param key    the key used to retrieve the value from the JSON object
     * @param <T>    the type of the desired object
     * @return the parsed and converted object
     */
    public static <T> T parseAndGet(String json, Class<T> tClass, String key) {
        return fromJson(toJson(fromJson(json, Map.class).get(key)), tClass);
    }

    /**
     * Parses a JSON string, retrieves the value associated with a specific key, and converts it to a string.
     *
     * @param json the JSON string to be parsed
     * @param key  the key used to retrieve the value from the JSON object
     * @return the parsed and converted string
     */
    public static String parseAndGetString(String json, String key) {
        return toJson(fromJson(toJson(fromJson(json, Map.class).get(key)), Map.class));
    }
}
