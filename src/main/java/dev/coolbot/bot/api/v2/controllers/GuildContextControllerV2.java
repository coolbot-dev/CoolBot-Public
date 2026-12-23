package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.UserController;
import dev.coolbot.bot.api.v1.dataobject.APIRichGuild;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.managers.guild.features.FeatureOption;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.BotNotificationsChannelResolver;
import dev.coolbot.bot.utils.VCManagerRouteSupport;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Set;

/**
 * V2 controller for consolidated guild context (guild + config + permissions in one request).
 * Path slugs only (e.g. /api/v2/guilds/:guildid/context). Config is only included when the user has manage permission.
 */
public class GuildContextControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final String CONTEXT_PATH = "/guilds/:guildid/context";
    private static final String ROSTERS_CONTEXT_PATH = "/guilds/:guildid/rosters/context";
    private static final String SAFETY_REPORT_PATH = "/guilds/:guildid/safety-report";
    /** Cap work for very large guilds; channels are visited in Discord's default ordering. */
    private static final int MAX_GUILD_CHANNELS_PERMISSION_AUDIT = 300;

    public GuildContextControllerV2() {
        Spark.get(path(CONTEXT_PATH), this::handleGuildContext);
        Spark.get(path(ROSTERS_CONTEXT_PATH), this::handleRostersContext);
        Spark.get(path(SAFETY_REPORT_PATH), this::handleSafetyReport);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private static boolean isRosterBooleanOptionEnabled(GuildConfig guildConfig, String optionName) {
        try {
            GuildFeature rosterFeature = guildConfig.getFeature(GuildFeatureType.ROSTER);
            if (rosterFeature == null || !rosterFeature.isEnabled()) {
                return false;
            }
            FeatureOption opt = rosterFeature.getOption(optionName);
            String v = opt != null ? opt.getValue() : null;
            return v != null && "true".equalsIgnoreCase(v.trim());
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * GET /api/v2/guilds/:guildid/context
     * Returns guild (APIRichGuild), permissions (same as combinedpermissions), and config only when canManageServer.
     */
    private Object handleGuildContext(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(CONTEXT_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(CONTEXT_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", path(CONTEXT_PATH), req);
        }

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", "User cannot be found or does not have access", "user", path(CONTEXT_PATH), req);
        }

        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) {
            return ApiResponse.error("INTERNAL_ERROR", "Guild configuration not found", null, path(CONTEXT_PATH), req);
        }

        try {
            Map<String, Object> permissions = UserController.calculateUserPermissions(guild, member, guildConfig, req);
            Object guildData = new APIRichGuild(guild, member);
            Object configData = Authz.canManageServer(member)
                ? GuildsUtils.findGuildByID(guild.getId()).initFeatures()
                : null;

            Map<String, Object> response = new HashMap<>();
            response.put("guild", guildData);
            response.put("config", configData);
            /**
             * Whether roster voting is on - exposed for all members so the dashboard can show the Vote nav link without
             * full guild config (config is only returned for Manage Server). Showcase stays config-only (Manage Server).
             */
            response.put("rosterVotingEnabled", isRosterBooleanOptionEnabled(guildConfig, "roster_voting_enabled"));
            response.put("permissions", permissions);

            if (Authz.canManageServer(member)) {
                Map<String, Object> botNotif = new HashMap<>();
                botNotif.put("botNotificationsChannelId", guildConfig.getBotNotificationsChannelId());
                botNotif.put("resolvedBotNotificationsChannelId", BotNotificationsChannelResolver.resolve(guild, guildConfig));
                response.put("botNotifications", botNotif);
            }

            return ApiResponse.success(response, path(CONTEXT_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to build guild context: " + e.getMessage(), null, path(CONTEXT_PATH), req);
        }
    }

    /**
     * GET /api/v2/guilds/:guildid/rosters/context
     * Returns discordId (convert_id) and managers (rosters/managers) in one response.
     */
    private Object handleRostersContext(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(ROSTERS_CONTEXT_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(ROSTERS_CONTEXT_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", path(ROSTERS_CONTEXT_PATH), req);
        }

        Member member = guild.getMemberById(uId);
        if (member == null) {
            return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", path(ROSTERS_CONTEXT_PATH), req);
        }

        try {
            String discordId = uId; // Already resolved by convertUserID; for dashboard it's the Discord snowflake
            List<?> managers = RosterControllerV2.getRosterManagersList(guild, member, req);
            if (managers == null) {
                return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view rosters", "user", path(ROSTERS_CONTEXT_PATH), req);
            }
            Map<String, Object> response = new HashMap<>();
            response.put("discordId", discordId);
            response.put("managers", managers);
            return ApiResponse.success(response, path(ROSTERS_CONTEXT_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to build roster context: " + e.getMessage(), null, path(ROSTERS_CONTEXT_PATH), req);
        }
    }

    /**
     * GET /api/v2/guilds/:guildid/safety-report
     * Returns deterministic configuration/permission checks for dashboard safety view.
     */
    private Object handleSafetyReport(Request req, Response res) {
        String guildId = req.params(":guildid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        if (!guildCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", path(SAFETY_REPORT_PATH), req);
        }

        String uIdRaw = JwtUtils.extractUserId(req);
        String uId = ParamValidator.convertUserID(uIdRaw);
        ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
        if (!userCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", path(SAFETY_REPORT_PATH), req);
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return ApiResponse.error("NOT_FOUND", "Unable to find guild (" + guildId + ")", "guildid", path(SAFETY_REPORT_PATH), req);
        }

        Member requester = guild.getMemberById(uId);
        if (requester == null) {
            return ApiResponse.error("FORBIDDEN", "User cannot be found or does not have access", "user", path(SAFETY_REPORT_PATH), req);
        }

        if (!Authz.canManageServer(requester)) {
            return ApiResponse.error("FORBIDDEN", "Manage Server permission is required", "user", path(SAFETY_REPORT_PATH), req);
        }


        GuildConfig guildConfig = GuildsUtils.findGuildByID(guildId);
        if (guildConfig == null) {
            return ApiResponse.error("INTERNAL_ERROR", "Guild configuration not found", null, path(SAFETY_REPORT_PATH), req);
        }

        try {
            List<Map<String, Object>> findings = new ArrayList<>();

            evaluateFeatureOptionReferences(guild, guildConfig, findings);
            evaluateVCManagerRoutes(guild, guildConfig, findings);
            evaluateBotPermissionReadiness(guild, guildConfig, findings);

            int critical = 0;
            int warning = 0;
            int info = 0;
            for (Map<String, Object> finding : findings) {
                String severity = String.valueOf(finding.getOrDefault("severity", "info"));
                if ("critical".equalsIgnoreCase(severity)) critical++;
                else if ("warning".equalsIgnoreCase(severity)) warning++;
                else info++;
            }

            int score = 100 - (critical * 20) - (warning * 8) - (info * 2);
            if (score < 0) score = 0;

            Map<String, Object> summary = new HashMap<>();
            summary.put("critical", critical);
            summary.put("warning", warning);
            summary.put("info", info);
            summary.put("total", findings.size());

            Map<String, Object> response = new HashMap<>();
            response.put("guildId", guildId);
            response.put("score", score);
            response.put("summary", summary);
            response.put("findings", findings);
            response.put("generatedAt", Instant.now().toString());

            return ApiResponse.success(response, path(SAFETY_REPORT_PATH), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to build safety report: " + e.getMessage(), null, path(SAFETY_REPORT_PATH), req);
        }
    }

    private void evaluateFeatureOptionReferences(Guild guild, GuildConfig guildConfig, List<Map<String, Object>> findings) {
        Set<GuildFeature> features = guildConfig.features;
        if (features == null || features.isEmpty()) return;

        for (GuildFeature feature : features) {
            if (feature == null || feature.getType() == null) continue;
            Set<FeatureOption> options = feature.getOptions();
            if (options == null || options.isEmpty()) continue;

            for (FeatureOption option : options) {
                if (option == null) continue;
                List<String> values = option.getValues();
                if (values == null || values.isEmpty()) continue;

                for (String value : values) {
                    if (!VCManagerRouteSupport.isConfiguredId(value)) continue;

                    OptionType optionType = option.type;
                    if (optionType == OptionType.ROLE) {
                        if (guild.getRoleById(value) == null) {
                            addFinding(findings, "warning", "missing_role_reference", "Configured role no longer exists",
                                "Feature " + feature.getType().name() + " option " + option.name + " references missing role " + value,
                                "Update the feature role selection to a valid role.");
                        }
                    } else if (optionType == OptionType.CHANNEL) {
                        var channel = guild.getGuildChannelById(value);
                        if (channel == null) {
                            addFinding(findings, "warning", "missing_channel_reference", "Configured channel no longer exists",
                                "Feature " + feature.getType().name() + " option " + option.name + " references missing channel " + value,
                                "Update the feature channel/category selection to a valid channel.");
                            continue;
                        }

                        ChannelType expected = option.channelType;
                        if (expected != null && expected != ChannelType.UNKNOWN && channel.getType() != expected) {
                            addFinding(findings, "info", "channel_type_mismatch", "Configured channel type differs from expected",
                                "Feature " + feature.getType().name() + " option " + option.name + " expects " + expected + " but found " + channel.getType() + ".",
                                "Review this option and select a channel of the expected type.");
                        }
                    } else if (optionType == OptionType.MENTIONABLE) {
                        boolean roleExists = guild.getRoleById(value) != null;
                        boolean memberExists = guild.getMemberById(value) != null;
                        if (!roleExists && !memberExists) {
                            addFinding(findings, "warning", "missing_mentionable_reference", "Configured mentionable no longer exists",
                                "Feature " + feature.getType().name() + " option " + option.name + " references missing mentionable " + value,
                                "Update the option to a valid mentionable.");
                        }
                    }
                }
            }
        }
    }

    private void evaluateVCManagerRoutes(Guild guild, GuildConfig guildConfig, List<Map<String, Object>> findings) {
        List<VCManagerRouteSupport.Route> routes = VCManagerRouteSupport.getConfiguredRoutes(guildConfig);
        if (routes.isEmpty()) {
            return;
        }

        for (VCManagerRouteSupport.Route route : routes) {
            var joinChannel = guild.getVoiceChannelById(route.joinChannelId());
            var category = guild.getCategoryById(route.categoryId());

            if (joinChannel == null) {
                addFinding(findings, "critical", "vc_route_missing_join", "VC Manager route has missing join channel",
                    "VC route references missing join voice channel " + route.joinChannelId() + ".",
                    "Update VC Manager routes to a valid join channel.");
            }

            if (category == null) {
                addFinding(findings, "critical", "vc_route_missing_category", "VC Manager route has missing category",
                    "VC route references missing category " + route.categoryId() + ".",
                    "Update VC Manager routes to a valid category.");
            }
        }
    }

    private void evaluateBotPermissionReadiness(Guild guild, GuildConfig guildConfig, List<Map<String, Object>> findings) {
        Member self = guild.getSelfMember();
        if (self == null) {
            addFinding(findings, "critical", "bot_member_missing", "Bot member not found in guild",
                "Bot member object could not be resolved for this guild.",
                "Re-invite the bot or verify guild state.");
            return;
        }

        evaluateBotGuildBaselinePermissions(self, findings);
        evaluateBotChannelEffectivePermissions(guild, self, findings);

        if (guildConfig.isVcMan()) {
            List<VCManagerRouteSupport.Route> routes = VCManagerRouteSupport.getRoutes(guildConfig);
            for (VCManagerRouteSupport.Route route : routes) {
                var category = guild.getCategoryById(route.categoryId());
                if (category != null && !self.hasPermission(category, Permission.MANAGE_CHANNEL)) {
                    addFinding(findings, "critical", "vcman_missing_manage_channel", "Bot lacks Manage Channel for VC Manager category",
                        "Bot is missing MANAGE_CHANNEL in category " + category.getName() + " (" + category.getId() + ").",
                        "Grant Manage Channel in that category to ensure VC Manager actions work.");
                }
            }
        }
    }

    /**
     * Guild-level (role) permissions only - Discord does not apply channel overwrites here.
     * When the bot has Administrator, we skip the checklist because effective channel checks cover real access.
     */
    private void evaluateBotGuildBaselinePermissions(Member self, List<Map<String, Object>> findings) {
        if (self.hasPermission(Permission.ADMINISTRATOR)) {
            addFinding(findings, "info", "bot_guild_administrator", "Bot has Administrator at guild level",
                "The bot's roles include Administrator, so Discord grants broad permissions by default.",
                "For least privilege, consider replacing Administrator with explicit permissions when your setup is stable.");
            return;
        }

        record GuildPermCheck(Permission permission, String severity, String label) {}

        List<GuildPermCheck> checks = List.of(
            new GuildPermCheck(Permission.USE_APPLICATION_COMMANDS, "warning", "Use Application Commands"),
            new GuildPermCheck(Permission.VIEW_CHANNEL, "info", "View Channels"),
            new GuildPermCheck(Permission.MESSAGE_SEND, "info", "Send Messages"),
            new GuildPermCheck(Permission.MESSAGE_EMBED_LINKS, "info", "Embed Links"),
            new GuildPermCheck(Permission.MESSAGE_ATTACH_FILES, "info", "Attach Files"),
            new GuildPermCheck(Permission.MESSAGE_HISTORY, "info", "Read Message History"),
            new GuildPermCheck(Permission.MANAGE_CHANNEL, "info", "Manage Channels"),
            new GuildPermCheck(Permission.MANAGE_ROLES, "info", "Manage Roles"),
            new GuildPermCheck(Permission.MODERATE_MEMBERS, "info", "Moderate Members"),
            new GuildPermCheck(Permission.VOICE_CONNECT, "info", "Connect (voice)"),
            new GuildPermCheck(Permission.VOICE_SPEAK, "info", "Speak (voice)")
        );

        for (GuildPermCheck check : checks) {
            if (!self.hasPermission(check.permission)) {
                addFinding(
                    findings,
                    check.severity,
                    "bot_guild_missing_" + check.permission.name(),
                    "Guild-level role missing: " + check.label,
                    "The bot's combined roles do not include **" + check.label + "** at the guild level. Channel overrides may still grant it where needed.",
                    "Add this permission to the bot's top role, or grant it via channel/category permission overwrites for channels CoolBot uses."
                );
            }
        }
    }

    /**
     * Effective permissions per channel (includes overwrites). Only channels the bot can see are analyzed.
     */
    private void evaluateBotChannelEffectivePermissions(Guild guild, Member self, List<Map<String, Object>> findings) {
        int invisible = 0;
        int scanned = 0;
        for (GuildChannel channel : guild.getChannels()) {
            if (scanned >= MAX_GUILD_CHANNELS_PERMISSION_AUDIT) {
                addFinding(findings, "info", "bot_channel_audit_truncated",
                    "Channel permission scan truncated",
                    "Only the first " + MAX_GUILD_CHANNELS_PERMISSION_AUDIT + " channels (Discord ordering) were checked for missing effective permissions.",
                    "If this guild has more channels, focus fixes on channels CoolBot actually uses, or reorder channels in Discord settings.");
                break;
            }
            scanned++;

            if (!self.hasPermission(channel, Permission.VIEW_CHANNEL)) {
                invisible++;
                continue;
            }

            ChannelType type = channel.getType();
            if (type == ChannelType.CATEGORY) {
                continue;
            }

            List<String> missing = new ArrayList<>();
            switch (type) {
                case TEXT:
                case NEWS:
                    if (!self.hasPermission(channel, Permission.MESSAGE_SEND)) {
                        missing.add("Send Messages");
                    }
                    if (!self.hasPermission(channel, Permission.MESSAGE_EMBED_LINKS)) {
                        missing.add("Embed Links");
                    }
                    if (!self.hasPermission(channel, Permission.MESSAGE_HISTORY)) {
                        missing.add("Read Message History");
                    }
                    break;
                case VOICE:
                    if (!self.hasPermission(channel, Permission.VOICE_CONNECT)) {
                        missing.add("Connect");
                    }
                    if (!self.hasPermission(channel, Permission.VOICE_SPEAK)) {
                        missing.add("Speak");
                    }
                    break;
                case STAGE:
                    if (!self.hasPermission(channel, Permission.VOICE_CONNECT)) {
                        missing.add("Connect");
                    }
                    if (!self.hasPermission(channel, Permission.REQUEST_TO_SPEAK)) {
                        missing.add("Request to Speak");
                    }
                    break;
                case FORUM:
                    if (!self.hasPermission(channel, Permission.MESSAGE_SEND)) {
                        missing.add("Send Messages in Threads / Posts");
                    }
                    if (!self.hasPermission(channel, Permission.MESSAGE_EMBED_LINKS)) {
                        missing.add("Embed Links");
                    }
                    if (!self.hasPermission(channel, Permission.CREATE_PUBLIC_THREADS)) {
                        missing.add("Create Public Threads");
                    }
                    break;
                default:
                    break;
            }

            if (!missing.isEmpty()) {
                addFinding(
                    findings,
                    "warning",
                    "bot_channel_permission_gap",
                    "Bot missing effective permissions in a visible channel",
                    "In #" + channel.getName() + " (`" + channel.getId() + "`): " + String.join(", ", missing) + ".",
                    "Adjust permission overwrites or role permissions so CoolBot can read and post (or use voice) in this channel."
                );
            }
        }

        if (invisible > 0) {
            addFinding(
                findings,
                "info",
                "bot_channels_not_visible",
                "Channels hidden from the bot were skipped",
                invisible + " channel(s) do not grant the bot **View Channel**, so they were not checked for send/voice permissions.",
                "This is expected for private areas. Grant **View Channel** only where the bot should operate."
            );
        }
    }

    private void addFinding(
        List<Map<String, Object>> findings,
        String severity,
        String code,
        String title,
        String description,
        String suggestion
    ) {
        Map<String, Object> item = new HashMap<>();
        item.put("severity", severity);
        item.put("code", code);
        item.put("title", title);
        item.put("description", description);
        item.put("suggestion", suggestion);
        findings.add(item);
    }
}

