package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.ChatCompletionExecutor;
import dev.coolbot.bot.services.PendingUserInputStore;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.modals.Modal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Button handler for ai_request_input:requestId. Loads pending schema from store and shows a modal (text + dropdowns).
 */
public class AIRequestInputButton implements IButtonInteraction {

    @Override
    public String getName() {
        return "ai_request_input";
    }

    @Override
    public boolean canDefer() {
        return false; // We must reply with a modal, so we cannot defer
    }

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String buttonId = ctx.getId();
        if (!buttonId.startsWith("ai_request_input:")) {
            ctx.respond("Invalid button.", true);
            return;
        }
        String[] parts = buttonId.split(":", 2);
        if (parts.length < 2) {
            ctx.respond("Invalid button format.", true);
            return;
        }
        String requestId = parts[1];
        PendingUserInputStore.Entry entry = PendingUserInputStore.getInstance().get(requestId);
        if (entry == null) {
            ctx.respond("This request has expired. Please send your message again.", true);
            return;
        }
        if (!entry.userId.equals(ctx.getAuthorId())) {
            ctx.respond("Only the user who started this can answer.", true);
            return;
        }
        String title = entry.title != null && entry.title.length() > 45 ? entry.title.substring(0, 45) : entry.title;
        Modal.Builder modalBuilder = Modal.create("ai_request_input_modal:" + requestId, title);
        List<Map<String, Object>> fields = entry.fields;
        if (fields == null || fields.isEmpty()) {
            ctx.respond("No fields configured.", true);
            return;
        }
        for (int i = 0; i < Math.min(fields.size(), 5); i++) {
            Map<String, Object> field = fields.get(i);
            String fieldId = safeComponentId(field.get("id"), i);
            String label = String.valueOf(field.get("label"));
            if (label.length() > 45) label = label.substring(0, 45);
            String type = field.get("type") != null ? field.get("type").toString().toLowerCase() : "text";
            boolean required = field.get("required") instanceof Boolean && (Boolean) field.get("required");

            if ("dropdown".equals(type)) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> options = (List<Map<String, Object>>) field.get("options");
                if (options == null || options.isEmpty()) {
                    continue;
                }
                List<SelectOption> selectOptions = new ArrayList<>();
                SelectOption defaultOpt = null;
                String defaultVal = field.get("default_value") != null ? field.get("default_value").toString() : null;
                for (Map<String, Object> opt : options) {
                    String val = opt.get("value") != null ? opt.get("value").toString() : "";
                    String lab = opt.get("label") != null ? opt.get("label").toString() : val;
                    if (lab.length() > 100) lab = lab.substring(0, 100);
                    SelectOption so = SelectOption.of(lab, val);
                    selectOptions.add(so);
                    if (defaultVal != null && defaultVal.equals(val)) defaultOpt = so;
                }
                if (selectOptions.size() > 25) selectOptions = selectOptions.subList(0, 25);
                StringSelectMenu.Builder selectBuilder = StringSelectMenu.create(fieldId)
                        .addOptions(selectOptions)
                        .setMinValues(1)
                        .setMaxValues(1)
                        .setRequired(required);
                if (defaultOpt != null) selectBuilder.setDefaultOptions(defaultOpt);
                modalBuilder.addComponents(Label.of(label, selectBuilder.build()));
            } else {
                String styleStr = field.get("style") != null ? field.get("style").toString().toLowerCase() : "short";
                TextInputStyle style = "paragraph".equals(styleStr) || "long".equals(styleStr) ? TextInputStyle.PARAGRAPH : TextInputStyle.SHORT;
                String placeholder = field.get("placeholder") != null ? field.get("placeholder").toString() : "";
                if (placeholder.length() > 100) placeholder = placeholder.substring(0, 100);
                Object defaultVal = field.get("default_value");
                int maxLength = 4000;
                if (field.get("max_length") instanceof Number) maxLength = Math.min(((Number) field.get("max_length")).intValue(), 4000);
                int minLength = 0;
                if (field.get("min_length") instanceof Number) minLength = Math.max(((Number) field.get("min_length")).intValue(), 0);

                TextInput.Builder inputBuilder = TextInput.create(fieldId, style)
                        .setRequired(required)
                        .setMaxLength(maxLength)
                        .setMinLength(minLength);
                if (!placeholder.isEmpty()) inputBuilder.setPlaceholder(placeholder);
                if (defaultVal != null && !defaultVal.toString().isEmpty()) inputBuilder.setValue(defaultVal.toString());
                modalBuilder.addComponents(Label.of(label, inputBuilder.build()));
            }
        }
        try {
            ctx.getEvent().replyModal(modalBuilder.build()).queue(
                    ignored -> clearInputButtons(ctx),
                    err -> ctx.respond("Could not show the form. Please try again.", true));
        } catch (Exception e) {
            Log.warn("AIRequestInputButton: Failed to show modal: " + e.getMessage());
            ctx.respond("Could not show the form. Please try again.", true);
        }
    }

    private static String safeComponentId(Object id, int index) {
        if (id == null || id.toString().trim().isEmpty()) return "field_" + index;
        String s = id.toString().trim();
        if (s.length() > 100) s = s.substring(0, 100);
        return s;
    }

    private static void clearInputButtons(ButtonInteractionContext ctx) {
        try {
            ctx.getMessage().editMessageComponents().queue();
        } catch (Exception e) {
            Log.warn("AIRequestInputButton: Failed to clear input buttons: " + e.getMessage());
        }
    }
}
