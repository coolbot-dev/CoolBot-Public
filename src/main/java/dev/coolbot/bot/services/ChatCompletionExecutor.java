package dev.coolbot.bot.services;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.theokanning.openai.completion.chat.*;
import com.theokanning.openai.service.OpenAiService;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GlobalAiConfigUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.RecurringRosterUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.roster.RosterChecks;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.AIKbTools;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Centralized executor for chat completions. Runs completion(s) via OpenRouter,
 * optionally with tools (e.g. web search), and records token usage/costs.
 * Use this for KB draft generation, Discord chat (ModernGPT, @mention), and any other AI text flows.
 */
public class ChatCompletionExecutor {

    /**
     * Optional progress callbacks for streaming "thinking" / "calling tools" to the UI.
     * Used by the analytics chat stream endpoint.
     */
    public interface ProgressListener {
        /** Called at the start of each model round (before the request is sent). */
        void onThinking();
        /** Called when the model requests a tool call. */
        void onToolCall(String toolName);
        /** Called after a tool returns (result length for display, not the full result). */
        void onToolResult(String toolName, int resultLength);
        /** Called when done with the final content. */
        void onDone(String finalContent);
    }

    private static final String OPENROUTER_CHAT_URL = "https://openrouter.ai/api/v1/chat/completions";
    /** Timeout per OpenRouter request. Analytics chat (RAG + tools) can take longer; 5 min reduces "Unable to reach API server" timeouts. */
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(300);
    /** Max chars for a tool result returned to the model; prevents context overflow and timeouts. */
    private static final int MAX_TOOL_RESULT_CHARS = 10_000;
    private static final String INSUFFICIENT_CREDITS_MESSAGE =
            "Insufficient AI credits. Please purchase more credits to continue using AI features.";
    private static final Gson GSON = new Gson();

    private final OpenRouterServiceManager serviceManager;
    private final AIUsageTrackingService usageTracking;

    public ChatCompletionExecutor() {
        this.serviceManager = new OpenRouterServiceManager();
        this.usageTracking = new AIUsageTrackingService();
    }

    public ChatCompletionExecutor(OpenRouterServiceManager serviceManager, AIUsageTrackingService usageTracking) {
        this.serviceManager = serviceManager;
        this.usageTracking = usageTracking;
    }

    /**
     * Runs a single chat completion (no tools). Tracks usage and returns content + token counts.
     */
    public Result complete(String guildId, String userId, String feature, String modelId,
                           List<ChatMessage> messages, Double temperature, Integer maxTokens) {
        return completeWithTools(guildId, userId, feature, modelId, messages, temperature, maxTokens, null, null, 0);
    }

    /**
     * Runs chat completion with optional tools. If tools and toolRunner are non-null and maxToolIterations > 0,
     * runs an agentic loop: on each round, if the model returns a function call, executes it via toolRunner,
     * appends the result, and continues (up to maxToolIterations). Usage is summed across all rounds and tracked once.
     *
     * @param toolRunner Executes a tool by name and JSON args; returns result string. Use {@link #defaultToolRunner()} for web_search + fetch_page.
     */
    @SuppressWarnings("deprecation")
    public Result completeWithTools(String guildId, String userId, String feature, String modelId,
                                    List<ChatMessage> messages, Double temperature, Integer maxTokens,
                                    List<?> tools, ToolRunner toolRunner, int maxToolIterations) {
        return completeWithTools(guildId, userId, feature, modelId, messages, temperature, maxTokens,
                tools, toolRunner, maxToolIterations, null, null);
    }

    /**
     * Same as {@link #completeWithTools(String, String, String, String, List, Double, Integer, List, ToolRunner, int)}
     * but when parentChannelId and member are non-null and the channel is in the guild's AI "admin_tools_channels",
     * includes admin tools (peak activity, top rosters, insights). Admin tool execution requires the member to have
     * permission to view analytics or manage the server.
     */
    @SuppressWarnings("deprecation")
    public Result completeWithTools(String guildId, String userId, String feature, String modelId,
                                    List<ChatMessage> messages, Double temperature, Integer maxTokens,
                                    List<?> tools, ToolRunner toolRunner, int maxToolIterations,
                                    String parentChannelId, Member member) {
        return completeWithTools(guildId, userId, feature, modelId, messages, temperature, maxTokens,
                tools, toolRunner, maxToolIterations, parentChannelId, member, false);
    }

    /**
     * Same as {@link #completeWithTools(String, String, String, String, List, Double, Integer, List, ToolRunner, int, String, Member)}
     * with an extra flag: when {@code allowAdminToolsWithoutChannel} is true, admin tools are included if the member
     * has permission (view analytics or manage server), without requiring the channel to be in admin_tools_channels.
     * Used for the dashboard analytics chat.
     */
    @SuppressWarnings("deprecation")
    public Result completeWithTools(String guildId, String userId, String feature, String modelId,
                                    List<ChatMessage> messages, Double temperature, Integer maxTokens,
                                    List<?> tools, ToolRunner toolRunner, int maxToolIterations,
                                    String parentChannelId, Member member, boolean allowAdminToolsWithoutChannel) {
        return completeWithTools(guildId, userId, feature, modelId, messages, temperature, maxTokens,
                tools, toolRunner, maxToolIterations, parentChannelId, member, allowAdminToolsWithoutChannel, null);
    }

    /**
     * Same as above with an optional progress listener for streaming "thinking" / "calling tools" to the UI.
     */
    @SuppressWarnings("deprecation")
    public Result completeWithTools(String guildId, String userId, String feature, String modelId,
                                    List<ChatMessage> messages, Double temperature, Integer maxTokens,
                                    List<?> tools, ToolRunner toolRunner, int maxToolIterations,
                                    String parentChannelId, Member member, boolean allowAdminToolsWithoutChannel,
                                    ProgressListener progressListener) {
        boolean useTools = tools != null && !tools.isEmpty() && toolRunner != null && maxToolIterations > 0;
        if (useTools) {
            boolean includeAdminTools = member != null && (allowAdminToolsWithoutChannel
                    ? canMemberUseAdminTools(member, guildId)
                    : (parentChannelId != null && isChannelInAdminToolsChannels(guildId, parentChannelId)));
            boolean includeKbTools = member != null && guildHasKbEnabled(guildId);
            boolean includeWebTools = true;
            List<Map<String, Object>> openRouterTools = buildOpenRouterToolsJson(
                includeAdminTools,
                includeKbTools,
                guildId,
                includeWebTools
            );
            if ("mention".equalsIgnoreCase(feature)) {
                int beforeCount = openRouterTools.size();
                openRouterTools = optimizeToolsForMention(openRouterTools);
                Log.info("[ChatCompletionExecutor] Mention tool schema optimized: " + beforeCount + " -> " + openRouterTools.size() + " tools");
            }
            final List<Map<String, Object>> effectiveOpenRouterTools = openRouterTools;
            Log.info("[ChatCompletionExecutor] Tool access resolved guild=" + guildId
                + " channel=" + parentChannelId
                + " member=" + (member != null ? member.getId() : "null")
                + " allowAdminWithoutChannel=" + allowAdminToolsWithoutChannel
                + " includeAdminTools=" + includeAdminTools
                + " includeKbTools=" + includeKbTools
                + " includeWebTools=" + includeWebTools
                + " toolCount=" + effectiveOpenRouterTools.size()
                + " tools=" + String.join(",", extractToolNames(effectiveOpenRouterTools)));
            boolean useGuildRunner = includeAdminTools || includeKbTools || guildId != null;
            ToolRunner effectiveRunner = useGuildRunner
                    ? (toolName, argsJson) -> {
                        if ("get_available_tools".equals(toolName)) {
                            return buildAvailableToolsSummary(effectiveOpenRouterTools);
                        }
                        if ("get_emojis".equals(toolName)) {
                            return AIAdminTools.runGetEmojis(guildId);
                        }
                        if ("get_rag_context".equals(toolName)) {
                            if (!includeAdminTools || !canMemberUseAdminTools(member, guildId)) {
                                return "[RAG context is not available: you need permission to view analytics or manage the server.]";
                            }
                            return AIAdminTools.runGetRagContext(guildId, argsJson);
                        }
                        if ("list_commands".equals(toolName)) {
                            return AIAdminTools.runListCommands(guildId);
                        }
                        if (AIKbTools.isKbTool(toolName)) {
                            if (!includeKbTools) {
                                return "[KB tools are not available in this chat.]";
                            }
                            return AIKbTools.run(guildId, member, toolName, argsJson);
                        }
                        if (AIAdminTools.isAdminTool(toolName)) {
                            if (!includeAdminTools || !canMemberUseAdminTools(member, guildId)) {
                                return "[Admin tools are not available: you need permission to view analytics or manage the server.]";
                            }
                            return AIAdminTools.run(guildId, member, toolName, argsJson);
                        }
                        if ("web_search".equals(toolName) || "fetch_page".equals(toolName)) {
                            if (!includeWebTools) {
                                return "[Web search is not available on your current plan.]";
                            }
                            return defaultToolRunner().run(toolName, argsJson);
                        }
                        return defaultToolRunner().run(toolName, argsJson);
                    }
                    : (toolName, argsJson) -> {
                        if ("get_available_tools".equals(toolName)) {
                            return buildAvailableToolsSummary(effectiveOpenRouterTools);
                        }
                        if ("list_commands".equals(toolName) && guildId != null) {
                            return AIAdminTools.runListCommands(guildId);
                        }
                        if ("web_search".equals(toolName) || "fetch_page".equals(toolName)) {
                            if (!includeWebTools) {
                                return "[Web search is not available on your current plan.]";
                            }
                            return defaultToolRunner().run(toolName, argsJson);
                        }
                        return defaultToolRunner().run(toolName, argsJson);
                    };
            return completeWithToolsOpenRouter(guildId, userId, feature, modelId, messages, temperature, maxTokens,
                    effectiveRunner, maxToolIterations, effectiveOpenRouterTools, progressListener, includeAdminTools);
        }

        OpenRouterServiceManager.Credential credential = serviceManager.resolve(guildId);
        OpenAiService service = serviceManager.getService(credential);
        if (service == null) {
            throw new IllegalStateException("Chat service not available for guild " + guildId);
        }
        List<ChatMessage> currentMessages = new ArrayList<>(messages);
        Map<String, Object> debugDump = new LinkedHashMap<>();
        debugDump.put("feature", feature);
        debugDump.put("guild_id", guildId);
        debugDump.put("user_id", userId);
        debugDump.put("model_id", modelId);
        debugDump.put("temperature", temperature != null ? temperature : 0.7);
        debugDump.put("max_tokens", maxTokens != null ? maxTokens : 2000);
        List<Map<String, Object>> callerMessages = chatMessagesToOpenRouterFormat(currentMessages);
        debugDump.put("input_messages", shallowCopyMessages(callerMessages));
        debugDump.put("input_messages_caller", shallowCopyMessages(callerMessages));
        debugDump.put("input_message_summary", buildInputMessageSummary(callerMessages, callerMessages, false));
        debugDump.put("system_prompts", extractSystemPrompts(callerMessages, false));
        debugDump.put("tools_enabled", false);
        debugDump.put("raw_provider_response_available", false);
        int totalPrompt = 0;
        int totalCompletion = 0;
        String requestId = null;
        String finalContent = "";
        ChatMessage lastMessage = null;

        ChatCompletionRequest.ChatCompletionRequestBuilder builder = ChatCompletionRequest.builder()
                .model(modelId)
                .messages(currentMessages)
                .temperature(temperature != null ? temperature : 0.7)
                .maxTokens(maxTokens != null ? maxTokens : 2000);
        ChatCompletionResult result = service.createChatCompletion(builder.build());
        if (result.getChoices() != null && !result.getChoices().isEmpty()) {
            AssistantMessage assistantMessage = (AssistantMessage) result.getChoices().get(0).getMessage();
            int[] usage = extractUsage(result, currentMessages, assistantMessage);
            totalPrompt = usage[0];
            totalCompletion = usage[1];
            requestId = result.getId();
            finalContent = assistantMessage.getContent();
            if (finalContent == null) finalContent = "";
            lastMessage = assistantMessage;
        }
        boolean tracked = usageTracking.trackUsage(guildId, userId, feature, modelId, totalPrompt, totalCompletion, requestId, credential.guildOwned());
        if (!tracked) {
            finalContent = INSUFFICIENT_CREDITS_MESSAGE;
            lastMessage = null;
        }
        debugDump.put("status", tracked ? "completed" : "insufficient_credits");
        debugDump.put("exit_reason", tracked ? "single_round_completed" : "insufficient_credits");
        debugDump.put("request_id", requestId);
        debugDump.put("final_content", finalContent);
        debugDump.put("prompt_tokens", totalPrompt);
        debugDump.put("completion_tokens", totalCompletion);
        debugDump.put("tracked", tracked);
        debugDump.put("last_message_text", lastMessage != null ? getMessageText(lastMessage) : null);
        writeAiDebugDump("chat_completion", requestId, debugDump);
        return new Result(finalContent, lastMessage, totalPrompt, totalCompletion, tracked, requestId, null, null);
    }

    /**
     * Tool-calling path via direct HTTP to OpenRouter using "tools" and "tool_choice" (avoids deprecated "functions").
     * When progressListener is non-null, invokes it for thinking / tool_call / tool_result / done so the UI can stream status.
     */
    private Result completeWithToolsOpenRouter(String guildId, String userId, String feature, String modelId,
                                               List<ChatMessage> messages, Double temperature, Integer maxTokens,
                                               ToolRunner toolRunner, int maxToolIterations,
                                               List<Map<String, Object>> openRouterTools,
                                               ProgressListener progressListener,
                                               boolean includeAdminTools) {
        OpenRouterServiceManager.Credential credential = serviceManager.resolve(guildId);
        String apiKey = credential.key();
        if (apiKey == null || apiKey.isEmpty()) {
            throw new IllegalStateException("OpenRouter API key not configured for guild " + guildId);
        }
        String logRequestId = UUID.randomUUID().toString();
        long startMs = System.currentTimeMillis();
        Log.info("[ChatCompletionExecutor] start requestId=" + logRequestId + " feature=" + feature + " guildId=" + guildId + " userId=" + userId + " modelId=" + modelId);

        List<Map<String, Object>> callerMessages = chatMessagesToOpenRouterFormat(messages);
        List<Map<String, Object>> requestMessages = shallowCopyMessages(callerMessages);
        int duplicateSystemPromptsRemoved = dedupeDuplicateSystemPrompts(requestMessages);
        String toolsPrompt = buildToolAwarenessPrompt(openRouterTools, includeAdminTools);
        boolean injectedToolAwarenessPrompt = false;
        boolean skippedToolPromptBecausePresent = false;
        if (!toolsPrompt.isBlank() && !containsSystemPrompt(requestMessages, toolsPrompt)) {
            Map<String, Object> toolsSystem = new LinkedHashMap<>();
            toolsSystem.put("role", "system");
            toolsSystem.put("content", toolsPrompt);
            requestMessages.add(0, toolsSystem);
            injectedToolAwarenessPrompt = true;
            Log.info("[ChatCompletionExecutor] Injected tool-awareness prompt for " + openRouterTools.size()
                    + " tools: " + String.join(",", extractToolNames(openRouterTools)));
        } else if (!toolsPrompt.isBlank()) {
            skippedToolPromptBecausePresent = true;
            Log.debug("[ChatCompletionExecutor] Skipped tool-awareness prompt injection (already present).");
        }
        HttpClient client = dev.coolbot.bot.utils.SharedHttp.client();

        int totalPrompt = 0;
        int totalCompletion = 0;
        String requestId = null;
        String finalContent = "";
        int iterations = 0;
        List<String> toolsCalled = new ArrayList<>();
        Map<String, Object> debugDump = new LinkedHashMap<>();
        debugDump.put("feature", feature);
        debugDump.put("guild_id", guildId);
        debugDump.put("user_id", userId);
        debugDump.put("model_id", modelId);
        debugDump.put("temperature", temperature != null ? temperature : 0.7);
        debugDump.put("max_tokens", maxTokens);
        debugDump.put("tools_enabled", true);
        debugDump.put("include_admin_tools", includeAdminTools);
        debugDump.put("available_tools", openRouterTools);
        debugDump.put("input_messages", shallowCopyMessages(requestMessages));
        debugDump.put("input_messages_caller", shallowCopyMessages(callerMessages));
        debugDump.put("input_messages_initial_request", shallowCopyMessages(requestMessages));
        debugDump.put("input_message_summary", buildInputMessageSummary(callerMessages, requestMessages, injectedToolAwarenessPrompt));
        debugDump.put("system_prompts", extractSystemPrompts(requestMessages, injectedToolAwarenessPrompt));
        debugDump.put("initial_request_chars_estimate", estimateMessageChars(requestMessages));
        debugDump.put("largest_messages_initial", summarizeLargestMessages(requestMessages, 5));
        debugDump.put("duplicate_system_prompts_removed", duplicateSystemPromptsRemoved);
        debugDump.put("tool_awareness_prompt_skipped_already_present", skippedToolPromptBecausePresent);
        List<Map<String, Object>> debugRounds = new ArrayList<>();
        List<Map<String, Object>> debugTimeline = new ArrayList<>();
        debugDump.put("rounds", debugRounds);
        debugDump.put("timeline", debugTimeline);
        String exitReason = "unknown";

        while (iterations < maxToolIterations) {
            iterations++;
            Log.debug("[ChatCompletionExecutor] OpenRouter tool round " + iterations + "/" + maxToolIterations
                    + " messageCount=" + requestMessages.size());
            if (progressListener != null) progressListener.onThinking();
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", modelId);
            body.put("messages", requestMessages);
            body.put("tools", openRouterTools);
            body.put("tool_choice", "auto");
            body.put("temperature", temperature != null ? temperature : 0.7);
            // Omit max_tokens; when guild has it set to model context limit, let provider use its default output limit
                String requestBodyJson = GSON.toJson(body);
            Map<String, Object> roundDump = new LinkedHashMap<>();
            roundDump.put("round", iterations);
                roundDump.put("request_body_json", requestBodyJson);
                roundDump.put("request_messages_before_round", shallowCopyMessages(requestMessages));
                Map<String, Integer> roleCounts = countMessagesByRole(requestMessages);
                addTimelineEvent(debugTimeline, "round_start", iterations, Map.of(
                    "message_count", requestMessages.size(),
                    "system_count", roleCounts.getOrDefault("system", 0),
                    "assistant_count", roleCounts.getOrDefault("assistant", 0),
                    "user_count", roleCounts.getOrDefault("user", 0),
                    "tool_count", roleCounts.getOrDefault("tool", 0)
                ));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(OPENROUTER_CHAT_URL))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .timeout(HTTP_TIMEOUT)
                    .POST(HttpRequest.BodyPublishers.ofString(requestBodyJson, StandardCharsets.UTF_8))
                    .build();
            String responseBody = sendWithRetry(client, request, 2);
            roundDump.put("raw_response", responseBody);

            JsonObject root = JsonParser.parseString(responseBody).getAsJsonObject();
            if (requestId == null && root.has("id")) requestId = root.get("id").getAsString();
            if (root.has("usage")) {
                JsonObject usage = root.getAsJsonObject("usage");
                if (usage.has("prompt_tokens")) totalPrompt += usage.get("prompt_tokens").getAsInt();
                if (usage.has("completion_tokens")) totalCompletion += usage.get("completion_tokens").getAsInt();
            }
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                exitReason = "provider_returned_no_choices";
                break;
            }
            JsonObject choice = choices.get(0).getAsJsonObject();
            JsonObject message = choice.getAsJsonObject("message");
            if (message.has("reasoning") && !message.get("reasoning").isJsonNull()) {
                roundDump.put("reasoning", message.get("reasoning").toString());
            }
            String content = message.has("content") && !message.get("content").isJsonNull() ? message.get("content").getAsString() : null;
            if (content == null) content = "";
                int toolCallCount = (message.has("tool_calls") && message.get("tool_calls").isJsonArray())
                    ? message.getAsJsonArray("tool_calls").size()
                    : 0;
                Log.debug("[ChatCompletionExecutor] OpenRouter round " + iterations
                    + " returned contentLength=" + content.length()
                    + " toolCalls=" + toolCallCount);
            addTimelineEvent(debugTimeline, "assistant_response", iterations, Map.of(
                    "content_length", content.length(),
                    "content_preview", previewForDebug(content, 240),
                    "tool_call_count", toolCallCount
            ));

            // Append assistant message to requestMessages for next round
            Map<String, Object> assistantMsg = new LinkedHashMap<>();
            assistantMsg.put("role", "assistant");
            assistantMsg.put("content", content.isEmpty() ? null : content);
            if (message.has("tool_calls") && message.get("tool_calls").isJsonArray()) {
                JsonArray toolCalls = message.getAsJsonArray("tool_calls");
                List<Map<String, Object>> toolCallsList = new ArrayList<>();
                for (JsonElement el : toolCalls) {
                    JsonObject tc = el.getAsJsonObject();
                    Map<String, Object> tcMap = new LinkedHashMap<>();
                    tcMap.put("id", tc.has("id") ? tc.get("id").getAsString() : "");
                    tcMap.put("type", "function");
                    Map<String, Object> fn = new LinkedHashMap<>();
                    if (tc.has("function")) {
                        JsonObject f = tc.getAsJsonObject("function");
                        String toolName = f.has("name") ? f.get("name").getAsString() : "";
                        String rawArgs = f.has("arguments") ? f.get("arguments").getAsString() : "{}";
                        fn.put("name", toolName);
                        fn.put("arguments", normalizeToolArguments(rawArgs, toolName));
                    }
                    tcMap.put("function", fn);
                    toolCallsList.add(tcMap);
                }
                assistantMsg.put("tool_calls", toolCallsList);
            }
            requestMessages.add(assistantMsg);

            // Always keep latest assistant text (so we don't lose it if we hit max iterations)
            finalContent = content != null ? content : "";

            JsonArray toolCalls = message.has("tool_calls") ? message.getAsJsonArray("tool_calls") : null;
            if (toolCalls == null || toolCalls.isEmpty()) {
                exitReason = "assistant_returned_final_text";
                roundDump.put("tool_calls", List.of());
                roundDump.put("assistant_content", content);
                roundDump.put("request_messages_after_round", shallowCopyMessages(requestMessages));
                debugRounds.add(roundDump);
                break;
            }

            List<Map<String, Object>> roundToolCalls = new ArrayList<>();

            for (JsonElement el : toolCalls) {
                JsonObject tc = el.getAsJsonObject();
                String callId = tc.has("id") ? tc.get("id").getAsString() : "call_0";
                String toolName = "";
                String argsJson = "{}";
                if (tc.has("function")) {
                    JsonObject f = tc.getAsJsonObject("function");
                    toolName = f.has("name") ? f.get("name").getAsString() : "";
                    String rawArgs = f.has("arguments") ? f.get("arguments").getAsString() : "{}";
                    argsJson = normalizeToolArguments(rawArgs, toolName);
                }
                addTimelineEvent(debugTimeline, "tool_call", iterations, Map.of(
                        "tool_name", toolName,
                        "call_id", callId,
                        "args_preview", previewForDebug(argsJson, 400)
                ));
                // request_user_input is not executed here; we return pending state so the client can show a modal
                if ("request_user_input".equals(toolName)) {
                    PendingUserInput pending = parsePendingUserInput(callId, argsJson, requestMessages);
                    if (pending != null) {
                        Map<String, Object> toolDump = new LinkedHashMap<>();
                        toolDump.put("call_id", callId);
                        toolDump.put("tool_name", toolName);
                        toolDump.put("args_json", argsJson);
                        toolDump.put("result_type", "pending_user_input");
                        toolDump.put("pending_title", pending.title);
                        toolDump.put("pending_fields", pending.fields);
                        roundToolCalls.add(toolDump);
                        roundDump.put("tool_calls", roundToolCalls);
                        roundDump.put("assistant_content", content);
                        roundDump.put("request_messages_after_round", shallowCopyMessages(requestMessages));
                        debugRounds.add(roundDump);
                        debugDump.put("status", "pending_user_input");
                        addTimelineEvent(debugTimeline, "pending_user_input", iterations, Map.of(
                            "title", pending.title,
                            "field_count", pending.fields != null ? pending.fields.size() : 0
                        ));
                        Log.info("[ChatCompletionExecutor] returning pendingUserInput for tool_call id=" + callId);
                        String pendingContent = content != null && !content.isBlank()
                                ? content
                                : "I need a few details from you before I can continue.";
                        boolean tracked = usageTracking.trackUsage(guildId, userId, feature, modelId, totalPrompt, totalCompletion, requestId, credential.guildOwned());
                        if (!tracked) {
                            pendingContent = INSUFFICIENT_CREDITS_MESSAGE;
                            pending = null;
                            debugDump.put("status", "insufficient_credits");
                            debugDump.put("exit_reason", "insufficient_credits_pending_user_input");
                        } else {
                            debugDump.put("status", "pending_user_input");
                            debugDump.put("exit_reason", "pending_user_input");
                        }
                        if (progressListener != null) progressListener.onDone(pendingContent);
                        debugDump.put("request_id", requestId != null ? requestId : logRequestId);
                        debugDump.put("final_content", pendingContent);
                        debugDump.put("prompt_tokens", totalPrompt);
                        debugDump.put("completion_tokens", totalCompletion);
                        debugDump.put("tracked", tracked);
                        writeAiDebugDump("chat_completion_tools", requestId != null ? requestId : logRequestId, debugDump);
                        return new Result(pendingContent, null, totalPrompt, totalCompletion, tracked, requestId, tracked ? pending : null, null);
                    }
                }
                // roster_edit_and_publish: prepare roster for publish and return pending confirmation (preview + buttons)
                if ("roster_edit_and_publish".equals(toolName)) {
                    PrepareRosterPublishResult prepareResult = parseAndPrepareRosterPublish(guildId, userId, argsJson);
                    if (prepareResult.pending != null) {
                        Map<String, Object> toolDump = new LinkedHashMap<>();
                        toolDump.put("call_id", callId);
                        toolDump.put("tool_name", toolName);
                        toolDump.put("args_json", argsJson);
                        toolDump.put("result_type", "pending_roster_publish");
                        toolDump.put("pending_roster_id", prepareResult.pending.rosterId);
                        toolDump.put("pending_channel_id", prepareResult.pending.channelId);
                        roundToolCalls.add(toolDump);
                        roundDump.put("tool_calls", roundToolCalls);
                        roundDump.put("assistant_content", content);
                        roundDump.put("request_messages_after_round", shallowCopyMessages(requestMessages));
                        debugRounds.add(roundDump);
                        debugDump.put("status", "pending_roster_publish");
                        addTimelineEvent(debugTimeline, "pending_roster_publish", iterations, Map.of(
                            "roster_id", prepareResult.pending.rosterId,
                            "channel_id", prepareResult.pending.channelId
                        ));
                        Log.info("[ChatCompletionExecutor] returning pendingRosterPublish for rosterId=" + prepareResult.pending.rosterId);
                        String pendingContent = content != null && !content.isBlank()
                                ? content
                                : "I prepared a roster publish preview. Please confirm to publish or cancel.";
                        boolean tracked = usageTracking.trackUsage(guildId, userId, feature, modelId, totalPrompt, totalCompletion, requestId, credential.guildOwned());
                        if (!tracked) {
                            pendingContent = INSUFFICIENT_CREDITS_MESSAGE;
                            debugDump.put("status", "insufficient_credits");
                            debugDump.put("exit_reason", "insufficient_credits_pending_roster_publish");
                        } else {
                            debugDump.put("status", "pending_roster_publish");
                            debugDump.put("exit_reason", "pending_roster_publish");
                        }
                        if (progressListener != null) progressListener.onDone(pendingContent);
                        debugDump.put("request_id", requestId != null ? requestId : logRequestId);
                        debugDump.put("final_content", pendingContent);
                        debugDump.put("prompt_tokens", totalPrompt);
                        debugDump.put("completion_tokens", totalCompletion);
                        debugDump.put("tracked", tracked);
                        writeAiDebugDump("chat_completion_tools", requestId != null ? requestId : logRequestId, debugDump);
                        return new Result(pendingContent, null, totalPrompt, totalCompletion, tracked, requestId, null, tracked ? prepareResult.pending : null);
                    }
                    if (prepareResult.error != null) {
                        Map<String, Object> toolDump = new LinkedHashMap<>();
                        toolDump.put("call_id", callId);
                        toolDump.put("tool_name", toolName);
                        toolDump.put("args_json", argsJson);
                        toolDump.put("error", prepareResult.error);
                        roundToolCalls.add(toolDump);
                        String errorResult = truncateToolResult("[Error: " + prepareResult.error + "]");
                        Map<String, Object> toolMsg = new LinkedHashMap<>();
                        toolMsg.put("role", "tool");
                        toolMsg.put("tool_call_id", callId);
                        toolMsg.put("content", errorResult);
                        requestMessages.add(toolMsg);
                        addTimelineEvent(debugTimeline, "tool_result_error", iterations, Map.of(
                                "tool_name", toolName,
                                "call_id", callId,
                                "error", prepareResult.error
                        ));
                        continue;
                    }
                }
                String argsPreview = argsJson != null && argsJson.length() > 400 ? argsJson.substring(0, 400) + "..." : argsJson;
                toolsCalled.add(toolName);
                Log.info("[ChatCompletionExecutor] tool_call requestId=" + logRequestId + " name=" + toolName + " args=" + argsPreview);
                if (progressListener != null) progressListener.onToolCall(toolName);
                String toolResult;
                String fullToolResult;
                long toolStartMs = System.currentTimeMillis();
                long toolDurationMs;
                try {
                    toolResult = toolRunner.run(toolName, argsJson);
                    fullToolResult = toolResult;
                    toolDurationMs = System.currentTimeMillis() - toolStartMs;
                    String resultPreview = toolResult != null && toolResult.length() > 400 ? toolResult.substring(0, 400) + "..." : toolResult;
                    Log.info("[ChatCompletionExecutor] tool_result name=" + toolName + " length=" + (toolResult != null ? toolResult.length() : 0) + " preview=" + resultPreview);
                    if (progressListener != null) progressListener.onToolResult(toolName, toolResult != null ? toolResult.length() : 0);
                } catch (Exception e) {
                    toolDurationMs = System.currentTimeMillis() - toolStartMs;
                    Log.warn("Tool execution failed for " + toolName + ": " + e.getMessage());
                    toolResult = "[Error: " + e.getMessage() + "]";
                    fullToolResult = toolResult;
                    if (progressListener != null) progressListener.onToolResult(toolName, 0);
                }
                Map<String, Object> toolDump = new LinkedHashMap<>();
                toolDump.put("call_id", callId);
                toolDump.put("tool_name", toolName);
                toolDump.put("args_json", argsJson);
                toolDump.put("tool_result_full", fullToolResult);
                toolDump.put("duration_ms", toolDurationMs);
                roundToolCalls.add(toolDump);
                addTimelineEvent(debugTimeline, "tool_result", iterations, Map.of(
                        "tool_name", toolName,
                        "call_id", callId,
                        "result_length", fullToolResult != null ? fullToolResult.length() : 0,
                        "duration_ms", toolDurationMs,
                        "result_preview", previewForDebug(fullToolResult, 240)
                ));
                String truncatedToolResult = truncateToolResult(toolResult);
                boolean wasTruncated = fullToolResult != null && fullToolResult.length() > MAX_TOOL_RESULT_CHARS;
                toolDump.put("truncated", wasTruncated);
                toolResult = truncatedToolResult;
                Map<String, Object> toolMsg = new LinkedHashMap<>();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", callId);
                toolMsg.put("content", toolResult);
                requestMessages.add(toolMsg);
            }
            roundDump.put("tool_calls", roundToolCalls);
            roundDump.put("assistant_content", content);
            roundDump.put("request_messages_after_round", shallowCopyMessages(requestMessages));
            debugRounds.add(roundDump);
            // Tell the model how many tool rounds remain and that it must produce a final text reply
            int remaining = maxToolIterations - iterations;
            boolean hasFinalText = finalContent != null && !finalContent.isBlank();
            if (remaining >= 0 && !hasFinalText) {
                Map<String, Object> reminderMsg = new LinkedHashMap<>();
                reminderMsg.put("role", "system");
                String reminder = remaining <= 1
                        ? "Tool rounds remaining: " + remaining + ". You must stop calling tools and provide your final text answer to the user now."
                        : "Tool rounds remaining: " + remaining + ". Continue only if needed, then provide a final text answer before rounds run out.";
                reminderMsg.put("content", reminder);
                requestMessages.add(reminderMsg);
                addTimelineEvent(debugTimeline, "system_reminder_added", iterations, Map.of(
                    "remaining_rounds", remaining,
                    "content", reminder
                ));
            }
        }

        if ("unknown".equals(exitReason) && iterations >= maxToolIterations) {
            exitReason = "max_tool_iterations_reached";
        }

        // If we hit max iterations or the model returned only tool_calls with no text, show a fallback so the user isn't left with empty content
        if ((finalContent == null || finalContent.isBlank()) && requestMessages.stream().anyMatch(m -> "tool".equals(m.get("role")))) {
            finalContent = "I used the tools to look that up but didn't get a final summary back. Please try asking again or rephrase your question. (Reply was truncated due to many tool calls.)";
            if ("unknown".equals(exitReason)) exitReason = "tool_rounds_exhausted_without_final_text";
        }
        String contentToReturn = finalContent != null ? finalContent : "";

        if (totalPrompt == 0 && totalCompletion == 0 && !requestMessages.isEmpty()) {
            long chars = 0;
            for (Map<String, Object> m : requestMessages) {
                Object c = m.get("content");
                if (c != null) chars += c.toString().length();
            }
            totalPrompt = (int) (chars / 4.0);
            totalCompletion = (int) ((finalContent != null ? finalContent.length() : 0) / 4.0);
        }
        long durationMs = System.currentTimeMillis() - startMs;
        Log.info("[ChatCompletionExecutor] done requestId=" + (requestId != null ? requestId : logRequestId)
                + " feature=" + feature + " guildId=" + guildId + " userId=" + userId + " modelId=" + modelId
                + " promptTokens=" + totalPrompt + " completionTokens=" + totalCompletion
                + " toolsCalled=" + String.join(",", toolsCalled) + " durationMs=" + durationMs);
        boolean tracked = usageTracking.trackUsage(guildId, userId, feature, modelId, totalPrompt, totalCompletion, requestId, credential.guildOwned());
        if (!tracked) {
            contentToReturn = INSUFFICIENT_CREDITS_MESSAGE;
            if ("unknown".equals(exitReason)) exitReason = "insufficient_credits";
        }
        if (progressListener != null) progressListener.onDone(contentToReturn);
        debugDump.put("status", tracked ? "completed" : "insufficient_credits");
        debugDump.put("exit_reason", exitReason);
        debugDump.put("request_id", requestId != null ? requestId : logRequestId);
        debugDump.put("final_content", contentToReturn);
        debugDump.put("prompt_tokens", totalPrompt);
        debugDump.put("completion_tokens", totalCompletion);
        debugDump.put("tools_called", toolsCalled);
        debugDump.put("tool_call_count_total", toolsCalled.size());
        debugDump.put("duration_ms", durationMs);
        debugDump.put("tracked", tracked);
        debugDump.put("final_request_messages", shallowCopyMessages(requestMessages));
        writeAiDebugDump("chat_completion_tools", requestId != null ? requestId : logRequestId, debugDump);
        return new Result(contentToReturn, null, totalPrompt, totalCompletion, tracked, requestId, null, null);
    }

    private List<Map<String, Object>> chatMessagesToOpenRouterFormat(List<ChatMessage> messages) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ChatMessage m : messages) {
            Map<String, Object> map = new LinkedHashMap<>();
            String role = "user";
            if (m instanceof SystemMessage) role = "system";
            else if (m instanceof AssistantMessage) role = "assistant";
            else if (m instanceof FunctionMessage) role = "tool";
            map.put("role", role);
            String text = getMessageText(m);
            map.put("content", text);
            if ("tool".equals(role)) map.put("tool_call_id", "legacy");
            out.add(map);
        }
        return out;
    }

    private List<Map<String, Object>> buildOpenRouterToolsJson(
        boolean includeAdminTools,
        boolean includeKbTools,
        String guildId,
        boolean includeWebTools
    ) {
        List<Map<String, Object>> tools = new ArrayList<>();
        if (includeWebTools) {
            Map<String, Object> webSearch = new LinkedHashMap<>();
            webSearch.put("type", "function");
            Map<String, Object> wsFunc = new LinkedHashMap<>();
            wsFunc.put("name", "web_search");
            wsFunc.put("description", "Search the web for current information. Use a short query (a few key terms only); avoid long lists or full sentences.");
            Map<String, Object> wsParams = new LinkedHashMap<>();
            wsParams.put("type", "object");
            Map<String, Object> wsProps = new LinkedHashMap<>();
            wsProps.put("query", Map.of("type", "string", "description", "Brief search query: a few key terms only (e.g. 'Star Citizen Jumptown event'). Do not paste long lists or full sentences."));
            wsParams.put("properties", wsProps);
            wsParams.put("required", List.of("query"));
            wsFunc.put("parameters", wsParams);
            webSearch.put("function", wsFunc);
            tools.add(webSearch);

            Map<String, Object> fetchPage = new LinkedHashMap<>();
            fetchPage.put("type", "function");
            Map<String, Object> fpFunc = new LinkedHashMap<>();
            fpFunc.put("name", "fetch_page");
            fpFunc.put("description", "Fetch the content of a URL. The server may return markdown when requested. Use after web_search to read a specific page.");
            Map<String, Object> fpParams = new LinkedHashMap<>();
            fpParams.put("type", "object");
            fpParams.put("properties", Map.of("url", Map.of("type", "string", "description", "Full URL to fetch")));
            fpParams.put("required", List.of("url"));
            fpFunc.put("parameters", fpParams);
            fetchPage.put("function", fpFunc);
            tools.add(fetchPage);
        }

        // request_user_input: agent can ask the user for input via a modal (text + dropdowns)
        Map<String, Object> requestInput = new LinkedHashMap<>();
        requestInput.put("type", "function");
        Map<String, Object> riFunc = new LinkedHashMap<>();
        riFunc.put("name", "request_user_input");
        riFunc.put("description", "Ask the user to fill out a form (modal) with text fields and/or dropdowns. Use when you need the user to choose an option or enter text before you can continue. The user will see a form with the fields you specify; you will receive their answers and can continue. Max 5 fields (Discord limit).");
        Map<String, Object> riParams = new LinkedHashMap<>();
        riParams.put("type", "object");
        Map<String, Object> riProps = new LinkedHashMap<>();
        riProps.put("title", Map.of("type", "string", "description", "Modal title (max 45 characters)"));
        Map<String, Object> fieldsDesc = new LinkedHashMap<>();
        fieldsDesc.put("type", "array");
        fieldsDesc.put("description", "Up to 5 fields. Each: id (string), label (string), type (\"text\" or \"dropdown\"). For text: optional style (\"short\"|\"paragraph\"), placeholder, required (bool), default_value, min_length, max_length. For dropdown: options (array of {value, label} or strings), required, default_value.");
        Map<String, Object> fieldItems = new LinkedHashMap<>();
        fieldItems.put("type", "object");
        Map<String, Object> fieldItemProps = new LinkedHashMap<>();
        fieldItemProps.put("id", Map.of("type", "string", "description", "Unique key for this field in the result"));
        fieldItemProps.put("label", Map.of("type", "string", "description", "Label shown in the form (max 45 chars)"));
        fieldItemProps.put("type", Map.of("type", "string", "description", "One of: text, dropdown"));
        fieldItemProps.put("style", Map.of("type", "string", "description", "For text: short or paragraph"));
        fieldItemProps.put("placeholder", Map.of("type", "string", "description", "Placeholder for text field"));
        fieldItemProps.put("required", Map.of("type", "boolean", "description", "Whether the field is required"));
        fieldItemProps.put("default_value", Map.of("type", "string", "description", "Default value"));
        fieldItemProps.put("options", Map.of("type", "array", "description", "For dropdown: array of {value, label} or strings"));
        fieldItems.put("properties", fieldItemProps);
        fieldsDesc.put("items", fieldItems);
        riProps.put("fields", fieldsDesc);
        riParams.put("properties", riProps);
        riParams.put("required", List.of("title", "fields"));
        riFunc.put("parameters", riParams);
        requestInput.put("function", riFunc);
        tools.add(requestInput);

        if (includeAdminTools) {
            addAdminTool(tools, "admin_analytics",
                    "Analytics: peak_activity_times (when to host events), top_rosters_by_attendance (popular events; use since_days for recent), insights_summary, top_users_by_engagement, guild_analytics_summary. Use action param; optional: limit, since_days, min_attendances, format, include_trend.",
                    Map.of(
                            "action", Map.of("type", "string", "description", "One of: peak_activity_times, top_rosters_by_attendance, insights_summary, top_users_by_engagement, guild_analytics_summary"),
                            "limit", Map.of("type", "integer", "description", "Max items (rosters/users); default 10"),
                            "since_days", Map.of("type", "integer", "description", "For top_rosters_by_attendance: only attendances in last N days; omit for all-time"),
                            "min_attendances", Map.of("type", "integer", "description", "Min attendance count for top rosters"),
                            "format", Map.of("type", "string", "description", "For insights_summary: 'short' for bullet list only"),
                            "include_trend", Map.of("type", "boolean", "description", "For guild_analytics_summary: include week-over-week trend")),
                    List.of("action"));

            addAdminTool(tools, "admin_rosters",
                    "Rosters/events: list, details, search (fuzzy by roster title/name with optional linked/draft/template filters), top_by_attendance, signup_summary, slow_summary, recurrence_status. List excludes templates and drafts by default; use include_templates: true to include and label them. For list, use upcoming_only: true for upcoming events only. Use action param; for details/signup_summary/recurrence_status pass roster_id. For search pass query and optional roster_type or roster_types.",
                    Map.ofEntries(
                            Map.entry("action", Map.of("type", "string", "description", "One of: list, details, search, top_by_attendance, signup_summary, slow_summary, recurrence_status")),
                            Map.entry("roster_id", Map.of("type", "string", "description", "Required for details, signup_summary, recurrence_status")),
                            Map.entry("query", Map.of("type", "string", "description", "For search: fuzzy query (partial roster name/topic)")),
                            Map.entry("roster_type", Map.of("type", "string", "description", "For search: linked|draft|template|all (default all)")),
                            Map.entry("roster_types", Map.of("type", "array", "description", "For search: array of roster types to include")),
                            Map.entry("limit", Map.of("type", "integer", "description", "Max rosters to return")),
                            Map.entry("upcoming_only", Map.of("type", "boolean", "description", "For list: true = only future rosters")),
                            Map.entry("include_templates", Map.of("type", "boolean", "description", "For list: true = include templates and drafts (labeled); default false excludes them")),
                            Map.entry("since_days", Map.of("type", "integer", "description", "For top_by_attendance: last N days; omit for all-time")),
                            Map.entry("min_attendances", Map.of("type", "integer", "description", "For top_by_attendance")),
                            Map.entry("max_rosters", Map.of("type", "integer", "description", "For slow_summary: max upcoming rosters to consider"))),
                    List.of("action"));

            addAdminTool(tools, "roster_edit_and_publish",
                    "Create or update a roster and then publish it with confirmation. Accepts template roster IDs (creates new draft from template) or draft roster IDs (edits that draft). Linked/published rosters are not supported for this tool. owner_id is required and must be the requesting user id. For template creation: user must have roster create permission. For draft edits: users can edit their own drafts; users with manage role can edit others. Pass roster_id. Optional: channel_id (where to publish), start_time_iso (ISO 8601), name, description.",
                    Map.of(
                            "roster_id", Map.of("type", "string", "description", "ID of a template roster or a draft roster"),
                            "owner_id", Map.of("type", "string", "description", "Required: requesting user id. Must match the current user id."),
                            "channel_id", Map.of("type", "string", "description", "Discord channel ID where to publish; omit to use server default"),
                            "start_time_iso", Map.of("type", "string", "description", "Event start time in ISO 8601 (e.g. 2025-03-15T19:00:00Z)"),
                            "name", Map.of("type", "string", "description", "Override roster name before publishing"),
                            "description", Map.of("type", "string", "description", "Override roster description before publishing")),
                    List.of("roster_id", "owner_id"));

            addAdminTool(tools, "admin_server",
                    "Server info: channels, features, guild_info, roles, pinned_messages (needs channel_id), voice_usage, my_context, kb_article (needs article_id or slug). Use action param.",
                    Map.of(
                            "action", Map.of("type", "string", "description", "One of: channels, features, guild_info, roles, pinned_messages, voice_usage, my_context, kb_article"),
                            "channel_id", Map.of("type", "string", "description", "Required for pinned_messages"),
                            "type", Map.of("type", "string", "description", "For channels: 'text' or 'voice'"),
                            "include_id", Map.of("type", "boolean", "description", "For channels: include channel IDs"),
                            "include_topic", Map.of("type", "boolean", "description", "For channels: include channel topic"),
                            "limit", Map.of("type", "integer", "description", "For roles: max roles"),
                            "article_id", Map.of("type", "string", "description", "For kb_article: article ID or slug"),
                            "slug", Map.of("type", "string", "description", "For kb_article: article slug"),
                            "max_content_chars", Map.of("type", "integer", "description", "For kb_article: max content length")),
                    List.of("action"));
        }
        if (guildId != null) {
            addAdminTool(tools, "get_emojis",
                    "List this server's custom emojis (name and id). Use so your replies can include server emojis in :name: format.",
                    Map.of(), List.of());
            addAdminTool(tools, "list_commands",
                    "List available slash commands for this server (e.g. /roster list, /help). Call when you want to suggest a command - only suggest commands from this list; do not invent commands like /rosters top --since 30.",
                    Map.of(), List.of());
            if (includeAdminTools) {
                addAdminTool(tools, "get_rag_context",
                        "Search this server's indexed messages and knowledge base by meaning. Returns relevant snippets with dates. Use when you need server context (what was said, policy, how-to) and you're not in a place that auto-injects it.",
                        Map.of("query", Map.of("type", "string", "description", "Search query (e.g. user's question or topic)"),
                                "limit", Map.of("type", "integer", "description", "Max hits per source (default 30)"),
                                "max_chars", Map.of("type", "integer", "description", "Max total context length (default 3500)")), List.of("query"));
            }
        }
        if (includeKbTools) {
            addAdminTool(tools, "search_kb",
                    "Search this server's knowledge base by meaning. Returns articles the user can view. Use when the user asks about server docs or KB.",
                    Map.of("query", Map.of("type", "string", "description", "Search query"), "limit", Map.of("type", "integer", "description", "Max results (default 10)")), List.of("query"));
            addAdminTool(tools, "list_kb_articles",
                    "List knowledge base articles (titles and slugs). Optionally filter by category. Use when the user asks what articles exist.",
                    Map.of("limit", Map.of("type", "integer", "description", "Max number (default 20)"), "category", Map.of("type", "string", "description", "Optional category filter")), List.of());
        }
        addAdminTool(tools, "get_available_tools",
                "List the tools available in this chat with a one-line description each. Call when you want to confirm what you can use.",
                Map.of(), List.of());
        return tools;
    }

    private static String buildAvailableToolsSummary(List<Map<String, Object>> tools) {
        if (tools == null || tools.isEmpty()) return "No tools available.";
        StringBuilder sb = new StringBuilder("Available tools:\n");
        for (Map<String, Object> tool : tools) {
            if (tool == null) continue;
            Object functionObj = tool.get("function");
            if (!(functionObj instanceof Map<?, ?> functionMap)) continue;
            String name = functionMap.get("name") != null ? String.valueOf(functionMap.get("name")).trim() : "";
            if (name.isEmpty()) continue;
            String description = functionMap.get("description") != null ? String.valueOf(functionMap.get("description")).trim() : "";
            sb.append("- ").append(name);
            if (!description.isEmpty()) sb.append(" - ").append(description.length() > 80 ? description.substring(0, 77) + "..." : description);
            sb.append("\n");
        }
        return sb.toString();
    }

    private static List<String> extractToolNames(List<Map<String, Object>> tools) {
        List<String> names = new ArrayList<>();
        if (tools == null) return names;
        for (Map<String, Object> tool : tools) {
            if (tool == null) continue;
            Object functionObj = tool.get("function");
            if (!(functionObj instanceof Map<?, ?> functionMap)) continue;
            Object nameObj = functionMap.get("name");
            if (nameObj == null) continue;
            String name = String.valueOf(nameObj).trim();
            if (!name.isEmpty()) names.add(name);
        }
        return names;
    }

    private static String buildToolAwarenessPrompt(List<Map<String, Object>> tools, boolean includeAdminTools) {
        if (tools == null || tools.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("You can call tools in this chat. Use a tool only when it helps answer the user accurately. ");
        sb.append("When tool data is enough, provide a direct final answer. Available tools:\n");
        for (Map<String, Object> tool : tools) {
            if (tool == null) continue;
            Object functionObj = tool.get("function");
            if (!(functionObj instanceof Map<?, ?> functionMap)) continue;

            String name = functionMap.get("name") != null ? String.valueOf(functionMap.get("name")) : "";
            if (name.isBlank()) continue;
            String description = functionMap.get("description") != null ? String.valueOf(functionMap.get("description")) : "";

            List<String> argNames = new ArrayList<>();
            Object parametersObj = functionMap.get("parameters");
            if (parametersObj instanceof Map<?, ?> paramsMap) {
                Object propsObj = paramsMap.get("properties");
                if (propsObj instanceof Map<?, ?> propsMap) {
                    for (Object key : propsMap.keySet()) {
                        if (key == null) continue;
                        String argName = String.valueOf(key).trim();
                        if (!argName.isEmpty()) argNames.add(argName);
                    }
                }
            }
            sb.append("- ").append(name);
            if (!argNames.isEmpty()) {
                sb.append("(").append(String.join(", ", argNames)).append(")");
            }
            if (!description.isBlank()) {
                sb.append(" - ").append(previewForDebug(description, 160));
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }

    private static void addAdminTool(List<Map<String, Object>> tools, String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("type", "function");
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("name", name);
        f.put("description", description);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", properties);
        params.put("required", required);
        f.put("parameters", params);
        t.put("function", f);
        tools.add(t);
    }

    private static boolean guildHasKbEnabled(String guildId) {
        if (guildId == null) return false;
        GuildConfig config = GuildsUtils.findGuildByID(guildId);
        if (config == null) return false;
        GuildFeature f = config.getFeature(GuildFeatureType.GUILD_KB);
        return f != null && f.isEnabled();
    }

    /** Used by MessageListener to choose analytics vs mention_reply prompt and tool rounds. */
    public static boolean isChannelInAdminToolsChannels(String guildId, String channelId) {
        if (guildId == null || channelId == null) return false;
        GuildConfig config = GuildsUtils.findGuildByID(guildId);
        if (config == null) return false;
        GuildFeature aiFeature = config.getFeature(GuildFeatureType.AI);
        if (aiFeature == null || !aiFeature.isEnabled()) return false;
        var adminChannels = aiFeature.getOption("admin_tools_channels");
        if (adminChannels == null) return false;
        List<String> values = adminChannels.getValues();
        return values != null && values.contains(channelId);
    }

    private static boolean canMemberUseAdminTools(Member member, String guildId) {
        if (member == null || guildId == null) return false;
        if (member.isOwner()) return true;
        if (member.hasPermission(Permission.MANAGE_SERVER)) return true;
        GuildManager gm = Bot.guildManagers.get(guildId);
        if (gm == null) return false;
        GuildConfig config = gm.getConfig();
        if (config == null) return false;
        GuildFeature analyticsFeature = config.getFeature(GuildFeatureType.ANALYTICS);
        if (analyticsFeature == null || !analyticsFeature.isEnabled()) return false;
        List<String> viewRoleIds = analyticsFeature.getOption("view_role").getValues();
        if (viewRoleIds == null || viewRoleIds.isEmpty()) return false;
        for (String roleId : viewRoleIds) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            var role = member.getGuild().getRoleById(roleId);
            if (role != null && member.getRoles().contains(role)) return true;
        }
        return false;
    }

    /**
     * Extracts prompt and completion token counts from the API result; falls back to character-based estimate if unavailable.
     */
    private int[] extractUsage(ChatCompletionResult result, List<ChatMessage> messages, ChatMessage assistantMessage) {
        int promptTokens = 0;
        int completionTokens = 0;
        try {
            Object usageObj = result.getUsage();
            if (usageObj != null) {
                java.lang.reflect.Method getPrompt = usageObj.getClass().getMethod("getPromptTokens");
                java.lang.reflect.Method getCompletion = usageObj.getClass().getMethod("getCompletionTokens");
                Object p = getPrompt.invoke(usageObj);
                Object c = getCompletion.invoke(usageObj);
                if (p instanceof Number) promptTokens = ((Number) p).intValue();
                if (c instanceof Number) completionTokens = ((Number) c).intValue();
            }
        } catch (Exception e) {
            Log.debug("Could not extract usage from API: " + e.getMessage());
        }

        if (promptTokens == 0 && completionTokens == 0) {
            long promptChars = 0;
            for (ChatMessage m : messages) {
                String t = getMessageText(m);
                promptChars += t != null ? t.length() : 0;
            }
            promptTokens = (int) (promptChars / 4.0);
            String assistantText = assistantMessage != null ? getMessageText(assistantMessage) : "";
            completionTokens = (int) ((assistantText != null ? assistantText.length() : 0) / 4.0);
            Log.debug("Using estimated token counts: prompt=" + promptTokens + ", completion=" + completionTokens);
        }
        return new int[]{ promptTokens, completionTokens };
    }

    private static String getMessageText(ChatMessage m) {
        try {
            java.lang.reflect.Method getText = m.getClass().getMethod("getTextContent");
            Object c = getText.invoke(m);
            return c != null ? c.toString() : "";
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Send OpenRouter request with retries on 5xx or transient errors. Up to maxRetries retries with 1s, 2s backoff.
     */
    private static String sendWithRetry(HttpClient client, HttpRequest request, int maxRetries) {
        int attempt = 0;
        Exception lastException = null;
        while (true) {
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                String responseBody = response.body();
                if (response.statusCode() == 200) {
                    return responseBody;
                }
                if (response.statusCode() >= 500 && attempt < maxRetries) {
                    attempt++;
                    long delayMs = attempt * 1000L;
                    Log.warn("[ChatCompletionExecutor] OpenRouter HTTP " + response.statusCode() + ", retrying in " + delayMs + "ms (attempt " + attempt + "/" + maxRetries + ")");
                    Thread.sleep(delayMs);
                    continue;
                }
                Log.error("OpenRouter chat HTTP " + response.statusCode() + ": " + responseBody);
                throw new RuntimeException(buildProviderErrorMessage(response.statusCode(), responseBody));
            } catch (RuntimeException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("OpenRouter request interrupted", e);
            } catch (java.io.IOException e) {
                lastException = e;
                if (attempt < maxRetries) {
                    attempt++;
                    long delayMs = attempt * 1000L;
                    Log.warn("[ChatCompletionExecutor] OpenRouter request failed (" + e.getMessage() + "), retrying in " + delayMs + "ms (attempt " + attempt + "/" + maxRetries + ")");
                    try {
                        Thread.sleep(delayMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("OpenRouter request interrupted", ie);
                    }
                } else {
                    Log.logStackTrace(e);
                    throw new RuntimeException("OpenRouter request failed: " + e.getMessage(), e);
                }
            } catch (Exception e) {
                Log.logStackTrace(e);
                throw new RuntimeException("OpenRouter request failed: " + e.getMessage(), e);
            }
        }
    }

    private static String buildProviderErrorMessage(int httpStatusCode, String responseBody) {
        String message = null;
        String code = null;
        try {
            JsonObject root = JsonParser.parseString(responseBody != null ? responseBody : "{}").getAsJsonObject();
            if (root.has("code") && !root.get("code").isJsonNull()) {
                code = root.get("code").getAsString();
            }
            if (root.has("error") && !root.get("error").isJsonNull()) {
                JsonElement error = root.get("error");
                if (error.isJsonPrimitive()) {
                    message = error.getAsString();
                } else if (error.isJsonObject()) {
                    JsonObject errObj = error.getAsJsonObject();
                    if (errObj.has("message") && !errObj.get("message").isJsonNull()) {
                        message = errObj.get("message").getAsString();
                    } else if (errObj.has("error") && !errObj.get("error").isJsonNull()) {
                        message = errObj.get("error").getAsString();
                    }
                    if (code == null && errObj.has("code") && !errObj.get("code").isJsonNull()) {
                        code = errObj.get("code").getAsString();
                    }
                }
            }
            if ((message == null || message.isBlank()) && root.has("message") && !root.get("message").isJsonNull()) {
                message = root.get("message").getAsString();
            }
        } catch (Exception ignored) {
        }

        StringBuilder out = new StringBuilder("Provider returned error");
        if (code != null && !code.isBlank()) {
            out.append(", code ").append(code);
        } else if (httpStatusCode > 0) {
            out.append(", code ").append(httpStatusCode);
        }
        if (message != null && !message.isBlank()) {
            out.append(": ").append(message);
        }
        return out.toString();
    }

    /**
     * Returns a user-friendly message for AI errors so users know it's not their fault.
     * Maps rate limit, timeout, auth, credits, and tool errors to clear, actionable text.
     */
    public static String getUserVisibleProviderError(Throwable throwable) {
        String friendly = mapToFriendlyMessage(throwable);
        if (friendly != null) return friendly;
        Throwable cursor = throwable;
        while (cursor != null) {
            String msg = cursor.getMessage();
            if (msg != null && !msg.isBlank()) {
                if (msg.contains("Provider returned error")) {
                    return msg.length() > 500 ? msg.substring(0, 500) + "..." : msg;
                }
                if (msg.startsWith("OpenRouter request failed: Provider returned error")) {
                    String normalized = msg.substring("OpenRouter request failed: ".length());
                    return normalized.length() > 500 ? normalized.substring(0, 500) + "..." : normalized;
                }
            }
            cursor = cursor.getCause();
        }
        return "Something went wrong with the AI. Please try again.";
    }

    private static String mapToFriendlyMessage(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            String msg = cursor.getMessage();
            if (msg != null && !msg.isBlank()) {
                String m = msg.toLowerCase();
                if (m.contains("coolbot is no longer being actively developed or maintained")) {
                    return GlobalAiConfigUtils.AI_DISABLED_MESSAGE;
                }
                if (m.contains("429") || m.contains("rate limit") || m.contains("too many requests")) {
                    return "We're handling a lot of requests right now. Please try again in a moment.";
                }
                if (m.contains("401") || m.contains("unauthorized") || m.contains("invalid") && m.contains("key") || m.contains("api key")) {
                    return "AI isn't set up correctly for this server. An admin can check Server Settings → AI.";
                }
                if (m.contains("502") || m.contains("503") || m.contains("504") || m.contains("timeout") || m.contains("temporarily unavailable")) {
                    return "The AI service is slow or temporarily unavailable. Please try again.";
                }
                if (m.contains("credit") || m.contains("insufficient") && m.contains("ai")) {
                    return "This server is out of AI credits. An admin can add more in the dashboard.";
                }
                if (m.contains("[error:") || m.contains("tool") && m.contains("failed")) {
                    return "Something went wrong while looking that up. Please try rephrasing or try again.";
                }
            }
            cursor = cursor.getCause();
        }
        return null;
    }

    /**
     * Functional interface for executing a tool by name and JSON arguments.
     */
    @FunctionalInterface
    public interface ToolRunner {
        String run(String toolName, String argsJson);
    }

    private static final WebSearchService SHARED_WEB_SEARCH = new WebSearchService();

    /**
     * Default tool runner that handles "web_search" and "fetch_page" using {@link WebSearchService}.
     * Reusable for KB draft generation and chat models.
     */
    public static ToolRunner defaultToolRunner() {
        return (toolName, argsJson) -> {
            JsonObject args;
            try {
                args = JsonParser.parseString(argsJson != null ? argsJson : "{}").getAsJsonObject();
            } catch (Exception e) {
                Log.warn("Invalid tool args JSON for " + toolName + ": " + e.getMessage());
                args = new JsonObject();
            }
            if ("web_search".equals(toolName)) {
                String query = args.has("query") ? args.get("query").getAsString() : "";
                List<WebSearchService.SearchResult> results = SHARED_WEB_SEARCH.search(query);
                StringBuilder sb = new StringBuilder();
                sb.append("Search results for \"").append(query).append("\":\n");
                for (int i = 0; i < results.size(); i++) {
                    WebSearchService.SearchResult r = results.get(i);
                    sb.append(i + 1).append(". ").append(r.title).append(" | ").append(r.url).append("\n   ").append(r.snippet).append("\n");
                }
                if (results.isEmpty()) sb.append("(No results found.)");
                return sb.toString();
            }
            if ("fetch_page".equals(toolName)) {
                String url = args.has("url") ? args.get("url").getAsString() : "";
                return SHARED_WEB_SEARCH.fetchAsMarkdown(url);
            }
            return "[Unknown tool: " + toolName + "]";
        };
    }

    private static String truncateToolResult(String toolResult) {
        if (toolResult == null) return "";
        if (toolResult.length() <= MAX_TOOL_RESULT_CHARS) return toolResult;
        return toolResult.substring(0, MAX_TOOL_RESULT_CHARS) + "\n\n[truncated]";
    }

    private static boolean aiDebugDumpsEnabled() {
        String flag = System.getenv("AI_DEBUG_DUMPS");
        return flag != null && ("1".equals(flag) || "true".equalsIgnoreCase(flag));
    }

    private static void writeAiDebugDump(String mode, String requestId, Map<String, Object> payload) {
        if (!aiDebugDumpsEnabled()) {
            return;
        }
        try {
            Path dumpDir = resolveAiDebugDumpDir();
            Files.createDirectories(dumpDir);
            String rid = (requestId != null && !requestId.isBlank()) ? requestId : UUID.randomUUID().toString();
            String ts = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
                    .withZone(ZoneOffset.UTC)
                    .format(Instant.now());
            String fileName = ts + "-" + sanitizeFilePart(mode) + "-" + sanitizeFilePart(rid) + ".json";
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("written_at_utc", Instant.now().toString());
            out.put("mode", mode);
            out.putAll(payload != null ? payload : Map.of());
            Files.writeString(
                    dumpDir.resolve(fileName),
                    GSON.toJson(out),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
        } catch (Exception e) {
            Log.warn("Failed to write AI debug dump: " + e.getMessage());
        }
    }

    private static String sanitizeFilePart(String value) {
        if (value == null || value.isBlank()) return "na";
        return value.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static Path resolveAiDebugDumpDir() {
        String baseDir;
        try {
            baseDir = Bot.config.getDirectory();
        } catch (Exception ignored) {
            baseDir = System.getProperty("user.home") + Bot.fileSep + "CoolBot2";
        }
        return Paths.get(baseDir, "GPTLogs", "AIChatDebug");
    }

    private static List<Map<String, Object>> shallowCopyMessages(List<Map<String, Object>> messages) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (messages == null) return out;
        for (Map<String, Object> m : messages) {
            out.add(m != null ? new LinkedHashMap<>(m) : null);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> optimizeToolsForMention(List<Map<String, Object>> tools) {
        if (tools == null || tools.isEmpty()) return List.of();
        Set<String> dropToolNames = Set.of("get_available_tools", "get_emojis", "list_commands");
        List<Map<String, Object>> optimized = new ArrayList<>();
        for (Map<String, Object> tool : tools) {
            if (tool == null) continue;
            Map<String, Object> copy = (Map<String, Object>) deepCopyValue(tool);
            String toolName = extractToolName(copy);
            if (dropToolNames.contains(toolName)) {
                continue;
            }
            Object functionObj = copy.get("function");
            if (functionObj instanceof Map<?, ?>) {
                Map<String, Object> functionMap = (Map<String, Object>) functionObj;
                String desc = functionMap.get("description") != null ? String.valueOf(functionMap.get("description")) : "";
                if (!desc.isBlank()) {
                    functionMap.put("description", previewForDebug(desc, 140));
                }
                Object parametersObj = functionMap.get("parameters");
                if (parametersObj instanceof Map<?, ?>) {
                    Map<String, Object> paramsMap = (Map<String, Object>) parametersObj;
                    Object propsObj = paramsMap.get("properties");
                    if (propsObj instanceof Map<?, ?> propsMapAny) {
                        Map<String, Object> propsMap = (Map<String, Object>) propsMapAny;
                        for (Map.Entry<String, Object> entry : propsMap.entrySet()) {
                            Object value = entry.getValue();
                            if (value instanceof Map<?, ?> valueMapAny) {
                                Map<String, Object> valueMap = (Map<String, Object>) valueMapAny;
                                String pDesc = valueMap.get("description") != null ? String.valueOf(valueMap.get("description")) : "";
                                if (!pDesc.isBlank()) {
                                    valueMap.put("description", previewForDebug(pDesc, 90));
                                }
                            }
                        }
                    }
                }
            }
            optimized.add(copy);
        }
        return optimized;
    }

    @SuppressWarnings("unchecked")
    private static String extractToolName(Map<String, Object> tool) {
        if (tool == null) return "";
        Object functionObj = tool.get("function");
        if (!(functionObj instanceof Map<?, ?>)) return "";
        Object nameObj = ((Map<String, Object>) functionObj).get("name");
        return nameObj != null ? String.valueOf(nameObj).trim() : "";
    }

    @SuppressWarnings("unchecked")
    private static Object deepCopyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() == null) continue;
                copy.put(String.valueOf(entry.getKey()), deepCopyValue(entry.getValue()));
            }
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>();
            for (Object item : list) {
                copy.add(deepCopyValue(item));
            }
            return copy;
        }
        return value;
    }

    private static boolean containsSystemPrompt(List<Map<String, Object>> messages, String prompt) {
        if (messages == null || messages.isEmpty() || prompt == null || prompt.isBlank()) return false;
        String target = normalizeSystemPrompt(prompt);
        for (Map<String, Object> message : messages) {
            if (message == null) continue;
            Object role = message.get("role");
            if (!"system".equals(role != null ? String.valueOf(role) : "")) continue;
            String content = message.get("content") != null ? String.valueOf(message.get("content")) : "";
            if (normalizeSystemPrompt(content).equals(target)) return true;
        }
        return false;
    }

    private static int dedupeDuplicateSystemPrompts(List<Map<String, Object>> messages) {
        if (messages == null || messages.isEmpty()) return 0;
        List<Integer> toRemove = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            Map<String, Object> message = messages.get(i);
            if (message == null) continue;
            Object roleObj = message.get("role");
            if (!"system".equals(roleObj != null ? String.valueOf(roleObj) : "")) continue;
            String normalized = normalizeSystemPrompt(message.get("content") != null ? String.valueOf(message.get("content")) : "");
            if (normalized.isBlank()) continue;
            if (seen.contains(normalized)) {
                toRemove.add(i);
            } else {
                seen.add(normalized);
            }
        }
        for (int i = toRemove.size() - 1; i >= 0; i--) {
            int idx = toRemove.get(i);
            if (idx >= 0 && idx < messages.size()) messages.remove(idx);
        }
        return toRemove.size();
    }

    private static String normalizeSystemPrompt(String content) {
        if (content == null) return "";
        return content.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private static Map<String, Integer> countMessagesByRole(List<Map<String, Object>> messages) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (messages == null) return counts;
        for (Map<String, Object> message : messages) {
            if (message == null) continue;
            String role = message.get("role") != null ? String.valueOf(message.get("role")) : "unknown";
            counts.put(role, counts.getOrDefault(role, 0) + 1);
        }
        return counts;
    }

    private static int estimateMessageChars(List<Map<String, Object>> messages) {
        if (messages == null || messages.isEmpty()) return 0;
        int chars = 0;
        for (Map<String, Object> message : messages) {
            if (message == null) continue;
            Object content = message.get("content");
            if (content != null) chars += String.valueOf(content).length();
        }
        return chars;
    }

    private static List<Map<String, Object>> summarizeLargestMessages(List<Map<String, Object>> messages, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (messages == null || messages.isEmpty() || limit <= 0) return out;
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            Map<String, Object> message = messages.get(i);
            if (message == null) continue;
            String role = message.get("role") != null ? String.valueOf(message.get("role")) : "unknown";
            String content = message.get("content") != null ? String.valueOf(message.get("content")) : "";
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", i);
            item.put("role", role);
            item.put("content_length", content.length());
            item.put("content_preview", previewForDebug(content, 120));
            items.add(item);
        }
        items.sort((a, b) -> Integer.compare((Integer) b.get("content_length"), (Integer) a.get("content_length")));
        for (int i = 0; i < Math.min(limit, items.size()); i++) {
            out.add(items.get(i));
        }
        return out;
    }

    private static Map<String, Object> buildInputMessageSummary(List<Map<String, Object>> callerMessages,
                                                                List<Map<String, Object>> initialRequestMessages,
                                                                boolean injectedToolAwarenessPrompt) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("caller_message_count", callerMessages != null ? callerMessages.size() : 0);
        summary.put("caller_role_counts", countMessagesByRole(callerMessages));
        summary.put("initial_request_message_count", initialRequestMessages != null ? initialRequestMessages.size() : 0);
        summary.put("initial_request_role_counts", countMessagesByRole(initialRequestMessages));
        summary.put("injected_tool_awareness_prompt", injectedToolAwarenessPrompt);
        if (injectedToolAwarenessPrompt) {
            summary.put("note", "Initial request includes an injected tool-awareness system prompt. Additional system reminders may be appended between tool rounds when the model has not produced final text.");
        }
        return summary;
    }

    private static List<Map<String, Object>> extractSystemPrompts(List<Map<String, Object>> messages,
                                                                   boolean injectedToolAwarenessPrompt) {
        List<Map<String, Object>> prompts = new ArrayList<>();
        if (messages == null) return prompts;
        for (int i = 0; i < messages.size(); i++) {
            Map<String, Object> message = messages.get(i);
            if (message == null) continue;
            Object roleObj = message.get("role");
            String role = roleObj != null ? String.valueOf(roleObj) : "";
            if (!"system".equals(role)) continue;
            String content = message.get("content") != null ? String.valueOf(message.get("content")) : "";
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("index", i);
            item.put("source", injectedToolAwarenessPrompt && i == 0 ? "injected_tool_awareness" : "caller_or_upstream_context");
            item.put("content_length", content.length());
            item.put("content_preview", previewForDebug(content, 320));
            prompts.add(item);
        }
        return prompts;
    }

    private static String previewForDebug(String value, int maxChars) {
        if (value == null || value.isBlank()) return "";
        if (maxChars <= 0) return "";
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (normalized.length() <= maxChars) return normalized;
        return normalized.substring(0, maxChars) + "...";
    }

    private static void addTimelineEvent(List<Map<String, Object>> timeline,
                                         String eventType,
                                         int round,
                                         Map<String, Object> details) {
        if (timeline == null) return;
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", eventType);
        event.put("round", round);
        if (details != null && !details.isEmpty()) {
            event.putAll(details);
        }
        timeline.add(event);
    }

    /**
     * Parses request_user_input tool args into PendingUserInput. Returns null if parsing fails.
     */
    private static PendingUserInput parsePendingUserInput(String toolCallId, String argsJson, List<Map<String, Object>> requestMessages) {
        try {
            JsonObject args = JsonParser.parseString(argsJson != null ? argsJson : "{}").getAsJsonObject();
            String title = args.has("title") && !args.get("title").isJsonNull() ? args.get("title").getAsString() : "";
            if (title.isEmpty()) return null;
            if (title.length() > 45) title = title.substring(0, 45);
            JsonArray fieldsArr = args.has("fields") && args.get("fields").isJsonArray() ? args.getAsJsonArray("fields") : null;
            if (fieldsArr == null || fieldsArr.isEmpty()) return null;
            List<Map<String, Object>> fields = new ArrayList<>();
            for (JsonElement fe : fieldsArr) {
                if (!fe.isJsonObject()) continue;
                JsonObject fo = fe.getAsJsonObject();
                Map<String, Object> field = new LinkedHashMap<>();
                if (fo.has("id")) field.put("id", fo.get("id").getAsString());
                if (fo.has("label")) field.put("label", fo.get("label").getAsString());
                if (fo.has("type")) field.put("type", fo.get("type").getAsString());
                if (fo.has("style")) field.put("style", fo.get("style").getAsString());
                if (fo.has("placeholder")) field.put("placeholder", fo.get("placeholder").getAsString());
                if (fo.has("required")) field.put("required", fo.get("required").getAsBoolean());
                if (fo.has("default_value") && !fo.get("default_value").isJsonNull()) field.put("default_value", fo.get("default_value").getAsString());
                if (fo.has("min_length")) field.put("min_length", fo.get("min_length").getAsInt());
                if (fo.has("max_length")) field.put("max_length", fo.get("max_length").getAsInt());
                if (fo.has("options") && fo.get("options").isJsonArray()) {
                    List<Map<String, Object>> options = new ArrayList<>();
                    for (JsonElement oe : fo.getAsJsonArray("options")) {
                        if (oe.isJsonObject()) {
                            JsonObject oo = oe.getAsJsonObject();
                            Map<String, Object> opt = new LinkedHashMap<>();
                            if (oo.has("value")) opt.put("value", oo.get("value").getAsString());
                            if (oo.has("label")) opt.put("label", oo.get("label").getAsString());
                            options.add(opt);
                        } else {
                            options.add(Map.of("value", oe.getAsString(), "label", oe.getAsString()));
                        }
                    }
                    field.put("options", options);
                }
                fields.add(field);
            }
            if (fields.size() > 5) fields = fields.subList(0, 5);
            List<Map<String, Object>> copyMessages = new ArrayList<>();
            for (Map<String, Object> m : requestMessages) {
                copyMessages.add(new LinkedHashMap<>(m));
            }
            return new PendingUserInput(toolCallId, title, fields, copyMessages);
        } catch (Exception e) {
            Log.warn("Failed to parse request_user_input args: " + e.getMessage());
            return null;
        }
    }

    private static String normalizeToolArguments(String argsJson, String toolName) {
        String raw = argsJson != null ? argsJson.trim() : "";
        if (raw.isEmpty()) return "{}";
        try {
            JsonElement parsed = JsonParser.parseString(raw);
            if (parsed != null && parsed.isJsonObject()) {
                return parsed.getAsJsonObject().toString();
            }
        } catch (Exception e) {
            Log.warn("Tool returned invalid arguments JSON for " + toolName + ": " + e.getMessage());
        }
        return "{}";
    }

    /** Builds the standard web_search and fetch_page tools for use with the executor. */
    @SuppressWarnings("deprecation")
    public static List<?> defaultWebSearchTools() {
        List<Object> list = new ArrayList<>();
        list.add(ChatFunctionDynamic.builder()
                .name("web_search")
                .description("Search the web for current information. Use a short query (a few key terms only); avoid long lists or full sentences.")
                .addProperty(ChatFunctionProperty.builder()
                        .name("query")
                        .type("string")
                        .description("Brief search query: a few key terms only (e.g. 'Star Citizen Jumptown event'). Do not paste long lists or full sentences.")
                        .build())
                .build());
        list.add(ChatFunctionDynamic.builder()
                .name("fetch_page")
                .description("Fetch the content of a URL. The server may return markdown when requested. Use after web_search to read a specific page.")
                .addProperty(ChatFunctionProperty.builder()
                        .name("url")
                        .type("string")
                        .description("Full URL to fetch")
                        .build())
                .build());
        return list;
    }

    /**
     * One round of chat completion with pre-built request messages (e.g. after appending a tool result).
     * Used to resume after request_user_input modal submit.
     */
    public Result completeOneRoundWithRequestMessagesResult(String guildId, String userId, String feature, String modelId,
                                                            List<Map<String, Object>> requestMessages, Double temperature, Integer maxTokens) {
        OpenRouterServiceManager.Credential credential = serviceManager.resolve(guildId);
        String apiKey = credential.key();
        if (apiKey == null || apiKey.isEmpty()) {
            throw new IllegalStateException("OpenRouter API key not configured for guild " + guildId);
        }
        List<Map<String, Object>> requestMessagesCopy = shallowCopyMessages(requestMessages);
        int duplicateSystemPromptsRemoved = dedupeDuplicateSystemPrompts(requestMessagesCopy);
        Map<String, Object> debugDump = new LinkedHashMap<>();
        debugDump.put("feature", feature);
        debugDump.put("guild_id", guildId);
        debugDump.put("user_id", userId);
        debugDump.put("model_id", modelId);
        debugDump.put("temperature", temperature != null ? temperature : 0.7);
        debugDump.put("max_tokens", maxTokens);
        debugDump.put("tools_enabled", true);
        debugDump.put("input_messages", shallowCopyMessages(requestMessagesCopy));
        debugDump.put("input_messages_resume_request", shallowCopyMessages(requestMessagesCopy));
        debugDump.put("input_message_summary", buildInputMessageSummary(requestMessagesCopy, requestMessagesCopy, false));
        debugDump.put("system_prompts", extractSystemPrompts(requestMessagesCopy, false));
        debugDump.put("duplicate_system_prompts_removed", duplicateSystemPromptsRemoved);
        List<Map<String, Object>> tools = buildOpenRouterToolsJson(
            false,
            false,
            guildId,
            true
        );
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelId);
        body.put("messages", requestMessagesCopy);
        body.put("tools", tools);
        body.put("tool_choice", "auto");
        body.put("temperature", temperature != null ? temperature : 0.7);
        if (maxTokens != null) body.put("max_tokens", maxTokens);
        String requestBodyJson = GSON.toJson(body);
        debugDump.put("request_body_json", requestBodyJson);
        HttpClient client = dev.coolbot.bot.utils.SharedHttp.client();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(OPENROUTER_CHAT_URL))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .timeout(HTTP_TIMEOUT)
            .POST(HttpRequest.BodyPublishers.ofString(requestBodyJson, StandardCharsets.UTF_8))
                .build();
        String responseBody = sendWithRetry(client, request, 2);
        debugDump.put("raw_response", responseBody);
        JsonObject root = JsonParser.parseString(responseBody).getAsJsonObject();
        String debugRequestId = root.has("id") ? root.get("id").getAsString() : UUID.randomUUID().toString();
        int promptTokens = 0;
        int completionTokens = 0;
        String requestId = root.has("id") ? root.get("id").getAsString() : null;
        boolean tracked = true;
        if (root.has("usage")) {
            JsonObject usage = root.getAsJsonObject("usage");
            promptTokens = usage.has("prompt_tokens") ? usage.get("prompt_tokens").getAsInt() : 0;
            completionTokens = usage.has("completion_tokens") ? usage.get("completion_tokens").getAsInt() : 0;
            tracked = usageTracking.trackUsage(guildId, userId, feature, modelId, promptTokens, completionTokens, requestId, credential.guildOwned());
            debugDump.put("prompt_tokens", promptTokens);
            debugDump.put("completion_tokens", completionTokens);
            debugDump.put("request_id", requestId);
            debugDump.put("tracked", tracked);
        }
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.isEmpty()) {
            debugDump.put("status", "no_choices");
            writeAiDebugDump("chat_completion_one_round", debugRequestId, debugDump);
            return new Result("", null, promptTokens, completionTokens, tracked, requestId, null, null);
        }
        JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
        if (message.has("reasoning") && !message.get("reasoning").isJsonNull()) {
            debugDump.put("reasoning", message.get("reasoning").toString());
        }
        String content = message.has("content") && !message.get("content").isJsonNull() ? message.get("content").getAsString() : "";
        if (!tracked) {
            content = INSUFFICIENT_CREDITS_MESSAGE;
        }
        debugDump.put("status", tracked ? "completed" : "insufficient_credits");
        debugDump.put("final_content", content);
        debugDump.put("tracked", tracked);
        debugDump.put("request_id", requestId != null ? requestId : debugRequestId);
        writeAiDebugDump("chat_completion_one_round", debugRequestId, debugDump);
        return new Result(content, null, promptTokens, completionTokens, tracked, requestId, null, null);
    }

    /**
     * Backward-compatible wrapper returning only assistant content.
     */
    public String completeOneRoundWithRequestMessages(String guildId, String userId, String feature, String modelId,
                                                       List<Map<String, Object>> requestMessages, Double temperature, Integer maxTokens) {
        Result result = completeOneRoundWithRequestMessagesResult(
                guildId, userId, feature, modelId, requestMessages, temperature, maxTokens);
        return result.content != null ? result.content : "";
    }

    /** Pending user input: schema for the modal and request messages to resume with after the user submits. */
    public static final class PendingUserInput {
        public final String toolCallId;
        public final String title;
        public final List<Map<String, Object>> fields;
        public final List<Map<String, Object>> requestMessages;

        public PendingUserInput(String toolCallId, String title, List<Map<String, Object>> fields, List<Map<String, Object>> requestMessages) {
            this.toolCallId = toolCallId;
            this.title = title;
            this.fields = fields != null ? new ArrayList<>(fields) : List.of();
            this.requestMessages = requestMessages != null ? new ArrayList<>(requestMessages) : List.of();
        }
    }

    /** Result of a completion run: content, optional last message, token counts, and whether usage was tracked. */
    public static final class Result {
        public final String content;
        public final ChatMessage lastMessage;
        public final int promptTokens;
        public final int completionTokens;
        public final boolean tracked;
        public final String requestId;
        public final PendingUserInput pendingUserInput;
        public final PendingRosterPublish pendingRosterPublish;

        public Result(String content, ChatMessage lastMessage, int promptTokens, int completionTokens, boolean tracked, String requestId) {
            this(content, lastMessage, promptTokens, completionTokens, tracked, requestId, null, null);
        }

        public Result(String content, ChatMessage lastMessage, int promptTokens, int completionTokens, boolean tracked, String requestId, PendingUserInput pendingUserInput, PendingRosterPublish pendingRosterPublish) {
            this.content = content != null ? content : "";
            this.lastMessage = lastMessage;
            this.promptTokens = promptTokens;
            this.completionTokens = completionTokens;
            this.tracked = tracked;
            this.requestId = requestId;
            this.pendingUserInput = pendingUserInput;
            this.pendingRosterPublish = pendingRosterPublish;
        }
    }

    /** Pending roster publish: preview shown to user with Confirm/Cancel buttons. */
    public static final class PendingRosterPublish {
        public final String rosterId;
        public final String channelId;
        public final String previewText;
        public final String guildId;
        public final String userId;

        public PendingRosterPublish(String rosterId, String channelId, String previewText, String guildId, String userId) {
            this.rosterId = rosterId;
            this.channelId = channelId;
            this.previewText = previewText != null ? previewText : "";
            this.guildId = guildId;
            this.userId = userId;
        }
    }

    private static final class PrepareRosterPublishResult {
        final PendingRosterPublish pending;
        final String error;

        PrepareRosterPublishResult(PendingRosterPublish pending, String error) {
            this.pending = pending;
            this.error = error;
        }
    }

    /**
     * Parse roster_edit_and_publish args, load/clone roster, apply edits, resolve channel.
     * Supports template (new draft) and draft (edit in place) only.
     * Returns pending with preview or error.
     */
    private static PrepareRosterPublishResult parseAndPrepareRosterPublish(String guildId, String userId, String argsJson) {
        if (argsJson == null || argsJson.isBlank()) {
            return new PrepareRosterPublishResult(null, "roster_id is required");
        }
        JsonObject args;
        try {
            args = JsonParser.parseString(argsJson).getAsJsonObject();
        } catch (Exception e) {
            return new PrepareRosterPublishResult(null, "Invalid JSON arguments");
        }
        String rosterId = args.has("roster_id") && !args.get("roster_id").isJsonNull() ? args.get("roster_id").getAsString() : null;
        if (rosterId == null || rosterId.isBlank()) {
            return new PrepareRosterPublishResult(null, "roster_id is required");
        }
        String ownerId = args.has("owner_id") && !args.get("owner_id").isJsonNull() ? args.get("owner_id").getAsString() : null;
        if (ownerId == null || ownerId.isBlank()) {
            return new PrepareRosterPublishResult(null, "owner_id is required (must match requesting user id)");
        }
        ownerId = ownerId.trim();
        if (!ownerId.equals(userId)) {
            return new PrepareRosterPublishResult(null, "owner_id must match requesting user id");
        }
        rosterId = rosterId.trim();
        Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
        if (rosterOpt.isEmpty()) {
            return new PrepareRosterPublishResult(null, "Roster not found: " + rosterId);
        }
        Roster roster = rosterOpt.get();
        if (!roster.getGuildID().equals(guildId)) {
            return new PrepareRosterPublishResult(null, "Roster is from another server");
        }
        net.dv8tion.jda.api.entities.Guild guild = Bot.jda.getGuildById(guildId);
        if (guild == null) {
            return new PrepareRosterPublishResult(null, "Guild not found");
        }
        Member member = guild.getMemberById(userId);
        if (member == null) {
            return new PrepareRosterPublishResult(null, "User is not a member of this server");
        }

        boolean sourceIsTemplate = roster.isTemplate();
        boolean sourceIsDraft = roster.isDraft();
        boolean sourceIsLinked = !sourceIsTemplate && !sourceIsDraft;
        if (sourceIsLinked) {
            return new PrepareRosterPublishResult(null, "roster_edit_and_publish only supports template or draft rosters. Use admin_rosters action=search with roster_type filters to find a template or draft.");
        }

        String startTimeIso = args.has("start_time_iso") && !args.get("start_time_iso").isJsonNull() ? args.get("start_time_iso").getAsString() : null;
        Long parsedStartTimeSeconds = null;
        if (startTimeIso != null && !startTimeIso.isBlank()) {
            try {
                parsedStartTimeSeconds = Instant.parse(startTimeIso.trim()).getEpochSecond();
            } catch (Exception e) {
                return new PrepareRosterPublishResult(null, "Invalid start_time_iso (use ISO 8601, e.g. 2025-03-15T19:00:00Z)");
            }
        }

        Roster toPublish;
        if (sourceIsTemplate) {
            if (!RosterChecks.canCreate(guildId, member)) {
                return new PrepareRosterPublishResult(null, "You do not have permission to create rosters");
            }
            long startTimeSeconds = parsedStartTimeSeconds != null
                    ? parsedStartTimeSeconds
                    : (System.currentTimeMillis() / 1000 + 86400); // default: tomorrow
            toPublish = RecurringRosterUtils.createInstanceFromTemplate(roster, startTimeSeconds);
            toPublish.setOwnerID(userId);
            toPublish.updateSelf();
        } else if (sourceIsDraft) {
            if (!RosterChecks.canManage(roster, member)) {
                return new PrepareRosterPublishResult(null, "You do not have permission to edit this draft roster");
            }
            toPublish = roster;
            if (parsedStartTimeSeconds != null) {
                toPublish.setStartTime(parsedStartTimeSeconds);
            }
            if (toPublish.getOwnerID() == null || toPublish.getOwnerID().isBlank()) {
                toPublish.setOwnerID(userId);
            }
            toPublish.updateSelf();
        } else {
            return new PrepareRosterPublishResult(null, "Unsupported roster source for roster_edit_and_publish.");
        }
        String name = args.has("name") && !args.get("name").isJsonNull() ? args.get("name").getAsString() : null;
        if (name != null && !name.isBlank()) {
            toPublish.setName(name.trim());
        }
        String description = args.has("description") && !args.get("description").isJsonNull() ? args.get("description").getAsString() : null;
        if (description != null) {
            toPublish.setDescription(description.trim());
        }
        if (name != null && !name.isBlank() || description != null) {
            toPublish.updateSelf();
        }
        String channelId = args.has("channel_id") && !args.get("channel_id").isJsonNull() ? args.get("channel_id").getAsString() : null;
        if (channelId != null) channelId = channelId.trim();
        if (channelId == null || channelId.isBlank()) {
            try {
                GuildConfig config = GuildsUtils.findGuildByID(guildId);
                GuildFeature feature = config != null ? config.getFeature(GuildFeatureType.ROSTER) : null;
                if (feature != null) {
                    String defaultChannel = feature.getOption("default_channel").getValue();
                    if (defaultChannel != null && !defaultChannel.equals("DEFAULT_VALUE") && !defaultChannel.equals("unknown")) {
                        channelId = defaultChannel;
                    }
                }
            } catch (Exception ignored) {}
        }
        if (channelId == null || channelId.isBlank()) {
            return new PrepareRosterPublishResult(null, "No publish channel configured. Set default_channel in server roster settings or pass channel_id.");
        }
        TextChannel channel = guild.getTextChannelById(channelId);
        if (channel == null) {
            return new PrepareRosterPublishResult(null, "Channel not found: " + channelId);
        }
        String startStr = "date not set";
        if (toPublish.getStartTimeMs() > 0 && toPublish.getStartTimeMs() >= 1577836800000L) {
            startStr = Instant.ofEpochMilli(toPublish.getStartTimeMs()).atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + " UTC";
        }
        String previewText = buildRosterPublishPreviewText(toPublish, startStr,
                channel.getName() != null ? channel.getName() : channelId);
        return new PrepareRosterPublishResult(
                new PendingRosterPublish(toPublish.getSnowflakeID(), channelId, previewText, guildId, userId),
                null);
    }

    private static String buildRosterPublishPreviewText(Roster roster, String startStr, String channelName) {
        StringBuilder preview = new StringBuilder();
        preview.append("**").append(roster.getName() != null ? roster.getName() : "Unnamed").append("**\n");
        preview.append("Start: ").append(startStr != null ? startStr : "date not set").append("\n");
        preview.append("Publish to: #").append(channelName != null ? channelName : "unknown").append("\n");

        String description = roster.getDescription();
        if (description == null || description.isBlank()) {
            preview.append("Description: (no description)\n");
        } else {
            preview.append("Description:\n").append(description.trim()).append("\n");
        }

        preview.append("\nVC Groups:\n");
        if (roster.getVcGroups() == null || roster.getVcGroups().isEmpty()) {
            preview.append("- (none)\n");
        } else {
            for (Roster.VCGroup group : roster.getVcGroups().values()) {
                if (group == null) continue;
                String groupName = group.getName() != null && !group.getName().isBlank() ? group.getName() : "Unnamed Group";
                preview.append("- ").append(groupName).append("\n");

                if (group.getRoles() == null || group.getRoles().isEmpty()) {
                    preview.append("  • (no roles)\n");
                    continue;
                }

                for (Roster.RosterRole role : group.getRoles().values()) {
                    if (role == null) continue;
                    String roleName = role.getRoleName() != null && !role.getRoleName().isBlank() ? role.getRoleName() : "Unnamed Role";
                    int maxMembers = role.getMaxMembers();
                    preview.append("  • ").append(roleName)
                            .append(" (max ").append(Math.max(maxMembers, 0)).append(")")
                            .append("\n");

                    if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                        for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                            if (subRole == null) continue;
                            String subRoleName = subRole.getRoleName() != null && !subRole.getRoleName().isBlank()
                                    ? subRole.getRoleName()
                                    : "Unnamed Sub-role";
                            int subMax = subRole.getMaxMembers();
                            preview.append("    - ").append(subRoleName)
                                    .append(" (max ").append(Math.max(subMax, 0)).append(")")
                                    .append("\n");
                        }
                    }
                }
            }
        }

        // Keep embed description safely below Discord's 4096-char limit
        int maxLen = 3800;
        if (preview.length() > maxLen) {
            return preview.substring(0, maxLen) + "\n...";
        }
        return preview.toString();
    }
}
