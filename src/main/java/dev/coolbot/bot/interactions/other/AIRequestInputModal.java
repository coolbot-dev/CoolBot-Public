package dev.coolbot.bot.interactions.other;

import com.google.gson.Gson;
import dev.coolbot.bot.interactions.other.handler.IModalInteraction;
import dev.coolbot.bot.interactions.other.handler.ModalInteractionContext;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.PendingUserInputStore;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Modal submit handler for ai_request_input_modal:requestId. Collects values, appends tool result to request messages,
 * calls OpenRouter one round, then resumes the thread via PendingInputResumer.
 */
public class AIRequestInputModal implements IModalInteraction {

    private static final Gson GSON = new Gson();

    @Override
    public String getName() {
        return "ai_request_input_modal";
    }

    @Override
    public void handle(ModalInteractionContext ctx) {
        String modalId = ctx.getId();
        if (!modalId.startsWith("ai_request_input_modal:")) {
            ctx.respond("Invalid modal.");
            return;
        }
        String[] parts = modalId.split(":", 2);
        if (parts.length < 2) {
            ctx.respond("Invalid modal format.");
            return;
        }
        String requestId = parts[1];
        PendingUserInputStore.Entry entry = PendingUserInputStore.getInstance().get(requestId);
        if (entry == null) {
            ctx.respond("This request has expired. Please send your message again.");
            return;
        }
        if (!entry.userId.equals(ctx.getAuthorId())) {
            ctx.respond("Only the user who started this can submit.");
            return;
        }

        ctx.getEvent().deferReply().setEphemeral(true).queue();

        Map<String, String> values = new LinkedHashMap<>();
        for (Map<String, Object> field : entry.fields) {
            Object idObj = field.get("id");
            if (idObj == null) continue;
            String fieldId = idObj.toString().trim();
            if (fieldId.isEmpty()) continue;
            String type = field.get("type") != null ? field.get("type").toString().toLowerCase() : "text";
            ModalMapping mapping = ctx.getRawValue(fieldId);
            if (mapping == null) continue;
            try {
                if ("dropdown".equals(type)) {
                    if (mapping.getAsStringList() != null && !mapping.getAsStringList().isEmpty()) {
                        values.put(fieldId, mapping.getAsStringList().getFirst());
                    }
                } else {
                    values.put(fieldId, mapping.getAsString());
                }
            } catch (Exception e) {
                try {
                    values.put(fieldId, mapping.getAsString());
                } catch (Exception e2) {
                    Log.warn("AIRequestInputModal: Could not get value for field " + fieldId + ": " + e2.getMessage());
                }
            }
        }

        Map<String, Object> toolResult = new LinkedHashMap<>();
        toolResult.put("success", true);
        toolResult.put("result", values);
        String toolResultJson = GSON.toJson(toolResult);

        List<Map<String, Object>> requestMessages = new ArrayList<>(entry.requestMessages);
        Map<String, Object> toolMsg = new LinkedHashMap<>();
        toolMsg.put("role", "tool");
        toolMsg.put("tool_call_id", entry.toolCallId);
        toolMsg.put("content", toolResultJson);
        requestMessages.add(toolMsg);

        ChatCompletionExecutor executor = new ChatCompletionExecutor();
        ChatCompletionExecutor.Result result;
        try {
            result = executor.completeOneRoundWithRequestMessagesResult(
                    entry.guildId, entry.userId, entry.feature, entry.modelId,
                    requestMessages, null, null);
        } catch (Exception e) {
            Log.warn("AIRequestInputModal: completeOneRound failed: " + e.getMessage());
            ctx.getEvent().getHook().sendMessage("Something went wrong while continuing. Please try again.").setEphemeral(true).queue();
            return;
        }

        PendingUserInputStore.getInstance().remove(requestId);
        if (entry.resumer != null) {
            String out = result != null && result.content != null ? result.content : "";
            entry.resumer.resumeWithContent(out);
        }
        if (result != null && !result.tracked) {
            ctx.getEvent().getHook().sendMessage("Insufficient AI credits. An admin can add more in the dashboard.").setEphemeral(true).queue();
        } else {
            ctx.getEvent().getHook().sendMessage("Done! Check the chat for the response.").setEphemeral(true).queue();
        }
    }
}
