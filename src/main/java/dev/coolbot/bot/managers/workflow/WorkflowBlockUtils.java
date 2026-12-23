package dev.coolbot.bot.managers.workflow;

import com.google.gson.reflect.TypeToken;
import dev.coolbot.bot.utils.GsonUtils;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Small utility helpers shared by workflow block handlers.
 */
public final class WorkflowBlockUtils {

    private static final Type MAP_TYPE = new TypeToken<Map<String, Object>>() {}.getType();

    private WorkflowBlockUtils() {}

    public static String renderString(Map<String, Object> nodeData, String key, WorkflowExecutionContext context) {
        return renderString(nodeData, key, context, null);
    }

    public static String renderString(Map<String, Object> nodeData, String key, WorkflowExecutionContext context, String defaultValue) {
        if (nodeData == null || key == null) {
            return defaultValue;
        }
        Object raw = nodeData.get(key);
        if (raw == null) {
            return defaultValue;
        }
        return renderValue(raw, context, key, defaultValue);
    }

    public static String renderValue(Object raw, WorkflowExecutionContext context, String fieldName, String defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        String value = raw.toString();
        if (context == null) {
            return value;
        }
        LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
        if (!engine.isTemplate(value)) {
            return value;
        }
        Map<String, Object> templateContext = engine.buildContext(context);
        return engine.render(value, templateContext, context.getCurrentBlockId(), fieldName);
    }

    public static boolean renderBoolean(Map<String, Object> nodeData, String key, WorkflowExecutionContext context, boolean defaultValue) {
        String rendered = renderString(nodeData, key, context, String.valueOf(defaultValue));
        if (rendered == null || rendered.isBlank()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(rendered.trim());
    }

    public static Integer renderInteger(Map<String, Object> nodeData, String key, WorkflowExecutionContext context, Integer defaultValue) {
        String rendered = renderString(nodeData, key, context, defaultValue != null ? String.valueOf(defaultValue) : null);
        if (rendered == null || rendered.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(rendered.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    public static Long renderLong(Map<String, Object> nodeData, String key, WorkflowExecutionContext context, Long defaultValue) {
        String rendered = renderString(nodeData, key, context, defaultValue != null ? String.valueOf(defaultValue) : null);
        if (rendered == null || rendered.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(rendered.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    public static Double renderDouble(Map<String, Object> nodeData, String key, WorkflowExecutionContext context, Double defaultValue) {
        String rendered = renderString(nodeData, key, context, defaultValue != null ? String.valueOf(defaultValue) : null);
        if (rendered == null || rendered.isBlank()) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(rendered.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    public static Map<String, Object> toMap(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> cast = (Map<String, Object>) map;
            return cast;
        }
        return GsonUtils.getGson().fromJson(GsonUtils.getGson().toJson(value), MAP_TYPE);
    }

    public static List<Map<String, Object>> toMapList(List<?> values) {
        List<Map<String, Object>> mapped = new ArrayList<>();
        if (values == null) {
            return mapped;
        }
        for (Object value : values) {
            Map<String, Object> map = toMap(value);
            if (map != null) {
                mapped.add(map);
            }
        }
        return mapped;
    }
}
