package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.selections.SelectOption;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class WorkflowComponentBuilder {

    private WorkflowComponentBuilder() {}

    static List<ActionRow> buildActionRows(
            Map<String, Object> nodeData,
            WorkflowExecutionContext context,
            LiquidTemplateEngine engine,
            Map<String, Object> templateContext
    ) {
        List<ActionRow> actionRows = new ArrayList<>();
        Object buttonsObj = getConfigValue(nodeData, "buttons");
        Object selectMenuObj = getConfigValue(nodeData, "select_menu");

        boolean hasComponents = (buttonsObj instanceof List && !((List<?>) buttonsObj).isEmpty()) || selectMenuObj instanceof Map;
        Object useComponentsObj = nodeData.get("use_components");
        boolean useComponents = false;
        if (useComponentsObj instanceof Boolean) {
            useComponents = (Boolean) useComponentsObj;
        } else if (useComponentsObj instanceof String) {
            useComponents = Boolean.parseBoolean((String) useComponentsObj);
        } else if (hasComponents) {
            useComponents = true;
        }

        if (!useComponents && !hasComponents) {
            return actionRows;
        }

        if (buttonsObj instanceof List) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> buttons = (List<Map<String, Object>>) buttonsObj;
            List<Button> currentRow = new ArrayList<>();
            for (Map<String, Object> buttonDef : buttons) {
                Button button = buildButton(buttonDef, context, engine, templateContext);
                if (button == null) {
                    continue;
                }
                currentRow.add(button);
                if (currentRow.size() >= 5) {
                    actionRows.add(ActionRow.of(currentRow));
                    currentRow = new ArrayList<>();
                }
            }
            if (!currentRow.isEmpty()) {
                actionRows.add(ActionRow.of(currentRow));
            }
        }

        if (selectMenuObj instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> selectMenuDef = (Map<String, Object>) selectMenuObj;
            ActionRow selectRow = buildSelectMenu(selectMenuDef, context, engine, templateContext);
            if (selectRow != null) {
                actionRows.add(selectRow);
            }
        }

        return actionRows;
    }

    static Map<String, Object> describeComponents(Map<String, Object> nodeData) {
        Map<String, Object> description = new HashMap<>();
        Object buttons = getConfigValue(nodeData, "buttons");
        Object selectMenu = getConfigValue(nodeData, "select_menu");
        description.put("buttons", buttons);
        description.put("selectMenu", selectMenu);
        return description;
    }

    private static Object getConfigValue(Map<String, Object> nodeData, String key) {
        Object value = nodeData.get(key);
        if (value == null) {
            Object configObj = nodeData.get("config");
            if (configObj instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> config = (Map<String, Object>) configObj;
                value = config.get(key);
            }
        }
        return value;
    }

    private static Button buildButton(
            Map<String, Object> buttonDef,
            WorkflowExecutionContext context,
            LiquidTemplateEngine engine,
            Map<String, Object> templateContext
    ) {
        Object labelObj = buttonDef.get("label");
        String label = "Button";
        if (labelObj != null) {
            try {
                String labelTemplate = labelObj.toString();
                label = engine.isTemplate(labelTemplate)
                        ? engine.render(labelTemplate, templateContext, context.getCurrentBlockId(), "button_label")
                        : labelTemplate;
            } catch (RuntimeException e) {
                context.logError("Error rendering button label template: " + e.getMessage(), e);
                return null;
            }
        }
        if (label == null || label.trim().isEmpty()) {
            label = "Button";
        }
        label = trimTo(label.trim(), 80);

        String workflowId = buttonDef.get("workflow_id") != null ? buttonDef.get("workflow_id").toString() : null;
        if (workflowId == null || workflowId.isBlank()) {
            context.addWarning("Skipped a button with no workflow_id in block " + context.getCurrentBlockId());
            return null;
        }

        ButtonStyle style = parseButtonStyle(buttonDef.get("style"));
        if (style == ButtonStyle.LINK) {
            // Workflow buttons use a custom component ID, so LINK style is invalid here.
            context.addWarning("Button style 'link' is not supported for workflow buttons in block " + context.getCurrentBlockId() + "; using primary instead.");
            style = ButtonStyle.PRIMARY;
        }
        boolean disabled = false;
        Object disabledObj = buttonDef.get("disabled");
        if (disabledObj instanceof Boolean) {
            disabled = (Boolean) disabledObj;
        } else if (disabledObj instanceof String) {
            disabled = Boolean.parseBoolean((String) disabledObj);
        }

        return Button.of(style, "workflow:" + workflowId, label).withDisabled(disabled);
    }

    private static ActionRow buildSelectMenu(
            Map<String, Object> selectMenuDef,
            WorkflowExecutionContext context,
            LiquidTemplateEngine engine,
            Map<String, Object> templateContext
    ) {
        String workflowId = selectMenuDef.get("workflow_id") != null ? selectMenuDef.get("workflow_id").toString() : null;
        if (workflowId == null || workflowId.isBlank()) {
            context.addWarning("Skipped a select menu with no workflow_id in block " + context.getCurrentBlockId());
            return null;
        }

        String placeholder = selectMenuDef.get("placeholder") != null
                ? renderMaybeTemplate(selectMenuDef.get("placeholder").toString(), context, engine, templateContext, "select_placeholder")
                : "Choose an option";
        if (placeholder == null || placeholder.isBlank()) {
            placeholder = "Choose an option";
        }
        if (placeholder.length() > 150) {
            placeholder = placeholder.substring(0, 150);
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> optionDefs = selectMenuDef.get("options") instanceof List
                ? (List<Map<String, Object>>) selectMenuDef.get("options")
                : List.of();
        if (optionDefs.isEmpty()) {
            context.addWarning("Skipped a select menu with no options in block " + context.getCurrentBlockId());
            return null;
        }

        StringSelectMenu.Builder builder = StringSelectMenu.create("workflow:" + workflowId).setPlaceholder(placeholder);

        int minValues = parseInt(selectMenuDef.get("min_values"), 1);
        int maxValues = parseInt(selectMenuDef.get("max_values"), 1);
        maxValues = Math.max(1, Math.min(maxValues, Math.min(25, optionDefs.size())));
        minValues = Math.max(1, Math.min(minValues, maxValues));
        builder.setRequiredRange(minValues, maxValues);

        boolean disabled = false;
        Object disabledObj = selectMenuDef.get("disabled");
        if (disabledObj instanceof Boolean) {
            disabled = (Boolean) disabledObj;
        } else if (disabledObj instanceof String) {
            disabled = Boolean.parseBoolean((String) disabledObj);
        }
        builder.setDisabled(disabled);

        for (Map<String, Object> optionDef : optionDefs) {
            String label = optionDef.get("label") != null
                    ? renderMaybeTemplate(optionDef.get("label").toString(), context, engine, templateContext, "select_label")
                    : null;
            String value = optionDef.get("value") != null
                    ? renderMaybeTemplate(optionDef.get("value").toString(), context, engine, templateContext, "select_value")
                    : null;
            if (label == null || label.isBlank() || value == null || value.isBlank()) {
                continue;
            }
            SelectOption option = SelectOption.of(trimTo(label, 100), trimTo(value, 100));
            if (optionDef.get("description") != null) {
                String description = renderMaybeTemplate(optionDef.get("description").toString(), context, engine, templateContext, "select_description");
                if (description != null && !description.isBlank()) {
                    option = option.withDescription(trimTo(description, 100));
                }
            }
            builder.addOptions(option);
        }

        if (builder.build().getOptions().isEmpty()) {
            context.addWarning("Skipped a select menu because all options were invalid in block " + context.getCurrentBlockId());
            return null;
        }

        return ActionRow.of(builder.build());
    }

    private static String renderMaybeTemplate(
            String raw,
            WorkflowExecutionContext context,
            LiquidTemplateEngine engine,
            Map<String, Object> templateContext,
            String fieldName
    ) {
        if (raw == null) {
            return null;
        }
        return engine.isTemplate(raw)
                ? engine.render(raw, templateContext, context.getCurrentBlockId(), fieldName)
                : raw;
    }

    private static ButtonStyle parseButtonStyle(Object styleObj) {
        if (styleObj == null) {
            return ButtonStyle.PRIMARY;
        }
        if (styleObj instanceof Number) {
            return switch (((Number) styleObj).intValue()) {
                case 2 -> ButtonStyle.SECONDARY;
                case 3 -> ButtonStyle.SUCCESS;
                case 4 -> ButtonStyle.DANGER;
                case 5 -> ButtonStyle.LINK;
                default -> ButtonStyle.PRIMARY;
            };
        }
        String style = styleObj.toString().toLowerCase();
        return switch (style) {
            case "secondary", "2" -> ButtonStyle.SECONDARY;
            case "success", "3" -> ButtonStyle.SUCCESS;
            case "danger", "4" -> ButtonStyle.DANGER;
            case "link", "5" -> ButtonStyle.LINK;
            default -> ButtonStyle.PRIMARY;
        };
    }

    private static int parseInt(Object value, int fallback) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String trimTo(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
