package dev.coolbot.bot.api.v2.controllers;

import com.google.gson.Gson;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.VoiceTimelineTagUtils;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import dev.coolbot.bot.db.objects.VoiceTimelineTag;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class VoiceTimelineTagControllerV2 {
    private static final String URL_SLUG = "/api/v2";
    private static final Gson gson = GsonUtils.getGson();

    public VoiceTimelineTagControllerV2() {
        Spark.get(path("/guilds/:guildid/timelines/:timelineid/tags"), this::handleListTags);
        Spark.post(path("/guilds/:guildid/timelines/:timelineid/tags"), this::handleCreateTag);
        Spark.delete(path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"), this::handleDeleteTag);
    }

    private String path(String route) {
        return URL_SLUG + route;
    }

    private Object handleListTags(Request req, Response res) {
        TimelineContext context = resolveContext(req, path("/guilds/:guildid/timelines/:timelineid/tags"));
        if (context.errorResponse != null) {
            return context.errorResponse;
        }

        List<VoiceTimelineTag> tags = VoiceTimelineTagUtils.findByTimeline(context.guild.getId(), context.timelineId);
        return ApiResponse.success(Map.of(
            "tags", tags
        ), path("/guilds/:guildid/timelines/:timelineid/tags"), req);
    }

    private Object handleCreateTag(Request req, Response res) {
        TimelineContext context = resolveContext(req, path("/guilds/:guildid/timelines/:timelineid/tags"));
        if (context.errorResponse != null) {
            return context.errorResponse;
        }

        if (!Authz.canManageServer(context.member)) {
            return ApiResponse.error("FORBIDDEN", "Manage Server permission is required", "user", path("/guilds/:guildid/timelines/:timelineid/tags"), req);
        }

        try {
            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String label = asString(body.get("label"));
            String tagType = asString(body.get("tagType"));
            String note = asString(body.get("note"));

            if (label == null) {
                return ApiResponse.error("VALIDATION_ERROR", "Label is required", "label", path("/guilds/:guildid/timelines/:timelineid/tags"), req);
            }

            VoiceTimelineTag tag = new VoiceTimelineTag(
                UUID.randomUUID().toString(),
                context.guild.getId(),
                context.timelineId,
                context.timeline.getSnowflakeID(),
                label,
                tagType == null ? "manual" : tagType,
                note,
                context.member.getId()
            );
            VoiceTimelineTagUtils.save(tag);
            return ApiResponse.success(tag, path("/guilds/:guildid/timelines/:timelineid/tags"), req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create timeline tag: " + e.getMessage(), null, path("/guilds/:guildid/timelines/:timelineid/tags"), req);
        }
    }

    private Object handleDeleteTag(Request req, Response res) {
        TimelineContext context = resolveContext(req, path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"));
        if (context.errorResponse != null) {
            return context.errorResponse;
        }

        if (!Authz.canManageServer(context.member)) {
            return ApiResponse.error("FORBIDDEN", "Manage Server permission is required", "user", path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"), req);
        }

        String tagId = req.params(":tagid");
        ParamValidationResult tagCheck = ParamValidator.requireNotBlank(tagId, "Tag ID");
        if (!tagCheck.isOk()) {
            return ApiResponse.error("VALIDATION_ERROR", tagCheck.getError(), "tagid", path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"), req);
        }

        Optional<VoiceTimelineTag> tagOpt = VoiceTimelineTagUtils.findById(tagId);
        if (tagOpt.isEmpty()) {
            return ApiResponse.error("NOT_FOUND", "Tag not found", "tagid", path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"), req);
        }

        VoiceTimelineTag tag = tagOpt.get();
        if (!context.guild.getId().equals(tag.getGuildId()) || !context.timelineId.equals(tag.getTimelineId())) {
            return ApiResponse.error("FORBIDDEN", "Tag does not belong to this timeline", "tagid", path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"), req);
        }

        VoiceTimelineTagUtils.deleteById(tagId);
        return ApiResponse.success(Map.of("ok", true, "tagId", tagId), path("/guilds/:guildid/timelines/:timelineid/tags/:tagid"), req);
    }

    private TimelineContext resolveContext(Request req, String endpoint) {
        String guildId = req.params(":guildid");
        String timelineId = req.params(":timelineid");
        ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
        ParamValidationResult timelineCheck = ParamValidator.requireSnowflake(timelineId, "Timeline ID");
        if (!guildCheck.isOk()) {
            return TimelineContext.error(ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildid", endpoint, req));
        }
        if (!timelineCheck.isOk()) {
            return TimelineContext.error(ApiResponse.error("VALIDATION_ERROR", timelineCheck.getError(), "timelineid", endpoint, req));
        }

        Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return TimelineContext.error(ApiResponse.error("NOT_FOUND", "Guild not found", "guildid", endpoint, req));
        }

        String userIdRaw = JwtUtils.extractUserId(req);
        String userId = ParamValidator.convertUserID(userIdRaw);
        Member member = guild.getMemberById(userId);
        if (member == null) {
            return TimelineContext.error(ApiResponse.error("FORBIDDEN", "User cannot be found or does not have access", "user", endpoint, req));
        }

        Optional<VCTimelineChannel> timelineOpt = DBUtils.findTimelineByID(timelineId);
        if (timelineOpt.isEmpty()) {
            return TimelineContext.error(ApiResponse.error("NOT_FOUND", "Timeline not found", "timelineid", endpoint, req));
        }

        return new TimelineContext(guild, member, timelineId, timelineOpt.get(), null);
    }

    private String asString(Object value) {
        if (value == null) return null;
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static class TimelineContext {
        private final Guild guild;
        private final Member member;
        private final String timelineId;
        private final VCTimelineChannel timeline;
        private final Object errorResponse;

        private TimelineContext(Guild guild, Member member, String timelineId, VCTimelineChannel timeline, Object errorResponse) {
            this.guild = guild;
            this.member = member;
            this.timelineId = timelineId;
            this.timeline = timeline;
            this.errorResponse = errorResponse;
        }

        private static TimelineContext error(Object errorResponse) {
            return new TimelineContext(null, null, null, null, errorResponse);
        }
    }
}