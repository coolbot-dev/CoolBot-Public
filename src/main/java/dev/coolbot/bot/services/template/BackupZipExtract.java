package dev.coolbot.bot.services.template;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.coolbot.bot.api.v2.dto.template.XenonTemplateData;
import dev.coolbot.bot.utils.GsonUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts template and optional coolbot config from backup zip.
 */
public class BackupZipExtract {

    private static final Gson gson = GsonUtils.getGson();

    public static class Extracted {
        public XenonTemplateData template;
        /** From id_mapping.json: Discord channel ID -> Xenon template channel ID. Empty if no mapping in zip. */
        public Map<String, Integer> channelIdToTemplateId = new HashMap<>();
        /** From id_mapping.json: Discord role ID -> Xenon template role ID. Empty if no mapping in zip. */
        public Map<String, Integer> roleIdToTemplateId = new HashMap<>();
        public Map<String, String> coolbotFiles = new HashMap<>(); // entry name -> json content
    }

    /**
     * Parse zip bytes: find template.json (or root-level JSON with .data), and coolbot/*.json.
     */
    public static Extracted fromZip(byte[] zipBytes) throws IOException {
        Extracted out = new Extracted();
        try (ZipInputStream zis = new dev.coolbot.bot.utils.SafeZip(new ByteArrayInputStream(zipBytes), true)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                byte[] buf = zis.readAllBytes();
                String json = new String(buf, StandardCharsets.UTF_8);

                if ("template.json".equals(name) || name.endsWith("/template.json")) {
                    XenonTemplateData data = gson.fromJson(json, XenonTemplateData.class);
                    if (data != null && data.getRoles() != null && data.getChannels() != null) {
                        out.template = data;
                    }
                } else if ("id_mapping.json".equals(name)) {
                    JsonObject mapping = gson.fromJson(json, JsonObject.class);
                    if (mapping != null) {
                        if (mapping.has("channels")) {
                            for (Map.Entry<String, JsonElement> e : mapping.getAsJsonObject("channels").entrySet()) {
                                if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) {
                                    out.channelIdToTemplateId.put(e.getKey(), e.getValue().getAsInt());
                                }
                            }
                        }
                        if (mapping.has("roles")) {
                            for (Map.Entry<String, JsonElement> e : mapping.getAsJsonObject("roles").entrySet()) {
                                if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) {
                                    out.roleIdToTemplateId.put(e.getKey(), e.getValue().getAsInt());
                                }
                            }
                        }
                    }
                } else if (name.startsWith("coolbot/") && name.endsWith(".json")) {
                    out.coolbotFiles.put(name, json);
                } else if (out.template == null && name.endsWith(".json") && !name.contains("/")) {
                    JsonObject obj = gson.fromJson(json, JsonObject.class);
                    if (obj != null && obj.has("data")) {
                        out.template = gson.fromJson(obj.get("data"), XenonTemplateData.class);
                    } else {
                        out.template = gson.fromJson(json, XenonTemplateData.class);
                    }
                    if (out.template != null && (out.template.getRoles() == null || out.template.getChannels() == null)) {
                        out.template = null;
                    }
                }
                zis.closeEntry();
            }
        }
        return out;
    }
}
