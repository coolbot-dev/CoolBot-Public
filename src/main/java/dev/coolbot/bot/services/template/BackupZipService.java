package dev.coolbot.bot.services.template;

import com.google.gson.Gson;
import dev.coolbot.bot.api.v2.dto.template.XenonTemplateData;
import dev.coolbot.bot.db.dbutils.GuildAIConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildAIConfig;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.RsiCompareConfig;
import dev.coolbot.bot.services.rsi.RsiCompareConfigService;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.entities.Guild;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds full backup zip: template.json (Xenon) + coolbot/guild.json, ai.json, compare.json + manifest.json.
 */
public class BackupZipService {

    private static final Gson gson = GsonUtils.getGson();

    public static byte[] buildZip(Guild guild) throws IOException {
        String guildId = guild.getId();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {

            dev.coolbot.bot.services.template.TemplateExportResult exportResult = TemplateExportService.exportFromGuild(guild);
            XenonTemplateData template = exportResult.getTemplate();
            putEntry(zos, "template.json", gson.toJson(template).getBytes(StandardCharsets.UTF_8));

            Map<String, Object> idMapping = new HashMap<>();
            idMapping.put("channels", exportResult.getChannelIdToTemplateId());
            idMapping.put("roles", exportResult.getRoleIdToTemplateId());
            putEntry(zos, "id_mapping.json", gson.toJson(idMapping).getBytes(StandardCharsets.UTF_8));

            GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
            if (guildConfig != null) {
                Object guildExport = guildConfig.initFeatures();
                putEntry(zos, "coolbot/guild.json", gson.toJson(guildExport).getBytes(StandardCharsets.UTF_8));
            }

            GuildAIConfig aiConfig = GuildAIConfigUtils.getOrCreateGuildAIConfig(guildId);
            if (aiConfig != null) {
                putEntry(zos, "coolbot/ai.json", gson.toJson(aiConfig).getBytes(StandardCharsets.UTF_8));
            }

            RsiCompareConfigService compareService = new RsiCompareConfigService();
            RsiCompareConfig compareConfig = compareService.get(guildId);
            if (compareConfig != null) {
                putEntry(zos, "coolbot/compare.json", gson.toJson(compareConfig).getBytes(StandardCharsets.UTF_8));
            }

            List<String> files = new ArrayList<>();
            files.add("template.json");
            files.add("id_mapping.json");
            files.add("coolbot/guild.json");
            files.add("coolbot/ai.json");
            files.add("coolbot/compare.json");
            Map<String, Object> manifest = Map.of(
                "version", 1,
                "schema", "coolbot-backup",
                "createdAt", java.time.Instant.now().toString(),
                "sourceGuildId", guildId,
                "files", files
            );
            putEntry(zos, "manifest.json", gson.toJson(manifest).getBytes(StandardCharsets.UTF_8));
        }
        return baos.toByteArray();
    }

    private static void putEntry(ZipOutputStream zos, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        zos.putNextEntry(e);
        zos.write(data);
        zos.closeEntry();
    }
}
