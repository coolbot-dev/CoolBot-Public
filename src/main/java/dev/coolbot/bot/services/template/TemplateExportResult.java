package dev.coolbot.bot.services.template;

import dev.coolbot.bot.api.v2.dto.template.XenonTemplateData;

import java.util.Map;

/**
 * Result of exporting a guild to Xenon template format.
 * Includes the template and mappings from Discord snowflake IDs to template-local IDs
 * so config that references channels/roles can be remapped on restore.
 */
public class TemplateExportResult {
    private final XenonTemplateData template;
    /** Discord channel ID (string) -> Xenon template channel ID (int). */
    private final Map<String, Integer> channelIdToTemplateId;
    /** Discord role ID (string) -> Xenon template role ID (int). */
    private final Map<String, Integer> roleIdToTemplateId;

    public TemplateExportResult(XenonTemplateData template,
                                Map<String, Integer> channelIdToTemplateId,
                                Map<String, Integer> roleIdToTemplateId) {
        this.template = template;
        this.channelIdToTemplateId = channelIdToTemplateId;
        this.roleIdToTemplateId = roleIdToTemplateId;
    }

    public XenonTemplateData getTemplate() {
        return template;
    }

    public Map<String, Integer> getChannelIdToTemplateId() {
        return channelIdToTemplateId;
    }

    public Map<String, Integer> getRoleIdToTemplateId() {
        return roleIdToTemplateId;
    }
}
