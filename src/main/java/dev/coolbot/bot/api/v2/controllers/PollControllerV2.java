package dev.coolbot.bot.api.v2.controllers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.api.v1.ApiResponse;
import dev.coolbot.bot.api.v1.Authz;
import dev.coolbot.bot.api.v1.JwtUtils;
import dev.coolbot.bot.api.v1.controllers.ParamValidator;
import dev.coolbot.bot.api.v1.controllers.ParamValidationResult;
import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.PollUtils;
import dev.coolbot.bot.db.objects.Poll;
import dev.coolbot.bot.db.objects.Poll.PollChoice;
import dev.coolbot.bot.interactions.commands.poll.PollPermissionSupport;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.GsonUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import java.util.LinkedHashSet;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import spark.Request;
import spark.Response;
import spark.Spark;

import java.util.*;
import java.util.stream.Collectors;

public class PollControllerV2 {

    private static final String URL_SLUG = "/api/v2";
    private static final com.google.gson.Gson gson = GsonUtils.getGson();

    public PollControllerV2() {
        Spark.get(path("/polls"), this::handleListPolls);
        Spark.get(path("/polls/:pollid"), this::handleGetPoll);
        Spark.get(path("/polls/:pollid/export"), this::handleExportPoll);
        Spark.post(path("/polls"), this::handleCreatePoll);
        Spark.put(path("/polls/:pollid"), this::handleUpdatePoll);
        Spark.delete(path("/polls/:pollid"), this::handleDeletePoll);
        Spark.post(path("/polls/:pollid/publish"), this::handlePublishPoll);
        Spark.post(path("/polls/:pollid/close"), this::handleClosePoll);
    }

    private String path(String endpoint) {
        return URL_SLUG + endpoint;
    }

    private boolean canViewPoll(Request req, Member member, Guild guild) {
        return PollPermissionSupport.canView(member, guild);
    }

    private boolean canCreatePoll(Request req, Member member, Guild guild) {
        return PollPermissionSupport.canCreate(member, guild);
    }

    private boolean canManagePoll(Request req, Member member, Poll poll, Guild guild) {
        return PollPermissionSupport.canManage(poll, member);
    }

    private List<String> parseVoterRoleIdsFromBody(Map<String, Object> body) {
        if (body == null || !body.containsKey("voterRoleIds") || !(body.get("voterRoleIds") instanceof List)) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (Object o : (List<?>) body.get("voterRoleIds")) {
            if (o == null) continue;
            String id = o.toString().trim();
            if (id.matches("\\d{17,20}")) {
                unique.add(id);
            }
            if (unique.size() >= 25) {
                break;
            }
        }
        return List.copyOf(unique);
    }

    private Object handleListPolls(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String guildId = req.queryParams("guild");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls", req);
            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guild", "/polls", req);

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls", req);
            if (!canViewPoll(req, member, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view polls", "user", "/polls", req);

            List<Poll> all = PollUtils.getPollsByGuild(guildId);
            String stateFilter = req.queryParams("state");
            if (stateFilter != null && !stateFilter.isBlank()) {
                try {
                    Poll.State s = Poll.State.valueOf(stateFilter.toUpperCase());
                    all = all.stream().filter(p -> p.getState() == s).collect(Collectors.toList());
                } catch (IllegalArgumentException ignored) {}
            }
            return ApiResponse.success(all, "/polls", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to list polls", null, "/polls", req);
        }
    }

    private Object handleGetPoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String pollId = req.params(":pollid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls/:pollid", req);

            Optional<Poll> opt = PollUtils.findPollByID(pollId);
            if (opt.isEmpty()) return ApiResponse.error("NOT_FOUND", "Poll not found", "pollid", "/polls/:pollid", req);
            Poll poll = opt.get();
            Guild guild = Bot.jda.getGuildById(poll.getGuildID());
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls/:pollid", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls/:pollid", req);
            if (!canViewPoll(req, member, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to view poll", "user", "/polls/:pollid", req);

            return ApiResponse.success(poll, "/polls/:pollid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to retrieve poll", null, "/polls/:pollid", req);
        }
    }

    private Object handleCreatePoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls", req);

            Map<String, Object> body = gson.fromJson(req.body(), Map.class);
            String guildId = (String) body.get("guildID");
            String name = (String) body.get("name");
            String description = body.containsKey("description") ? (String) body.get("description") : "";
            Boolean asTemplate = body.containsKey("asTemplate") ? (Boolean) body.get("asTemplate") : true;

            ParamValidationResult guildCheck = ParamValidator.requireSnowflake(guildId, "Guild ID");
            if (!guildCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", guildCheck.getError(), "guildID", "/polls", req);
            if (name == null || name.isBlank()) return ApiResponse.error("VALIDATION_ERROR", "name is required", "name", "/polls", req);

            Guild guild = Bot.jda.getGuildById(guildId);
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls", req);
            if (!canCreatePoll(req, member, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to create polls", "user", "/polls", req);

            APIMember owner = new APIMember(member);
            Poll poll = new Poll(guildId, uId, owner, name, description);
            poll.setState(asTemplate != null && asTemplate ? Poll.State.TEMPLATE : Poll.State.INSTANCE);

            if (body.containsKey("choices") && body.get("choices") instanceof List) {
                List<?> choicesList = (List<?>) body.get("choices");
                LinkedHashMap<String, PollChoice> choices = new LinkedHashMap<>();
                int order = 0;
                for (Object o : choicesList) {
                    if (o instanceof Map) {
                        Map<?, ?> m = (Map<?, ?>) o;
                        String label = m.get("label") != null ? m.get("label").toString() : "";
                        String id = UUID.randomUUID().toString().substring(0, 16).replaceAll("-", "");
                        choices.put(id, new PollChoice(id, label, order++));
                    }
                }
                poll.setChoices(choices);
            }
            if (body.containsKey("maxChoicesPerUser") && body.get("maxChoicesPerUser") instanceof Number)
                poll.setMaxChoicesPerUser(((Number) body.get("maxChoicesPerUser")).intValue());
            if (body.containsKey("anonymous") && body.get("anonymous") instanceof Boolean)
                poll.setAnonymous((Boolean) body.get("anonymous"));
            if (body.containsKey("endTime") && body.get("endTime") instanceof Number) {
                // Plan gate: scheduling (endTime) requires Basic or above
                poll.setEndTime(((Number) body.get("endTime")).longValue());
            }
            if (body.containsKey("mediaUrls") && body.get("mediaUrls") instanceof List) {
                List<String> urls = new ArrayList<>();
                for (Object o : (List<?>) body.get("mediaUrls")) {
                    if (o != null && o.toString() != null && !o.toString().isBlank()) urls.add(o.toString());
                }
                poll.setMediaUrls(urls);
            }

            poll.setVoterRoleIds(parseVoterRoleIdsFromBody(body));

            poll.updateSelf();
            RealtimeEvents.publishPollUpdated(guildId, poll.getSnowflakeID(), "created", uId, poll.getState().name());
            return ApiResponse.success(poll, "/polls", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to create poll: " + e.getMessage(), null, "/polls", req);
        }
    }

    private Object handleUpdatePoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String pollId = req.params(":pollid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls/:pollid", req);

            Optional<Poll> opt = PollUtils.findPollByID(pollId);
            if (opt.isEmpty()) return ApiResponse.error("NOT_FOUND", "Poll not found", "pollid", "/polls/:pollid", req);
            Poll existing = opt.get();
            Guild guild = Bot.jda.getGuildById(existing.getGuildID());
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls/:pollid", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls/:pollid", req);
            if (!canManagePoll(req, member, existing, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to manage poll", "user", "/polls/:pollid", req);

            if (existing.getState() == Poll.State.CLOSED)
                return ApiResponse.error("VALIDATION_ERROR", "Cannot update closed poll", "pollid", "/polls/:pollid", req);

            Poll updated = gson.fromJson(req.body(), Poll.class);
            if (!updated.getSnowflakeID().equals(pollId)) return ApiResponse.error("VALIDATION_ERROR", "Poll ID mismatch", "pollid", "/polls/:pollid", req);
            if (!updated.getGuildID().equals(existing.getGuildID())) return ApiResponse.error("VALIDATION_ERROR", "Guild ID cannot be changed", "guildID", "/polls/:pollid", req);

            Map<String, Object> rawBody = gson.fromJson(req.body(), Map.class);
            if (rawBody != null && rawBody.containsKey("voterRoleIds")) {
                updated.setVoterRoleIds(parseVoterRoleIdsFromBody(rawBody));
            } else {
                updated.setVoterRoleIds(existing.getVoterRoleIds());
            }

            boolean roleGateBefore = existing.hasVoterRoleRestriction();
            boolean roleGateAfter = updated.hasVoterRoleRestriction();

            updated.setOwnerID(existing.getOwnerID());
            updated.setOwner(existing.getOwner());
            updated.setChannelID(existing.getChannelID());
            updated.setMessageID(existing.getMessageID());
            updated.setState(existing.getState());
            updated.setClosedAt(existing.getClosedAt());
            updated.setClosedBy(existing.getClosedBy());
            updated.setParentTemplateId(existing.getParentTemplateId());

            if (existing.getState() == Poll.State.INSTANCE) {
                for (PollChoice c : existing.getChoices().values()) {
                    PollChoice nc = updated.getChoices().get(c.getId());
                    if (nc != null) nc.setVoterIds(c.getVoterIds());
                }
            }

            updated.updateSelf();
            RealtimeEvents.publishPollUpdated(updated.getGuildID(), updated.getSnowflakeID(), "updated", uId, updated.getState().name(), existing, updated);

            if (updated.getState() == Poll.State.INSTANCE && updated.getMessageID() != null && updated.getChannelID() != null) {
                TextChannel ch = Bot.jda.getTextChannelById(updated.getChannelID());
                if (ch != null) {
                    ch.retrieveMessageById(updated.getMessageID()).queue(
                        msg -> msg.editMessage("").useComponentsV2().setComponents(updated.asContainer()).queue(),
                        err -> {}
                    );
                }
            }
            return ApiResponse.success(updated, "/polls/:pollid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to update poll", null, "/polls/:pollid", req);
        }
    }

    private Object handleDeletePoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String pollId = req.params(":pollid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls/:pollid", req);

            Optional<Poll> opt = PollUtils.findPollByID(pollId);
            if (opt.isEmpty()) return ApiResponse.error("NOT_FOUND", "Poll not found", "pollid", "/polls/:pollid", req);
            Poll poll = opt.get();
            Guild guild = Bot.jda.getGuildById(poll.getGuildID());
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls/:pollid", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls/:pollid", req);
            if (!canManagePoll(req, member, poll, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to delete poll", "user", "/polls/:pollid", req);

            if (poll.getState() == Poll.State.INSTANCE)
                return ApiResponse.error("VALIDATION_ERROR", "Close the poll before deleting", "pollid", "/polls/:pollid", req);

            com.mongodb.client.MongoCollection<org.bson.Document> coll = Bot.database.getCollection("polls");
            coll.deleteOne(org.bson.Document.parse("{\"snowflakeID\": \"" + pollId + "\"}"));
            RealtimeEvents.publishPollUpdated(poll.getGuildID(), poll.getSnowflakeID(), "deleted", uId, poll.getState().name());
            return ApiResponse.success("Poll deleted", "/polls/:pollid", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to delete poll", null, "/polls/:pollid", req);
        }
    }

    private Object handlePublishPoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String pollId = req.params(":pollid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls/:pollid/publish", req);

            Map<String, Object> body = req.body() != null && !req.body().isEmpty() ? gson.fromJson(req.body(), Map.class) : new HashMap<>();
            String channelId = (String) body.get("channelId");

            Optional<Poll> opt = PollUtils.findPollByID(pollId);
            if (opt.isEmpty()) return ApiResponse.error("NOT_FOUND", "Poll not found", "pollid", "/polls/:pollid/publish", req);
            Poll template = opt.get();
            if (template.getState() != Poll.State.TEMPLATE) return ApiResponse.error("VALIDATION_ERROR", "Only templates can be published", "pollid", "/polls/:pollid/publish", req);

            ParamValidationResult channelCheck = ParamValidator.requireSnowflake(channelId, "Channel ID");
            if (!channelCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", "channelId is required", "channelId", "/polls/:pollid/publish", req);

            Guild guild = Bot.jda.getGuildById(template.getGuildID());
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls/:pollid/publish", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls/:pollid/publish", req);
            if (!canManagePoll(req, member, template, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to publish poll", "user", "/polls/:pollid/publish", req);

            TextChannel channel = guild.getTextChannelById(channelId);
            if (channel == null) return ApiResponse.error("NOT_FOUND", "Channel not found", "channelId", "/polls/:pollid/publish", req);

            String json = gson.toJson(template);
            Poll instance = gson.fromJson(json, Poll.class);
            instance.setSnowflakeID(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
            instance.setState(Poll.State.INSTANCE);
            instance.setParentTemplateId(template.getSnowflakeID());
            instance.setChannelID(channelId);
            instance.setMessageID(null);
            for (PollChoice c : instance.getChoices().values()) c.setVoterIds(new HashSet<>());

            channel.sendMessage("").useComponentsV2().setComponents(instance.asContainer()).queue(msg -> {
                instance.setMessageID(msg.getId());
                instance.updateSelf();
            });

            instance.updateSelf();
            RealtimeEvents.publishPollUpdated(instance.getGuildID(), instance.getSnowflakeID(), "published", uId, instance.getState().name());
            return ApiResponse.success(instance, "/polls/:pollid/publish", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to publish poll", null, "/polls/:pollid/publish", req);
        }
    }

    private Object handleClosePoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String pollId = req.params(":pollid");
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls/:pollid/close", req);

            Optional<Poll> opt = PollUtils.findPollByID(pollId);
            if (opt.isEmpty()) return ApiResponse.error("NOT_FOUND", "Poll not found", "pollid", "/polls/:pollid/close", req);
            Poll poll = opt.get();
            if (poll.getState() != Poll.State.INSTANCE) return ApiResponse.error("VALIDATION_ERROR", "Poll is not open", "pollid", "/polls/:pollid/close", req);

            Guild guild = Bot.jda.getGuildById(poll.getGuildID());
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls/:pollid/close", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls/:pollid/close", req);
            if (!canManagePoll(req, member, poll, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to close poll", "user", "/polls/:pollid/close", req);

            poll.setState(Poll.State.CLOSED);
            poll.setClosedAt(System.currentTimeMillis() / 1000);
            poll.setClosedBy(uId);
            poll.updateSelf();
            RealtimeEvents.publishPollClosedDiscord(poll.getGuildID(), poll.getSnowflakeID(), uId);
            RealtimeEvents.publishPollUpdated(poll.getGuildID(), poll.getSnowflakeID(), "closed", uId, poll.getState().name());

            if (poll.getChannelID() != null && poll.getMessageID() != null) {
                TextChannel ch = Bot.jda.getTextChannelById(poll.getChannelID());
                if (ch != null) ch.retrieveMessageById(poll.getMessageID()).queue(
                    msg -> msg.editMessage("").useComponentsV2().setComponents(poll.asContainer()).queue(),
                    err -> {}
                );
            }
            return ApiResponse.success(poll, "/polls/:pollid/close", req);
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to close poll", null, "/polls/:pollid/close", req);
        }
    }

    private Object handleExportPoll(Request req, Response res) {
        try {
            String uIdRaw = JwtUtils.extractUserId(req);
            String uId = ParamValidator.convertUserID(uIdRaw);
            String pollId = req.params(":pollid");
            String format = req.queryParams("format");
            if (format == null) format = "json";
            ParamValidationResult userCheck = ParamValidator.requireSnowflake(uId, "User ID");
            if (!userCheck.isOk()) return ApiResponse.error("VALIDATION_ERROR", userCheck.getError(), "user", "/polls/:pollid/export", req);

            Optional<Poll> opt = PollUtils.findPollByID(pollId);
            if (opt.isEmpty()) return ApiResponse.error("NOT_FOUND", "Poll not found", "pollid", "/polls/:pollid/export", req);
            Poll poll = opt.get();
            if (poll.getState() != Poll.State.CLOSED) return ApiResponse.error("VALIDATION_ERROR", "Can only export closed polls", "pollid", "/polls/:pollid/export", req);

            Guild guild = Bot.jda.getGuildById(poll.getGuildID());
            if (guild == null) return ApiResponse.error("NOT_FOUND", "Guild not found", "guild", "/polls/:pollid/export", req);
            Member member = guild.getMemberById(uId);
            if (member == null) return ApiResponse.error("FORBIDDEN", "User is not a member of this guild", "user", "/polls/:pollid/export", req);
            if (!canViewPoll(req, member, guild)) return ApiResponse.error("FORBIDDEN", "Insufficient permissions to export poll", "user", "/polls/:pollid/export", req);

            if ("csv".equalsIgnoreCase(format)) {
                StringBuilder csv = new StringBuilder("choice,label,voterId\n");
                for (PollChoice c : poll.getChoices().values()) {
                    for (String vid : c.getVoterIds()) {
                        csv.append(c.getId()).append(",").append("\"").append(c.getLabel().replace("\"", "\"\"")).append("\"").append(",").append(vid).append("\n");
                    }
                }
                res.type("text/csv");
                return csv.toString();
            } else {
                List<Map<String, Object>> rows = new ArrayList<>();
                for (PollChoice c : poll.getChoices().values()) {
                    for (String vid : c.getVoterIds()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("choiceId", c.getId());
                        row.put("label", c.getLabel());
                        row.put("voterId", vid);
                        rows.add(row);
                    }
                }
                return ApiResponse.success(rows, "/polls/:pollid/export", req);
            }
        } catch (Exception e) {
            Log.logStackTrace(e);
            return ApiResponse.error("INTERNAL_ERROR", "Failed to export poll", null, "/polls/:pollid/export", req);
        }
    }
}

