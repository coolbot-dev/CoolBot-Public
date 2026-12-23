package dev.coolbot.bot.managers.workflow.blocks;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.managers.workflow.LiquidTemplateEngine;
import dev.coolbot.bot.managers.workflow.WorkflowBlockDefinition;
import dev.coolbot.bot.managers.workflow.WorkflowBlockRegistry;
import dev.coolbot.bot.managers.workflow.WorkflowBlockUtils;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.Channel;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.PrivateChannel;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;
import net.dv8tion.jda.api.entities.channel.middleman.MessageChannel;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.requests.restaction.ChannelAction;

import java.awt.Color;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public final class DiscordActionBlocks {

    private DiscordActionBlocks() {}

    public static void register(WorkflowBlockRegistry registry) {
        registry.registerBlock("discord_lookup", DiscordActionBlocks::executeLookup, lookupDefinition());
        registry.registerBlock("message_action", DiscordActionBlocks::executeMessageAction, messageDefinition());
        registry.registerBlock("member_action", DiscordActionBlocks::executeMemberAction, memberActionDefinition());
        registry.registerBlock("message_delivery", DiscordActionBlocks::executeMessageDelivery, messageDeliveryDefinition());
        registry.registerBlock("channel_action", DiscordActionBlocks::executeChannelAction, channelDefinition());
        registry.registerBlock("voice_action", DiscordActionBlocks::executeVoiceAction, voiceDefinition());
    }

    private static WorkflowBlockDefinition lookupDefinition() {
        return new WorkflowBlockDefinition(
                "discord_lookup",
                "discord_lookup",
                "Discord Lookup",
                "Discord",
                "Look up a member, user, role, channel, or message and return a normalized object.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose what to look up", true, null, null)
                                .withEditorKind("select")
                                .withOptionSource("discord_lookup_modes"),
                        new WorkflowBlockDefinition.BlockInput("member_id", "template", "Member", "Pick the guild member to look up or switch to a variable/template.", true)
                                .withDependsOn("mode=member")
                                .withEditorKind("entity_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a member"),
                        new WorkflowBlockDefinition.BlockInput("user_id", "template", "User", "Pick the Discord user to look up or switch to a variable/template.", true)
                                .withDependsOn("mode=user")
                                .withEditorKind("entity_picker")
                                .withResourceType("user")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a user"),
                        new WorkflowBlockDefinition.BlockInput("role_id", "template", "Role", "Pick the role to look up or switch to a variable/template.", true)
                                .withDependsOn("mode=role")
                                .withEditorKind("entity_picker")
                                .withResourceType("role")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a role"),
                        new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel", "Pick the channel to look up or switch to a variable/template.", true)
                                .withDependsOn("mode=channel")
                                .withEditorKind("entity_picker")
                                .withResourceType("channel")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a channel"),
                        new WorkflowBlockDefinition.BlockInput("message_lookup_mode", "string", "Message Source", "Look up the current workflow message or paste a different message ID/link.", false, "current_message", Arrays.asList(
                                option("Current workflow message", "current_message"),
                                option("Paste message ID or link", "paste_message")
                        ))
                                .withDependsOn("mode=message")
                                .withEditorKind("select"),
                        new WorkflowBlockDefinition.BlockInput("message_id", "template", "Message", "Use the current workflow message or paste a message ID/link.", false)
                                .withDependsOn("mode=message")
                                .withEditorKind("message_ref")
                                .withAllowTemplate(true)
                                .withPlaceholder("Paste a message link or ID")
                                .withRequiredUserPermissions("VIEW_CHANNEL", "MESSAGE_HISTORY")
                                .withRequiredBotPermissions("VIEW_CHANNEL", "MESSAGE_HISTORY"),
                        new WorkflowBlockDefinition.BlockInput("source_channel_id", "template", "Lookup Channel", "Choose the channel containing that message, or leave blank to use the current channel.", false)
                                .withDependsOn("mode=message")
                                .withEditorKind("entity_picker")
                                .withResourceType("text_channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("VIEW_CHANNEL", "MESSAGE_HISTORY")
                                .withRequiredBotPermissions("VIEW_CHANNEL", "MESSAGE_HISTORY")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("found", "boolean", "Found"),
                        new WorkflowBlockDefinition.BlockOutput("entity", "object", "Entity"),
                        new WorkflowBlockDefinition.BlockOutput("entity_id", "string", "Entity ID"),
                        new WorkflowBlockDefinition.BlockOutput("entity_name", "string", "Entity Name"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);
    }

    private static WorkflowBlockDefinition messageDefinition() {
        return new WorkflowBlockDefinition(
                "message_action",
                "message_action",
                "Message Action",
                "Discord",
                "Fetch message history or purge messages from a channel.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose the message action", true, null, null)
                                .withEditorKind("select")
                                .withOptionSource("message_action_modes"),
                        new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel", "Pick the channel to read from. Defaults to the current channel.", false)
                                .withEditorKind("entity_picker")
                                .withResourceType("text_channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("VIEW_CHANNEL")
                                .withRequiredBotPermissions("VIEW_CHANNEL"),
                        new WorkflowBlockDefinition.BlockInput("limit", "number", "History Limit", "How many recent messages to fetch (1-100).", true, 25, null)
                                .withDependsOn("mode=fetch_history")
                                .withEditorKind("number")
                                .withRequiredUserPermissions("MESSAGE_HISTORY")
                                .withRequiredBotPermissions("MESSAGE_HISTORY"),
                        new WorkflowBlockDefinition.BlockInput("before_message_id", "template", "Before Message", "Optionally fetch history before a specific message ID/link.", false)
                                .withDependsOn("mode=fetch_history")
                                .withEditorKind("message_ref")
                                .withAllowTemplate(true)
                                .withPlaceholder("Paste a message link or ID")
                                .withRequiredUserPermissions("MESSAGE_HISTORY")
                                .withRequiredBotPermissions("MESSAGE_HISTORY"),
                        new WorkflowBlockDefinition.BlockInput("purge_amount", "number", "Purge Amount", "How many recent messages to purge (1-100).", true, 25, null)
                                .withDependsOn("mode=purge")
                                .withEditorKind("number")
                                .withRequiredUserPermissions("MANAGE_MESSAGES", "MESSAGE_HISTORY")
                                .withRequiredBotPermissions("MANAGE_MESSAGES", "MESSAGE_HISTORY")
                                .withDestructive(true),
                        new WorkflowBlockDefinition.BlockInput("max_age_days", "number", "Max Age (Days)", "Ignore messages older than this many days (Discord bulk delete limit is 14).", false, 14, null)
                                .withDependsOn("mode=purge")
                                .withEditorKind("number")
                                .withRequiredUserPermissions("MANAGE_MESSAGES", "MESSAGE_HISTORY")
                                .withRequiredBotPermissions("MANAGE_MESSAGES", "MESSAGE_HISTORY")
                                .withDestructive(true)
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("success", "boolean", "Success"),
                        new WorkflowBlockDefinition.BlockOutput("messages", "array", "Messages"),
                        new WorkflowBlockDefinition.BlockOutput("count", "number", "Count"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);
    }

    private static WorkflowBlockDefinition memberActionDefinition() {
        return new WorkflowBlockDefinition(
                "member_action",
                "member_action",
                "Member Action",
                "Discord",
                "Add or remove roles, kick, ban, or timeout a member from one beginner-friendly block.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose the member action", true, null, null)
                                .withEditorKind("select")
                                .withOptionSource("member_action_modes"),
                        new WorkflowBlockDefinition.BlockInput("member_id", "template", "Member", "Pick the target member or switch to a variable/template.", true)
                                .withEditorKind("entity_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a member"),
                        new WorkflowBlockDefinition.BlockInput("reason", "template", "Reason", "Optional moderation reason.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true)
                                .withPlaceholder("Optional reason"),
                        new WorkflowBlockDefinition.BlockInput("role_id", "template", "Role", "Role to add or remove.", true)
                                .withDependsOn("mode=add_role")
                                .withEditorKind("entity_picker")
                                .withResourceType("role")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a role")
                                .withRequiredUserPermissions("MANAGE_ROLES")
                                .withRequiredBotPermissions("MANAGE_ROLES"),
                        new WorkflowBlockDefinition.BlockInput("role_id", "template", "Role", "Role to add or remove.", true)
                                .withDependsOn("mode=remove_role")
                                .withEditorKind("entity_picker")
                                .withResourceType("role")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a role")
                                .withRequiredUserPermissions("MANAGE_ROLES")
                                .withRequiredBotPermissions("MANAGE_ROLES"),
                        new WorkflowBlockDefinition.BlockInput("delete_days", "number", "Delete Days", "How many days of messages to delete when banning (0-7).", false, 0, null)
                                .withDependsOn("mode=ban")
                                .withEditorKind("number")
                                .withDestructive(true)
                                .withRequiredUserPermissions("BAN_MEMBERS")
                                .withRequiredBotPermissions("BAN_MEMBERS"),
                        new WorkflowBlockDefinition.BlockInput("duration_minutes", "number", "Duration (Minutes)", "How long to timeout the member (max 28 days).", true)
                                .withDependsOn("mode=timeout")
                                .withEditorKind("number")
                                .withDestructive(true)
                                .withRequiredUserPermissions("MODERATE_MEMBERS")
                                .withRequiredBotPermissions("MODERATE_MEMBERS")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("success", "boolean", "Success"),
                        new WorkflowBlockDefinition.BlockOutput("member", "object", "Member"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);
    }

    private static WorkflowBlockDefinition messageDeliveryDefinition() {
        return new WorkflowBlockDefinition(
                "message_delivery",
                "message_delivery",
                "Send Message",
                "Discord",
                "Send in the current context, to another channel, or by DM from one mode-based block.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose where the message should be delivered.", true, null, null)
                                .withEditorKind("select")
                                .withOptionSource("message_delivery_modes"),
                        new WorkflowBlockDefinition.BlockInput("message", "template", "Message", "Message content to send.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("ephemeral", "boolean", "Ephemeral", "Only visible to the user who triggered the interaction.", false, false, null)
                                .withDependsOn("mode=current_context")
                                .withEditorKind("toggle"),
                        new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel", "Channel to send the message to.", true)
                                .withDependsOn("mode=channel")
                                .withEditorKind("entity_picker")
                                .withResourceType("text_channel")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a channel"),
                        new WorkflowBlockDefinition.BlockInput("user_id", "template", "User", "User to DM.", true)
                                .withDependsOn("mode=dm")
                                .withEditorKind("entity_picker")
                                .withResourceType("user")
                                .withAllowTemplate(true)
                                .withPlaceholder("Select a user"),
                        new WorkflowBlockDefinition.BlockInput("use_embed", "boolean", "Use Embed", "Send an embed instead of plain text.", false, false, null)
                                .withEditorKind("toggle"),
                        new WorkflowBlockDefinition.BlockInput("embed_title", "template", "Embed Title", "Embed title.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("embed_description", "template", "Embed Description", "Embed description.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("embed_color", "string", "Embed Color", "Embed color (hex like #5865F2).", false, "#5865F2", null)
                                .withEditorKind("text"),
                        new WorkflowBlockDefinition.BlockInput("embed_footer", "template", "Embed Footer", "Embed footer text.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("embed_thumbnail", "template", "Embed Thumbnail URL", "Thumbnail image URL.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("embed_image", "template", "Embed Image URL", "Main embed image URL.", false)
                                .withEditorKind("text")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("use_components", "boolean", "Use Components", "Add buttons or a select menu.", false, false, null)
                                .withEditorKind("toggle"),
                        new WorkflowBlockDefinition.BlockInput("buttons", "array", "Buttons", "Array of button definitions.", false)
                                .withEditorKind("template")
                                .withAllowTemplate(true),
                        new WorkflowBlockDefinition.BlockInput("select_menu", "object", "Select Menu", "Select menu definition.", false)
                                .withEditorKind("template")
                                .withAllowTemplate(true)
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("success", "boolean", "Success"),
                        new WorkflowBlockDefinition.BlockOutput("message_id", "string", "Message ID"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);
    }

    private static WorkflowBlockDefinition channelDefinition() {
        return new WorkflowBlockDefinition(
                "channel_action",
                "channel_action",
                "Channel Action",
                "Discord",
                "Create, delete, or thread channels with a single mode-based block.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose the channel action", true, null, null)
                                .withEditorKind("select")
                                .withOptionSource("channel_action_modes"),
                        new WorkflowBlockDefinition.BlockInput("channel_name", "template", "Channel Name", "New channel name.", true)
                                .withDependsOn("mode=create_channel")
                                .withEditorKind("text")
                                .withAllowTemplate(true)
                                .withPlaceholder("new-channel")
                                .withRequiredUserPermissions("MANAGE_CHANNEL")
                                .withRequiredBotPermissions("MANAGE_CHANNEL"),
                        new WorkflowBlockDefinition.BlockInput("channel_type", "string", "Channel Type", "What kind of channel to create", true, "text", null)
                                .withDependsOn("mode=create_channel")
                                .withEditorKind("select")
                                .withOptionSource("channel_creation_types")
                                .withRequiredUserPermissions("MANAGE_CHANNEL")
                                .withRequiredBotPermissions("MANAGE_CHANNEL"),
                        new WorkflowBlockDefinition.BlockInput("category_id", "template", "Category", "Optional category to create the channel in.", false)
                                .withDependsOn("mode=create_channel")
                                .withEditorKind("entity_picker")
                                .withResourceType("category_channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("MANAGE_CHANNEL")
                                .withRequiredBotPermissions("MANAGE_CHANNEL"),
                        new WorkflowBlockDefinition.BlockInput("topic", "template", "Topic", "Optional topic for text channels.", false)
                                .withDependsOn("mode=create_channel")
                                .withEditorKind("text")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("MANAGE_CHANNEL")
                                .withRequiredBotPermissions("MANAGE_CHANNEL"),
                        new WorkflowBlockDefinition.BlockInput("channel_id", "template", "Channel", "Pick the channel to delete or switch to a variable/template.", true)
                                .withDependsOn("mode=delete_channel")
                                .withEditorKind("entity_picker")
                                .withResourceType("channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("MANAGE_CHANNEL")
                                .withRequiredBotPermissions("MANAGE_CHANNEL")
                                .withDestructive(true),
                        new WorkflowBlockDefinition.BlockInput("thread_parent_channel_id", "template", "Parent Channel", "Channel that should receive the new thread. Defaults to the current channel.", false)
                                .withDependsOn("mode=create_thread")
                                .withEditorKind("entity_picker")
                                .withResourceType("text_channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("CREATE_PUBLIC_THREADS")
                                .withRequiredBotPermissions("CREATE_PUBLIC_THREADS"),
                        new WorkflowBlockDefinition.BlockInput("thread_name", "template", "Thread Name", "New thread name.", true)
                                .withDependsOn("mode=create_thread")
                                .withEditorKind("text")
                                .withAllowTemplate(true)
                                .withPlaceholder("new-thread")
                                .withRequiredUserPermissions("CREATE_PUBLIC_THREADS")
                                .withRequiredBotPermissions("CREATE_PUBLIC_THREADS"),
                        new WorkflowBlockDefinition.BlockInput("thread_auto_archive_minutes", "number", "Auto Archive Minutes", "Thread auto archive duration in minutes.", false, 60, null)
                                .withDependsOn("mode=create_thread")
                                .withEditorKind("number")
                                .withRequiredUserPermissions("CREATE_PUBLIC_THREADS")
                                .withRequiredBotPermissions("CREATE_PUBLIC_THREADS"),
                        new WorkflowBlockDefinition.BlockInput("archive_channel_id", "template", "Archive Channel", "Channel ID to archive/export.", true)
                                .withDependsOn("mode=archive_export")
                                .withEditorKind("entity_picker")
                                .withResourceType("text_channel")
                                .withAllowTemplate(true)
                                .withAudience("advanced")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("success", "boolean", "Success"),
                        new WorkflowBlockDefinition.BlockOutput("channel_id", "string", "Channel ID"),
                        new WorkflowBlockDefinition.BlockOutput("channel", "object", "Channel"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);
    }

    private static WorkflowBlockDefinition voiceDefinition() {
        return new WorkflowBlockDefinition(
                "voice_action",
                "voice_action",
                "Voice Action",
                "Discord",
                "Move one member, many members, or everyone from a source voice channel.",
                "#3B82F6",
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockInput("mode", "string", "Mode", "Choose the voice action", true, null, null)
                                .withEditorKind("select")
                                .withOptionSource("voice_action_modes"),
                        new WorkflowBlockDefinition.BlockInput("target_channel_id", "template", "Target Voice Channel", "Voice channel to move members into.", true)
                                .withEditorKind("entity_picker")
                                .withResourceType("voice_channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("MOVE_MEMBERS")
                                .withRequiredBotPermissions("MOVE_MEMBERS"),
                        new WorkflowBlockDefinition.BlockInput("member_id", "template", "Member", "Member to move.", true)
                                .withDependsOn("mode=move_member")
                                .withEditorKind("entity_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("MOVE_MEMBERS")
                                .withRequiredBotPermissions("MOVE_MEMBERS"),
                        new WorkflowBlockDefinition.BlockInput("member_ids", "array", "Members", "Pick one or more members to move.", false)
                                .withDependsOn("mode=move_members")
                                .withEditorKind("entity_multi_picker")
                                .withResourceType("member")
                                .withAllowTemplate(true)
                                .withMultiValue(true)
                                .withRequiredUserPermissions("MOVE_MEMBERS")
                                .withRequiredBotPermissions("MOVE_MEMBERS"),
                        new WorkflowBlockDefinition.BlockInput("source_channel_id", "template", "Source Voice Channel", "Move everyone currently in this voice channel.", false)
                                .withDependsOn("mode=move_members")
                                .withEditorKind("entity_picker")
                                .withResourceType("voice_channel")
                                .withAllowTemplate(true)
                                .withRequiredUserPermissions("MOVE_MEMBERS", "VIEW_CHANNEL")
                                .withRequiredBotPermissions("MOVE_MEMBERS", "VIEW_CHANNEL")
                ),
                Arrays.asList(
                        new WorkflowBlockDefinition.BlockOutput("success", "boolean", "Success"),
                        new WorkflowBlockDefinition.BlockOutput("moved_count", "number", "Moved Count"),
                        new WorkflowBlockDefinition.BlockOutput("members", "array", "Moved Members"),
                        new WorkflowBlockDefinition.BlockOutput("next", "flow", "Next")
                )
        ).withGuildOnly(true);
    }

    private static Map<String, Object> executeLookup(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "member");
        if (context.getGuild() == null) {
            context.logError("Discord lookup requires a guild context");
            return outputs;
        }

        try {
            switch (mode) {
                case "member" -> {
                    if (context.isDryRun()) {
                        context.addLiveRead("discord_lookup", "Member lookup", "Looked up a live guild member.", Map.of("mode", mode));
                    }
                    Member member = context.getGuild().getMemberById(WorkflowBlockUtils.renderString(nodeData, "member_id", context));
                    populateEntityOutputs(outputs, member != null, normalizeMember(member), member != null ? member.getId() : null, member != null ? member.getEffectiveName() : null);
                }
                case "user" -> {
                    if (context.isDryRun()) {
                        context.addLiveRead("discord_lookup", "User lookup", "Looked up a live Discord user.", Map.of("mode", mode));
                    }
                    String userId = WorkflowBlockUtils.renderString(nodeData, "user_id", context);
                    User user = userId != null ? Bot.jda.getUserById(userId) : null;
                    if (user == null && userId != null) {
                        user = Bot.jda.retrieveUserById(userId).complete();
                    }
                    populateEntityOutputs(outputs, user != null, normalizeUser(user), user != null ? user.getId() : null, user != null ? user.getName() : null);
                }
                case "role" -> {
                    if (context.isDryRun()) {
                        context.addLiveRead("discord_lookup", "Role lookup", "Looked up a live guild role.", Map.of("mode", mode));
                    }
                    Role role = context.getGuild().getRoleById(WorkflowBlockUtils.renderString(nodeData, "role_id", context));
                    populateEntityOutputs(outputs, role != null, normalizeRole(role), role != null ? role.getId() : null, role != null ? role.getName() : null);
                }
                case "channel" -> {
                    if (context.isDryRun()) {
                        context.addLiveRead("discord_lookup", "Channel lookup", "Looked up a live guild channel.", Map.of("mode", mode));
                    }
                    GuildChannel channel = context.getGuild().getGuildChannelById(WorkflowBlockUtils.renderString(nodeData, "channel_id", context));
                    populateEntityOutputs(outputs, channel != null, normalizeChannel(channel), channel != null ? channel.getId() : null, channel != null ? channel.getName() : null);
                }
                case "message" -> {
                    GuildMessageChannel channel = resolveGuildMessageChannel(context, WorkflowBlockUtils.renderString(nodeData, "source_channel_id", context, context.getChannelId()));
                    Message message = null;
                    if (channel != null) {
                        String lookupMode = WorkflowBlockUtils.renderString(nodeData, "message_lookup_mode", context, "current_message");
                        String defaultMessageId = context.getVariable("message_id") != null ? String.valueOf(context.getVariable("message_id")) : null;
                        String messageId = "current_message".equalsIgnoreCase(lookupMode)
                                ? WorkflowBlockUtils.renderString(nodeData, "message_id", context, defaultMessageId)
                                : WorkflowBlockUtils.renderString(nodeData, "message_id", context);
                        if (messageId != null && !messageId.isBlank()) {
                            if (context.isDryRun()) {
                                context.addLiveRead("discord_lookup", "Message lookup", "Looked up a live Discord message.", Map.of(
                                        "mode", mode,
                                        "channelId", channel.getId(),
                                        "messageId", messageId
                                ));
                            }
                            message = channel.retrieveMessageById(messageId).complete();
                        }
                    }
                    populateEntityOutputs(outputs, message != null, normalizeMessage(message), message != null ? message.getId() : null, message != null ? message.getContentDisplay() : null);
                }
                default -> context.logError("Unknown discord_lookup mode: " + mode);
            }
            outputs.put("flow_out", true);
            return outputs;
        } catch (Exception e) {
            context.logError("Discord lookup failed", e);
            throw e;
        }
    }

    private static Map<String, Object> executeMessageAction(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "fetch_history");
        GuildMessageChannel channel = resolveGuildMessageChannel(context, WorkflowBlockUtils.renderString(nodeData, "channel_id", context, context.getChannelId()));
        if (channel == null) {
            context.logError("Message action requires a guild message channel");
            return outputs;
        }

        try {
            if ("fetch_history".equals(mode)) {
                int limit = clamp(WorkflowBlockUtils.renderInteger(nodeData, "limit", context, 25), 1, 100);
                String beforeMessageId = WorkflowBlockUtils.renderString(nodeData, "before_message_id", context);
                if (context.isDryRun()) {
                    context.addLiveRead("message_action", "Message history read", "Fetched live Discord message history for dry run.", Map.of(
                            "mode", mode,
                            "channelId", channel.getId(),
                            "limit", limit,
                            "beforeMessageId", beforeMessageId
                    ));
                }
                List<Message> messages = beforeMessageId != null && !beforeMessageId.isBlank()
                        ? channel.getHistoryBefore(beforeMessageId, limit).complete().getRetrievedHistory()
                        : channel.getHistory().retrievePast(limit).complete();
                List<Map<String, Object>> mappedMessages = new ArrayList<>();
                for (Message message : messages) {
                    mappedMessages.add(normalizeMessage(message));
                }
                outputs.put("success", true);
                outputs.put("messages", mappedMessages);
                outputs.put("count", mappedMessages.size());
                outputs.put("flow_out", true);
                return outputs;
            }

            if ("purge".equals(mode)) {
                int purgeAmount = clamp(WorkflowBlockUtils.renderInteger(nodeData, "purge_amount", context, 25), 1, 100);
                int maxAgeDays = clamp(WorkflowBlockUtils.renderInteger(nodeData, "max_age_days", context, 14), 1, 14);
                if (context.isDryRun()) {
                    context.addLiveRead("message_action", "Purge preview read", "Fetched recent messages to preview a purge safely.", Map.of(
                            "mode", mode,
                            "channelId", channel.getId(),
                            "purgeAmount", purgeAmount,
                            "maxAgeDays", maxAgeDays
                    ));
                }
                List<Message> messages = channel.getHistory().retrievePast(purgeAmount).complete();
                long newestAllowedAgeMs = System.currentTimeMillis() - (maxAgeDays * 24L * 60L * 60L * 1000L);
                List<String> eligibleMessageIds = messages.stream()
                        .filter(message -> message.getTimeCreated().toInstant().toEpochMilli() >= newestAllowedAgeMs)
                        .map(Message::getId)
                        .toList();

                if (context.isDryRun()) {
                    context.addSideEffectPreview("message_action", Map.of(
                            "description", "Purge messages",
                            "channelId", channel.getId(),
                            "requested", purgeAmount,
                            "eligible", eligibleMessageIds.size()
                    ));
                } else if (!eligibleMessageIds.isEmpty()) {
                    channel.purgeMessagesById(eligibleMessageIds);
                }

                outputs.put("success", true);
                outputs.put("count", eligibleMessageIds.size());
                outputs.put("flow_out", true);
                return outputs;
            }

            context.logError("Unknown message_action mode: " + mode);
            return outputs;
        } catch (Exception e) {
            context.logError("Message action failed", e);
            throw e;
        }
    }

    private static Map<String, Object> executeMemberAction(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "add_role");
        if (context.getGuild() == null) {
            context.logError("Member action requires a guild context");
            return outputs;
        }

        try {
            String memberId = WorkflowBlockUtils.renderString(nodeData, "member_id", context);
            String reason = WorkflowBlockUtils.renderString(nodeData, "reason", context);
            Member member = resolveMemberActionMember(context, memberId, mode);
            if (member == null && !"ban".equals(mode)) {
                context.logError("Member action could not resolve the target member");
                return outputs;
            }

            switch (mode) {
                case "add_role", "remove_role" -> {
                    String roleId = WorkflowBlockUtils.renderString(nodeData, "role_id", context);
                    Role role = roleId != null ? context.getGuild().getRoleById(roleId) : null;
                    if (role == null) {
                        context.logError("Member action could not resolve the role");
                        return outputs;
                    }
                    if (member == null) {
                        context.logError("Member action could not resolve the member");
                        return outputs;
                    }

                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("memberId", member.getId());
                        preview.put("memberName", member.getEffectiveName());
                        preview.put("roleId", role.getId());
                        preview.put("roleName", role.getName());
                        preview.put("reason", reason);
                        context.addSideEffectPreview("member_action", preview);
                    } else if ("add_role".equals(mode)) {
                        context.getGuild().addRoleToMember(member, role).reason(reason).queue(
                                success -> context.log("Successfully added role " + role.getName() + " to " + member.getEffectiveName()),
                                failure -> context.logError("Failed to add role: " + failure.getMessage(), failure)
                        );
                    } else {
                        context.getGuild().removeRoleFromMember(member, role).reason(reason).queue(
                                success -> context.log("Successfully removed role " + role.getName() + " from " + member.getEffectiveName()),
                                failure -> context.logError("Failed to remove role: " + failure.getMessage(), failure)
                        );
                    }
                    outputs.put("member", normalizeMember(member));
                }
                case "kick" -> {
                    if (member == null) {
                        context.logError("Member action could not resolve the member");
                        return outputs;
                    }
                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("memberId", member.getId());
                        preview.put("memberName", member.getEffectiveName());
                        preview.put("reason", reason);
                        context.addSideEffectPreview("member_action", preview);
                    } else {
                        context.getGuild().kick(member.getUser()).reason(reason).queue(
                                success -> context.log("Successfully kicked member " + member.getEffectiveName()),
                                failure -> context.logError("Failed to kick member: " + failure.getMessage(), failure)
                        );
                    }
                    outputs.put("member", normalizeMember(member));
                }
                case "ban" -> {
                    int deleteDays = clamp(WorkflowBlockUtils.renderInteger(nodeData, "delete_days", context, 0), 0, 7);
                    User user = resolveMemberActionUser(context, memberId, member);
                    if (user == null) {
                        context.logError("Member action could not resolve the user to ban");
                        return outputs;
                    }
                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("memberId", user.getId());
                        preview.put("memberName", user.getName());
                        preview.put("deleteDays", deleteDays);
                        preview.put("reason", reason);
                        context.addSideEffectPreview("member_action", preview);
                    } else {
                        context.getGuild().ban(user, deleteDays, TimeUnit.DAYS)
                                .reason(reason)
                                .queue(
                                        success -> context.log("Successfully banned user " + user.getName()),
                                        failure -> context.logError("Failed to ban user: " + failure.getMessage(), failure)
                                );
                    }
                    outputs.put("member", member != null ? normalizeMember(member) : normalizeUser(user));
                }
                case "timeout" -> {
                    if (member == null) {
                        context.logError("Member action could not resolve the member");
                        return outputs;
                    }
                    int durationMinutes = clamp(WorkflowBlockUtils.renderInteger(nodeData, "duration_minutes", context, 0), 0, 40320);
                    OffsetDateTime timeoutUntil = OffsetDateTime.now().plusMinutes(durationMinutes);
                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("memberId", member.getId());
                        preview.put("memberName", member.getEffectiveName());
                        preview.put("durationMinutes", durationMinutes);
                        preview.put("reason", reason);
                        context.addSideEffectPreview("member_action", preview);
                    } else {
                        member.timeoutUntil(timeoutUntil)
                                .reason(reason)
                                .queue(
                                        success -> context.log("Successfully timed out member " + member.getEffectiveName() + " for " + durationMinutes + " minutes"),
                                        failure -> context.logError("Failed to timeout member: " + failure.getMessage(), failure)
                                );
                    }
                    outputs.put("member", normalizeMember(member));
                }
                default -> {
                    context.logError("Unknown member_action mode: " + mode);
                    return outputs;
                }
            }

            outputs.put("success", true);
            outputs.put("flow_out", true);
            return outputs;
        } catch (Exception e) {
            context.logError("Member action failed", e);
            throw e;
        }
    }

    private static Map<String, Object> executeMessageDelivery(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "current_context");

        try {
            LiquidTemplateEngine engine = LiquidTemplateEngine.getInstance();
            Map<String, Object> templateContext = engine.buildContext(context);
            String message = WorkflowBlockUtils.renderString(nodeData, "message", context, "");
            boolean useEmbed = WorkflowBlockUtils.renderBoolean(nodeData, "use_embed", context, false);
            boolean ephemeral = WorkflowBlockUtils.renderBoolean(nodeData, "ephemeral", context, false);
            MessageEmbed embed = buildMessageDeliveryEmbed(nodeData, context, message, useEmbed);
            List<ActionRow> actionRows = WorkflowComponentBuilder.buildActionRows(nodeData, context, engine, templateContext);

            switch (mode) {
                case "current_context" -> {
                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("message", message);
                        preview.put("ephemeral", ephemeral);
                        if (embed != null) {
                            Map<String, Object> embedPreview = new HashMap<>();
                            embedPreview.put("title", embed.getTitle());
                            embedPreview.put("description", embed.getDescription());
                            preview.put("embed", embedPreview);
                        }
                        preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                        context.addSideEffectPreview("message_delivery", preview);
                    } else if (!sendCurrentContextMessage(context, message, embed, actionRows, ephemeral, outputs)) {
                        return outputs;
                    }
                }
                case "channel" -> {
                    if (context.getGuild() == null) {
                        context.logError("Message delivery requires a guild context for channel mode");
                        return outputs;
                    }
                    String channelId = WorkflowBlockUtils.renderString(nodeData, "channel_id", context);
                    TextChannel channel = channelId != null ? context.getGuild().getTextChannelById(channelId) : null;
                    if (channel == null) {
                        context.logError("Message delivery could not resolve the target channel");
                        return outputs;
                    }

                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("channelId", channel.getId());
                        preview.put("channelName", channel.getName());
                        preview.put("message", message);
                        if (embed != null) {
                            Map<String, Object> embedPreview = new HashMap<>();
                            embedPreview.put("title", embed.getTitle());
                            embedPreview.put("description", embed.getDescription());
                            preview.put("embed", embedPreview);
                        }
                        preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                        context.addSideEffectPreview("message_delivery", preview);
                    } else if (!sendToChannel(channel, context, message, embed, actionRows, outputs)) {
                        return outputs;
                    }
                }
                case "dm" -> {
                    String userId = WorkflowBlockUtils.renderString(nodeData, "user_id", context);
                    User user = resolveUser(context, userId);
                    if (user == null) {
                        context.logError("Message delivery could not resolve the target user");
                        return outputs;
                    }

                    if (context.isDryRun()) {
                        Map<String, Object> preview = new HashMap<>();
                        preview.put("mode", mode);
                        preview.put("userId", user.getId());
                        preview.put("userName", user.getName());
                        preview.put("message", message);
                        if (embed != null) {
                            Map<String, Object> embedPreview = new HashMap<>();
                            embedPreview.put("title", embed.getTitle());
                            embedPreview.put("description", embed.getDescription());
                            preview.put("embed", embedPreview);
                        }
                        preview.put("components", WorkflowComponentBuilder.describeComponents(nodeData));
                        context.addSideEffectPreview("message_delivery", preview);
                    } else if (!sendDirectMessage(user, context, message, embed, actionRows, outputs)) {
                        return outputs;
                    }
                }
                default -> {
                    context.logError("Unknown message_delivery mode: " + mode);
                    return outputs;
                }
            }

            outputs.put("success", true);
            outputs.put("flow_out", true);
            return outputs;
        } catch (Exception e) {
            context.logError("Message delivery failed", e);
            throw e;
        }
    }

    private static Map<String, Object> executeChannelAction(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "create_channel");
        if (context.getGuild() == null) {
            context.logError("Channel action requires a guild context");
            return outputs;
        }

        try {
            switch (mode) {
                case "create_channel" -> {
                    String channelName = WorkflowBlockUtils.renderString(nodeData, "channel_name", context);
                    String channelType = WorkflowBlockUtils.renderString(nodeData, "channel_type", context, "text");
                    String categoryId = WorkflowBlockUtils.renderString(nodeData, "category_id", context);
                    String topic = WorkflowBlockUtils.renderString(nodeData, "topic", context);
                    Category category = categoryId != null ? context.getGuild().getCategoryById(categoryId) : null;

                    if (context.isDryRun()) {
                        context.addSideEffectPreview("channel_action", Map.of(
                                "description", "Create channel",
                                "name", channelName,
                                "channelType", channelType,
                                "categoryId", categoryId
                        ));
                        outputs.put("success", true);
                        outputs.put("channel_id", "dry-run");
                        outputs.put("flow_out", true);
                        return outputs;
                    }

                    GuildChannel created = switch (channelType) {
                        case "voice" -> completeChannel(category != null ? category.createVoiceChannel(channelName) : context.getGuild().createVoiceChannel(channelName));
                        case "stage" -> completeChannel(category != null ? category.createStageChannel(channelName) : context.getGuild().createStageChannel(channelName));
                        default -> {
                            ChannelAction<TextChannel> action = category != null ? category.createTextChannel(channelName) : context.getGuild().createTextChannel(channelName);
                            if (topic != null && !topic.isBlank()) {
                                action = action.setTopic(topic);
                            }
                            yield completeChannel(action);
                        }
                    };

                    outputs.put("success", created != null);
                    outputs.put("channel_id", created != null ? created.getId() : null);
                    outputs.put("channel", normalizeChannel(created));
                }
                case "delete_channel" -> {
                    GuildChannel channel = context.getGuild().getGuildChannelById(WorkflowBlockUtils.renderString(nodeData, "channel_id", context));
                    if (channel == null) {
                        context.logError("Channel to delete was not found");
                        return outputs;
                    }
                    if (context.isDryRun()) {
                        context.addSideEffectPreview("channel_action", Map.of(
                                "description", "Delete channel",
                                "channelId", channel.getId(),
                                "channelName", channel.getName()
                        ));
                    } else {
                        channel.delete().queue();
                    }
                    outputs.put("success", true);
                    outputs.put("channel_id", channel.getId());
                    outputs.put("channel", normalizeChannel(channel));
                }
                case "create_thread" -> {
                    String parentChannelId = WorkflowBlockUtils.renderString(nodeData, "thread_parent_channel_id", context, context.getChannelId());
                    GuildMessageChannel parentChannel = resolveGuildMessageChannel(context, parentChannelId);
                    String threadName = WorkflowBlockUtils.renderString(nodeData, "thread_name", context);
                    int autoArchiveMinutes = clamp(WorkflowBlockUtils.renderInteger(nodeData, "thread_auto_archive_minutes", context, 60), 60, 10080);
                    if (!(parentChannel instanceof TextChannel threadContainer)) {
                        context.logError("Selected channel cannot create threads");
                        return outputs;
                    }

                    if (context.isDryRun()) {
                        context.addSideEffectPreview("channel_action", Map.of(
                                "description", "Create thread",
                                "parentChannelId", parentChannel.getId(),
                                "threadName", threadName,
                                "autoArchiveMinutes", autoArchiveMinutes
                        ));
                        outputs.put("success", true);
                        outputs.put("channel_id", "dry-run-thread");
                    } else {
                        ThreadChannel threadChannel = threadContainer.createThreadChannel(threadName)
                                .setAutoArchiveDuration(threadArchiveDuration(autoArchiveMinutes))
                                .complete();
                        outputs.put("success", true);
                        outputs.put("channel_id", threadChannel.getId());
                        outputs.put("channel", normalizeChannel(threadChannel));
                    }
                }
                case "archive_export" -> {
                    context.addWarning("archive_export is not available yet because workflow file output support is not implemented.");
                    context.logError("archive_export is not available yet");
                    return outputs;
                }
                default -> context.logError("Unknown channel_action mode: " + mode);
            }

            outputs.put("flow_out", true);
            return outputs;
        } catch (Exception e) {
            context.logError("Channel action failed", e);
            throw e;
        }
    }

    private static Map<String, Object> executeVoiceAction(Map<String, Object> nodeData, WorkflowExecutionContext context) {
        Map<String, Object> outputs = new HashMap<>();
        String mode = WorkflowBlockUtils.renderString(nodeData, "mode", context, "move_member");
        if (context.getGuild() == null) {
            context.logError("Voice action requires a guild context");
            return outputs;
        }

        VoiceChannel targetChannel = context.getGuild().getVoiceChannelById(WorkflowBlockUtils.renderString(nodeData, "target_channel_id", context));
        if (targetChannel == null) {
            context.logError("Target voice channel was not found");
            return outputs;
        }

        Set<Member> membersToMove = new LinkedHashSet<>();
        if ("move_member".equals(mode)) {
            String memberId = WorkflowBlockUtils.renderString(nodeData, "member_id", context);
            Member member = memberId != null ? context.getGuild().getMemberById(memberId) : null;
            if (member != null) {
                membersToMove.add(member);
            }
        } else if ("move_members".equals(mode)) {
            String sourceChannelId = WorkflowBlockUtils.renderString(nodeData, "source_channel_id", context);
            if (sourceChannelId != null && !sourceChannelId.isBlank()) {
                VoiceChannel sourceChannel = context.getGuild().getVoiceChannelById(sourceChannelId);
                if (sourceChannel != null) {
                    membersToMove.addAll(sourceChannel.getMembers());
                }
            }
            Object memberIdsObj = nodeData.get("member_ids");
            if (memberIdsObj instanceof List<?> memberIdList) {
                for (Object rawId : memberIdList) {
                    if (rawId == null) {
                        continue;
                    }
                    String trimmed = String.valueOf(rawId).trim();
                    if (!trimmed.isBlank()) {
                        Member member = context.getGuild().getMemberById(trimmed);
                        if (member != null) {
                            membersToMove.add(member);
                        }
                    }
                }
            } else {
                String memberIds = WorkflowBlockUtils.renderString(nodeData, "member_ids", context);
                if (memberIds != null && !memberIds.isBlank()) {
                    for (String rawId : memberIds.split(",")) {
                        String trimmed = rawId.trim();
                        if (trimmed.isBlank()) {
                            continue;
                        }
                        Member member = context.getGuild().getMemberById(trimmed);
                        if (member != null) {
                            membersToMove.add(member);
                        }
                    }
                }
            }
        }

        if (membersToMove.isEmpty()) {
            context.logError("No members were selected for the voice action");
            return outputs;
        }

        if (context.isDryRun()) {
            context.addSideEffectPreview("voice_action", Map.of(
                    "description", "Move voice members",
                    "targetChannelId", targetChannel.getId(),
                    "memberCount", membersToMove.size()
            ));
        } else {
            for (Member member : membersToMove) {
                context.getGuild().moveVoiceMember(member, targetChannel).queue();
            }
        }

        outputs.put("success", true);
        outputs.put("moved_count", membersToMove.size());
        outputs.put("members", membersToMove.stream().map(DiscordActionBlocks::normalizeMember).toList());
        outputs.put("flow_out", true);
        return outputs;
    }

    private static WorkflowBlockDefinition.BlockInput selectInput(String name, String label, String description, WorkflowBlockDefinition.Option... options) {
        return new WorkflowBlockDefinition.BlockInput(name, "string", label, description, true, null, Arrays.asList(options));
    }

    private static WorkflowBlockDefinition.Option option(String label, Object value) {
        return new WorkflowBlockDefinition.Option(label, value);
    }

    private static void populateEntityOutputs(Map<String, Object> outputs, boolean found, Map<String, Object> entity, String entityId, String entityName) {
        outputs.put("found", found);
        outputs.put("entity", entity);
        outputs.put("entity_id", entityId);
        outputs.put("entity_name", entityName);
    }

    private static Member resolveMemberActionMember(WorkflowExecutionContext context, String memberId, String mode) {
        if (context == null || context.getGuild() == null) {
            return null;
        }
        if ((memberId == null || memberId.isBlank()) && ("add_role".equals(mode) || "remove_role".equals(mode))) {
            return context.getMember();
        }
        if (memberId == null || memberId.isBlank()) {
            return null;
        }
        return context.getGuild().getMemberById(memberId);
    }

    private static User resolveMemberActionUser(WorkflowExecutionContext context, String memberId, Member member) {
        if (member != null) {
            return member.getUser();
        }
        return resolveUser(context, memberId);
    }

    private static User resolveUser(WorkflowExecutionContext context, String userId) {
        if (context == null || context.getGuild() == null || userId == null || userId.isBlank()) {
            return null;
        }
        User user = context.getGuild().getJDA().getUserById(userId);
        if (user != null) {
            return user;
        }
        try {
            return context.getGuild().getJDA().retrieveUserById(userId).complete();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static MessageEmbed buildMessageDeliveryEmbed(
            Map<String, Object> nodeData,
            WorkflowExecutionContext context,
            String message,
            boolean useEmbed
    ) {
        if (!useEmbed) {
            return null;
        }

        EmbedBuilder embedBuilder = new EmbedBuilder();
        String title = WorkflowBlockUtils.renderString(nodeData, "embed_title", context);
        if (title != null && !title.isBlank()) {
            embedBuilder.setTitle(title);
        }

        String description = WorkflowBlockUtils.renderString(nodeData, "embed_description", context);
        if (description != null && !description.isBlank()) {
            embedBuilder.setDescription(description);
        } else if (message != null && !message.isBlank()) {
            embedBuilder.setDescription(message);
        }

        String colorValue = WorkflowBlockUtils.renderString(nodeData, "embed_color", context);
        if (colorValue != null && !colorValue.isBlank()) {
            try {
                if (colorValue.startsWith("#")) {
                    embedBuilder.setColor(Color.decode(colorValue));
                } else {
                    embedBuilder.setColor(Integer.parseInt(colorValue.trim()));
                }
            } catch (Exception ignored) {
                context.addWarning("Invalid embed color in message_delivery block");
            }
        }

        String footer = WorkflowBlockUtils.renderString(nodeData, "embed_footer", context);
        if (footer != null && !footer.isBlank()) {
            embedBuilder.setFooter(footer);
        }

        String thumbnailUrl = WorkflowBlockUtils.renderString(nodeData, "embed_thumbnail", context);
        if (isValidImageUrl(thumbnailUrl)) {
            embedBuilder.setThumbnail(thumbnailUrl.trim());
        }

        String imageUrl = WorkflowBlockUtils.renderString(nodeData, "embed_image", context);
        if (isValidImageUrl(imageUrl)) {
            embedBuilder.setImage(imageUrl.trim());
        }

        return embedBuilder.build();
    }

    private static boolean sendCurrentContextMessage(
            WorkflowExecutionContext context,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            boolean ephemeral,
            Map<String, Object> outputs
    ) {
        GenericInteractionCreateEvent event = context.getEvent();
        if (event == null) {
            MessageChannel channel = context.getChannel();
            if (channel == null) {
                context.logError("Message delivery requires a current channel");
                return false;
            }
            if (ephemeral) {
                context.addWarning("Message delivery ignores ephemeral outside interaction workflows.");
            }
            return sendToMessageChannel(channel, context, message, embed, actionRows, outputs);
        }

        if (event instanceof SlashCommandInteractionEvent slashEvent) {
            return sendSlashReply(context, slashEvent, message, embed, actionRows, ephemeral);
        }
        if (event instanceof ButtonInteractionEvent buttonEvent) {
            return sendButtonReply(context, buttonEvent, message, embed, actionRows, ephemeral);
        }
        if (event instanceof ModalInteractionEvent modalEvent) {
            return sendModalReply(context, modalEvent, message, embed, actionRows, ephemeral);
        }

        context.logError("Unsupported interaction type for message_delivery: " + event.getClass().getName());
        return false;
    }

    private static boolean sendToChannel(
            TextChannel channel,
            WorkflowExecutionContext context,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            Map<String, Object> outputs
    ) {
        return sendToMessageChannel(channel, context, message, embed, actionRows, outputs);
    }

    private static boolean sendDirectMessage(
            User user,
            WorkflowExecutionContext context,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            Map<String, Object> outputs
    ) {
        if (!hasMessagePayload(message, embed)) {
            context.logError("Message delivery requires a message or embed");
            return false;
        }

        user.openPrivateChannel().queue(
                channel -> sendToPrivateChannel(channel, context, message, embed, actionRows, outputs),
                failure -> context.logError("Failed to open DM channel: " + failure.getMessage(), failure)
        );
        return true;
    }

    private static boolean sendToMessageChannel(
            MessageChannel channel,
            WorkflowExecutionContext context,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            Map<String, Object> outputs
    ) {
        if (!hasMessagePayload(message, embed)) {
            context.logError("Message delivery requires a message or embed");
            return false;
        }

        net.dv8tion.jda.api.requests.restaction.MessageCreateAction action;
        if (embed != null && message != null && !message.trim().isEmpty()) {
            action = channel.sendMessage(message).setEmbeds(embed);
        } else if (embed != null) {
            action = channel.sendMessageEmbeds(embed);
        } else {
            action = channel.sendMessage(message);
        }

        if (!actionRows.isEmpty()) {
            action.setComponents(actionRows);
        }
        action.queue(sentMessage -> outputs.put("message_id", sentMessage.getId()));
        return true;
    }

    private static void sendToPrivateChannel(
            PrivateChannel channel,
            WorkflowExecutionContext context,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            Map<String, Object> outputs
    ) {
        if (!hasMessagePayload(message, embed)) {
            context.logError("Message delivery requires a message or embed");
            return;
        }

        net.dv8tion.jda.api.requests.restaction.MessageCreateAction action;
        if (embed != null && message != null && !message.trim().isEmpty()) {
            action = channel.sendMessage(message).setEmbeds(embed);
        } else if (embed != null) {
            action = channel.sendMessageEmbeds(embed);
        } else {
            action = channel.sendMessage(message);
        }

        if (!actionRows.isEmpty()) {
            action.setComponents(actionRows);
        }
        action.queue(sentMessage -> outputs.put("message_id", sentMessage.getId()));
    }

    private static boolean sendSlashReply(
            WorkflowExecutionContext context,
            SlashCommandInteractionEvent event,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            boolean ephemeral
    ) {
        if (!hasMessagePayload(message, embed)) {
            context.logError("Message delivery requires a message or embed");
            return false;
        }

        if (context.isDeferredReply() && context.getHook() != null) {
            sendViaInteractionHook(context.getHook(), message, embed, actionRows, context);
        } else if (event.isAcknowledged()) {
            sendViaInteractionHook(context.getHook() != null ? context.getHook() : event.getHook(), message, embed, actionRows, context);
        } else {
            net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction action = embed != null && message != null && !message.trim().isEmpty()
                    ? event.reply(message).setEmbeds(embed)
                    : embed != null ? event.replyEmbeds(embed) : event.reply(message);
            if (!actionRows.isEmpty()) {
                action.setComponents(actionRows);
            }
            action.setEphemeral(ephemeral).queue();
        }
        context.markReplySent();
        return true;
    }

    private static boolean sendButtonReply(
            WorkflowExecutionContext context,
            ButtonInteractionEvent event,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            boolean ephemeral
    ) {
        if (!hasMessagePayload(message, embed)) {
            context.logError("Message delivery requires a message or embed");
            return false;
        }

        if (context.isDeferredReply() && context.getHook() != null) {
            sendViaInteractionHook(context.getHook(), message, embed, actionRows, context);
        } else if (event.isAcknowledged()) {
            sendViaInteractionHook(context.getHook() != null ? context.getHook() : event.getHook(), message, embed, actionRows, context);
        } else {
            net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction action = embed != null && message != null && !message.trim().isEmpty()
                    ? event.reply(message).setEmbeds(embed)
                    : embed != null ? event.replyEmbeds(embed) : event.reply(message);
            if (!actionRows.isEmpty()) {
                action.setComponents(actionRows);
            }
            action.setEphemeral(ephemeral).queue();
        }
        context.markReplySent();
        return true;
    }

    private static boolean sendModalReply(
            WorkflowExecutionContext context,
            ModalInteractionEvent event,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            boolean ephemeral
    ) {
        if (!hasMessagePayload(message, embed)) {
            context.logError("Message delivery requires a message or embed");
            return false;
        }

        if (context.isDeferredReply() && context.getHook() != null) {
            sendViaInteractionHook(context.getHook(), message, embed, actionRows, context);
        } else if (event.isAcknowledged()) {
            sendViaInteractionHook(context.getHook() != null ? context.getHook() : event.getHook(), message, embed, actionRows, context);
        } else {
            net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction action = embed != null && message != null && !message.trim().isEmpty()
                    ? event.reply(message).setEmbeds(embed)
                    : embed != null ? event.replyEmbeds(embed) : event.reply(message);
            if (!actionRows.isEmpty()) {
                action.setComponents(actionRows);
            }
            action.setEphemeral(ephemeral).queue();
        }
        context.markReplySent();
        return true;
    }

    private static void sendViaInteractionHook(
            InteractionHook hook,
            String message,
            MessageEmbed embed,
            List<ActionRow> actionRows,
            WorkflowExecutionContext context
    ) {
        if (hook == null) {
            context.logError("Message delivery could not resolve an interaction hook");
            return;
        }

        net.dv8tion.jda.api.requests.restaction.WebhookMessageCreateAction<Message> action;
        if (embed != null && message != null && !message.trim().isEmpty()) {
            action = hook.sendMessage(message).setEmbeds(embed);
        } else if (embed != null) {
            action = hook.sendMessageEmbeds(embed);
        } else {
            action = hook.sendMessage(message);
        }
        if (!actionRows.isEmpty()) {
            action.setComponents(actionRows);
        }
        action.queue();
    }

    private static boolean hasMessagePayload(String message, MessageEmbed embed) {
        return (message != null && !message.trim().isEmpty()) || embed != null;
    }

    private static boolean isValidImageUrl(String url) {
        if (url == null) {
            return false;
        }
        String trimmed = url.trim();
        return !trimmed.isEmpty() && (
                trimmed.startsWith("http://") ||
                        trimmed.startsWith("https://") ||
                        trimmed.startsWith("attachment://")
        );
    }

    private static GuildChannel completeChannel(ChannelAction<? extends GuildChannel> action) {
        return action != null ? action.complete() : null;
    }

    private static GuildMessageChannel resolveGuildMessageChannel(WorkflowExecutionContext context, String channelId) {
        if (context == null || context.getGuild() == null || channelId == null || channelId.isBlank()) {
            return null;
        }
        GuildChannel guildChannel = context.getGuild().getGuildChannelById(channelId);
        return guildChannel instanceof GuildMessageChannel messageChannel ? messageChannel : null;
    }

    private static ThreadChannel.AutoArchiveDuration threadArchiveDuration(int minutes) {
        if (minutes >= 10080) {
            return ThreadChannel.AutoArchiveDuration.TIME_1_WEEK;
        }
        if (minutes >= 4320) {
            return ThreadChannel.AutoArchiveDuration.TIME_3_DAYS;
        }
        if (minutes >= 1440) {
            return ThreadChannel.AutoArchiveDuration.TIME_24_HOURS;
        }
        return ThreadChannel.AutoArchiveDuration.TIME_1_HOUR;
    }

    private static int clamp(Integer value, int min, int max) {
        int safeValue = value != null ? value : min;
        return Math.max(min, Math.min(max, safeValue));
    }

    private static Map<String, Object> normalizeUser(User user) {
        if (user == null) {
            return null;
        }
        Map<String, Object> map = new HashMap<>();
        map.put("id", user.getId());
        map.put("name", user.getName());
        map.put("mention", user.getAsMention());
        return map;
    }

    private static Map<String, Object> normalizeMember(Member member) {
        if (member == null) {
            return null;
        }
        Map<String, Object> map = normalizeUser(member.getUser());
        map.put("nickname", member.getNickname());
        map.put("effective_name", member.getEffectiveName());
        map.put("roles", member.getRoles().stream().map(DiscordActionBlocks::normalizeRole).toList());
        return map;
    }

    private static Map<String, Object> normalizeRole(Role role) {
        if (role == null) {
            return null;
        }
        Map<String, Object> map = new HashMap<>();
        map.put("id", role.getId());
        map.put("name", role.getName());
        map.put("mention", role.getAsMention());
        map.put("color", role.getColorRaw());
        return map;
    }

    private static Map<String, Object> normalizeChannel(Channel channel) {
        if (channel == null) {
            return null;
        }
        Map<String, Object> map = new HashMap<>();
        map.put("id", channel.getId());
        map.put("name", channel.getName());
        map.put("type", channel.getType().name());
        if (channel instanceof GuildChannel guildChannel) {
            map.put("mention", guildChannel.getAsMention());
        }
        return map;
    }

    private static Map<String, Object> normalizeMessage(Message message) {
        if (message == null) {
            return null;
        }
        Map<String, Object> map = new HashMap<>();
        map.put("id", message.getId());
        map.put("content", message.getContentDisplay());
        map.put("jump_url", message.getJumpUrl());
        map.put("author", normalizeUser(message.getAuthor()));
        map.put("channel", normalizeChannel(message.getChannel()));
        map.put("created_at", message.getTimeCreated().toInstant().toEpochMilli());
        map.put("attachments", message.getAttachments().stream().map(attachment -> Map.of(
                "id", attachment.getId(),
                "name", attachment.getFileName(),
                "url", attachment.getUrl()
        )).toList());
        return map;
    }
}
