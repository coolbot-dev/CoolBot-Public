package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowBlockUtils;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Beginner-friendly utility blocks for regex, list, date/time, and text/number helpers.
 */
public final class UtilityWorkflowBlocks {

    private static final Random RANDOM = new Random();

    private UtilityWorkflowBlocks() {}

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("regex_utils", UtilityWorkflowBlocks::executeRegex, regexDefinition());
        registry.registerBlock("list_utils", UtilityWorkflowBlocks::executeListUtils, listDefinition());
        registry.registerBlock("datetime_utils", UtilityWorkflowBlocks::executeDateTime, dateTimeDefinition());
        registry.registerBlock("text_number_utils", UtilityWorkflowBlocks::executeTextNumber, textNumberDefinition());
    }

    private static WorkflowBlockDefinition regexDefinition() {
        return new WorkflowBlockDefinition(
                "regex_utils",
                "regex_utils",
                "Regex Utils",
                "Utilities",
                "Match, extract, or replace text with regular expressions.",
                "#10B981",
                Arrays.asList(
                        selectInput("mode", "Mode", "Choose the regex operation",
                                option("match", "match"),
                                option("extract_first", "extract_first"),
                                option("extract_all", "extract_all"),
                                option("replace", "replace")
                        ),
                        new WorkflowBlockDefinition.BlockInput("input", "template", "Input", "Text to process.", true),
                        new WorkflowBlockDefinition.BlockInput("pattern", "template", "Pattern", "Regular expression pattern.", true),
                        new WorkflowBlockDefinition.BlockInput("replacement", "template", "Replacement", "Replacement text.", false)
                                .withDependsOn("mode=replace"),
                        new WorkflowBlockDefinition.BlockInput("flags", "string", "Flags", "Optional regex flags like i, m, or s.", false)
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("matched", "boolean", "Matched"),
                        new WorkflowBlockDefinition.BlockOutput("value", "string", "Value"),
                        new WorkflowBlockDefinition.BlockOutput("values", "array", "Values"),
                        new WorkflowBlockDefinition.BlockOutput("count", "number", "Count"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        );
    }

    private static WorkflowBlockDefinition listDefinition() {
        return new WorkflowBlockDefinition(
                "list_utils",
                "list_utils",
                "List Utils",
                "Utilities",
                "Split, join, dedupe, shuffle, or test whether a list contains a value.",
                "#10B981",
                Arrays.asList(
                        selectInput("mode", "Mode", "Choose the list operation",
                                option("split", "split"),
                                option("join", "join"),
                                option("unique", "unique"),
                                option("contains", "contains"),
                                option("shuffle", "shuffle")
                        ),
                        new WorkflowBlockDefinition.BlockInput("input", "template", "Input", "Source text or list value.", true),
                        new WorkflowBlockDefinition.BlockInput("delimiter", "string", "Delimiter", "Delimiter used to split or join values.", false, ",", null),
                        new WorkflowBlockDefinition.BlockInput("value", "template", "Contains Value", "Value to search for.", false)
                                .withDependsOn("mode=contains")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("items", "array", "Items"),
                        new WorkflowBlockDefinition.BlockOutput("value", "string", "Value"),
                        new WorkflowBlockDefinition.BlockOutput("count", "number", "Count"),
                        new WorkflowBlockDefinition.BlockOutput("contains", "boolean", "Contains"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        );
    }

    private static WorkflowBlockDefinition dateTimeDefinition() {
        return new WorkflowBlockDefinition(
                "datetime_utils",
                "datetime_utils",
                "Date/Time Utils",
                "Utilities",
                "Generate timestamps, format them, or add time in a specific timezone.",
                "#10B981",
                Arrays.asList(
                        selectInput("mode", "Mode", "Choose the date/time operation",
                                option("now", "now"),
                                option("format", "format"),
                                option("add", "add")
                        ),
                        new WorkflowBlockDefinition.BlockInput("timestamp", "template", "Timestamp", "Unix timestamp in seconds or milliseconds.", false)
                                .withDependsOn("mode=format"),
                        new WorkflowBlockDefinition.BlockInput("timezone", "string", "Timezone", "IANA timezone like America/New_York.", false, "UTC", null),
                        new WorkflowBlockDefinition.BlockInput("format", "string", "Format", "DateTimeFormatter pattern or 'discord'.", false, "yyyy-MM-dd HH:mm:ss", null)
                                .withDependsOn("mode=format"),
                        new WorkflowBlockDefinition.BlockInput("base_timestamp", "template", "Base Timestamp", "Unix timestamp in seconds or milliseconds.", false)
                                .withDependsOn("mode=add"),
                        new WorkflowBlockDefinition.BlockInput("amount", "number", "Amount", "Amount of time to add or subtract.", true, 0, null)
                                .withDependsOn("mode=add"),
                        selectInput("unit", "Unit", "Time unit for add/subtract",
                                option("minutes", "minutes"),
                                option("hours", "hours"),
                                option("days", "days")
                        ).withDependsOn("mode=add")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("timestamp_ms", "number", "Timestamp (ms)"),
                        new WorkflowBlockDefinition.BlockOutput("timestamp_s", "number", "Timestamp (s)"),
                        new WorkflowBlockDefinition.BlockOutput("formatted", "string", "Formatted"),
                        new WorkflowBlockDefinition.BlockOutput("iso", "string", "ISO"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        );
    }

    private static WorkflowBlockDefinition textNumberDefinition() {
        return new WorkflowBlockDefinition(
                "text_number_utils",
                "text_number_utils",
                "Text/Number Utils",
                "Utilities",
                "Transform text, clamp or round numbers, or generate a random integer.",
                "#10B981",
                Arrays.asList(
                        selectInput("mode", "Mode", "Choose the helper",
                                option("lowercase", "lowercase"),
                                option("uppercase", "uppercase"),
                                option("trim", "trim"),
                                option("round", "round"),
                                option("clamp", "clamp"),
                                option("random_int", "random_int")
                        ),
                        new WorkflowBlockDefinition.BlockInput("value", "template", "Value", "Input value.", false),
                        new WorkflowBlockDefinition.BlockInput("decimals", "number", "Decimals", "How many decimals to keep when rounding.", false, 0, null)
                                .withDependsOn("mode=round"),
                        new WorkflowBlockDefinition.BlockInput("min", "number", "Min", "Minimum allowed value.", true)
                                .withDependsOn("mode=clamp"),
                        new WorkflowBlockDefinition.BlockInput("max", "number", "Max", "Maximum allowed value.", true)
                                .withDependsOn("mode=clamp"),
                        new WorkflowBlockDefinition.BlockInput("random_min", "number", "Random Min", "Minimum random integer.", true, 0, null)
                                .withDependsOn("mode=random_int"),
                        new WorkflowBlockDefinition.BlockInput("random_max", "number", "Random Max", "Maximum random integer.", true, 100, null)
                                .withDependsOn("mode=random_int")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("value", "string", "Value"),
                        new WorkflowBlockDefinition.BlockOutput("number", "number", "Number"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        );
    }

    private static Map<String, Object> executeRegex(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "match");
        String input = WorkflowBlockUtils.renderString(nodeData, "input", context, "");
        String patternString = WorkflowBlockUtils.renderString(nodeData, "pattern", context, "");
        String flags = WorkflowBlockUtils.renderString(nodeData, "flags", context, "");

        try {
            Pattern pattern = Pattern.compile(patternString, parseFlags(flags));
            Matcher matcher = pattern.matcher(input);
            switch (mode) {
                case "extract_first" -> {
                    String value = matcher.find() ? matcher.group() : null;
                    outputs.put("matched", value != null);
                    outputs.put("value", value);
                    outputs.put("count", value != null ? 1 : 0);
                }
                case "extract_all" -> {
                    List<String> values = new ArrayList<>();
                    while (matcher.find()) {
                        values.add(matcher.group());
                    }
                    outputs.put("matched", !values.isEmpty());
                    outputs.put("values", values);
                    outputs.put("count", values.size());
                }
                case "replace" -> {
                    String replacement = WorkflowBlockUtils.renderString(nodeData, "replacement", context, "");
                    String value = matcher.replaceAll(replacement);
                    outputs.put("matched", !value.equals(input));
                    outputs.put("value", value);
                    outputs.put("count", value.equals(input) ? 0 : 1);
                }
                default -> {
                    boolean matched = matcher.find();
                    outputs.put("matched", matched);
                    outputs.put("count", matched ? 1 : 0);
                }
            }
            outputs.put("flow_out", true);
            return outputs;
        } catch (PatternSyntaxException e) {
            context.logError("Regex pattern is invalid", e);
            throw e;
        }
    }

    private static Map<String, Object> executeListUtils(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "split");
        String delimiter = WorkflowBlockUtils.renderString(nodeData, "delimiter", context, ",");
        List<String> items = normalizeList(WorkflowBlockUtils.renderString(nodeData, "input", context, ""));

        switch (mode) {
            case "join" -> {
                outputs.put("items", items);
                outputs.put("value", String.join(delimiter, items));
                outputs.put("count", items.size());
            }
            case "unique" -> {
                List<String> unique = new ArrayList<>(new LinkedHashSet<>(items));
                outputs.put("items", unique);
                outputs.put("count", unique.size());
            }
            case "contains" -> {
                String value = WorkflowBlockUtils.renderString(nodeData, "value", context, "");
                outputs.put("items", items);
                outputs.put("contains", items.contains(value));
                outputs.put("count", items.size());
            }
            case "shuffle" -> {
                List<String> shuffled = new ArrayList<>(items);
                Collections.shuffle(shuffled, RANDOM);
                outputs.put("items", shuffled);
                outputs.put("count", shuffled.size());
            }
            default -> {
                String input = WorkflowBlockUtils.renderString(nodeData, "input", context, "");
                List<String> split = input.isBlank() ? List.of() : Arrays.stream(input.split(Pattern.quote(delimiter)))
                        .map(String::trim)
                        .filter(value -> !value.isBlank())
                        .toList();
                outputs.put("items", split);
                outputs.put("count", split.size());
            }
        }
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executeDateTime(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "now");
        ZoneId zoneId = safeZoneId(WorkflowBlockUtils.renderString(nodeData, "timezone", context, "UTC"));
        ZonedDateTime dateTime;

        switch (mode) {
            case "format" -> {
                Long timestamp = parseTimestamp(WorkflowBlockUtils.renderString(nodeData, "timestamp", context));
                dateTime = timestamp != null
                        ? Instant.ofEpochMilli(timestamp).atZone(zoneId)
                        : ZonedDateTime.now(zoneId);
            }
            case "add" -> {
                Long baseTimestamp = parseTimestamp(WorkflowBlockUtils.renderString(nodeData, "base_timestamp", context));
                dateTime = baseTimestamp != null
                        ? Instant.ofEpochMilli(baseTimestamp).atZone(zoneId)
                        : ZonedDateTime.now(zoneId);
                int amount = WorkflowBlockUtils.renderInteger(nodeData, "amount", context, 0);
                String unit = WorkflowBlockUtils.renderString(nodeData, "unit", context, "hours");
                dateTime = switch (unit) {
                    case "minutes" -> dateTime.plusMinutes(amount);
                    case "days" -> dateTime.plusDays(amount);
                    default -> dateTime.plusHours(amount);
                };
            }
            default -> dateTime = ZonedDateTime.now(zoneId);
        }

        String format = WorkflowBlockUtils.renderString(nodeData, "format", context, "yyyy-MM-dd HH:mm:ss");
        outputs.put("timestamp_ms", dateTime.toInstant().toEpochMilli());
        outputs.put("timestamp_s", dateTime.toInstant().getEpochSecond());
        outputs.put("iso", dateTime.toInstant().toString());
        outputs.put("formatted", "discord".equalsIgnoreCase(format)
                ? "<t:" + dateTime.toInstant().getEpochSecond() + ":F>"
                : dateTime.format(DateTimeFormatter.ofPattern(format)));
        outputs.put("flow_out", true);
        return outputs;
    }

    private static Map<String, Object> executeTextNumber(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "trim");
        String rawValue = WorkflowBlockUtils.renderString(nodeData, "value", context, "");

        switch (mode) {
            case "lowercase" -> outputs.put("value", rawValue.toLowerCase(Locale.ROOT));
            case "uppercase" -> outputs.put("value", rawValue.toUpperCase(Locale.ROOT));
            case "round" -> {
                double value = parseNumber(rawValue, 0);
                int decimals = Math.max(0, WorkflowBlockUtils.renderInteger(nodeData, "decimals", context, 0));
                double scale = Math.pow(10, decimals);
                double rounded = Math.round(value * scale) / scale;
                outputs.put("number", rounded);
                outputs.put("value", String.valueOf(rounded));
            }
            case "clamp" -> {
                double value = parseNumber(rawValue, 0);
                double min = WorkflowBlockUtils.renderDouble(nodeData, "min", context, 0d);
                double max = WorkflowBlockUtils.renderDouble(nodeData, "max", context, 0d);
                double clamped = Math.max(min, Math.min(max, value));
                outputs.put("number", clamped);
                outputs.put("value", String.valueOf(clamped));
            }
            case "random_int" -> {
                int min = WorkflowBlockUtils.renderInteger(nodeData, "random_min", context, 0);
                int max = WorkflowBlockUtils.renderInteger(nodeData, "random_max", context, 100);
                int lower = Math.min(min, max);
                int upper = Math.max(min, max);
                int randomValue = lower + RANDOM.nextInt((upper - lower) + 1);
                outputs.put("number", randomValue);
                outputs.put("value", String.valueOf(randomValue));
            }
            default -> outputs.put("value", rawValue.trim());
        }
        outputs.put("flow_out", true);
        return outputs;
    }

    private static WorkflowBlockDefinition.BlockInput selectInput(String name, String label, String description, WorkflowBlockDefinition.Option... options) {
        return new WorkflowBlockDefinition.BlockInput(name, "string", label, description, true, null, Arrays.asList(options));
    }

    private static WorkflowBlockDefinition.Option option(String label, Object value) {
        return new WorkflowBlockDefinition.Option(label, value);
    }

    private static int parseFlags(String rawFlags) {
        int flags = 0;
        if (rawFlags == null) {
            return flags;
        }
        for (char rawFlag : rawFlags.toCharArray()) {
            switch (rawFlag) {
                case 'i' -> flags |= Pattern.CASE_INSENSITIVE;
                case 'm' -> flags |= Pattern.MULTILINE;
                case 's' -> flags |= Pattern.DOTALL;
                default -> {
                }
            }
        }
        return flags;
    }

    private static List<String> normalizeList(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return List.of();
        }
        return Arrays.stream(rawValue.split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
    }

    private static Long parseTimestamp(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return null;
        }
        try {
            long value = Long.parseLong(rawValue.trim());
            return value < 1_000_000_000_000L ? value * 1000 : value;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static ZoneId safeZoneId(String timezone) {
        try {
            return ZoneId.of(timezone != null && !timezone.isBlank() ? timezone : "UTC");
        } catch (Exception ignored) {
            return ZoneId.of("UTC");
        }
    }

    private static double parseNumber(String rawValue, double fallback) {
        try {
            return rawValue != null && !rawValue.isBlank() ? Double.parseDouble(rawValue.trim()) : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
