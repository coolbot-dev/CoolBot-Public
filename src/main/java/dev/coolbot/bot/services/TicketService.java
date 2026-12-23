package dev.coolbot.bot.services;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.api.realtime.RealtimeEvents;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.dbutils.TicketCategoryUtils;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Ticket;
import dev.coolbot.bot.db.objects.TicketCategory;
import dev.coolbot.bot.db.objects.UserStorage;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.messages.MessageTemplate;
import dev.coolbot.bot.messages.MessageTemplateRenderer;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.services.lifecycle.LifecycleService;
import dev.coolbot.bot.utils.FeatureRoleUtil;
import dev.coolbot.bot.utils.FileUtils;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.utils.FileUpload;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Facade for ticket creation, closing, and handler updates.
 * Used by the create-ticket button, slash commands, workflows, and AI entrypoints.
 */
public class TicketService {

    private static final int DISCORD_CHANNEL_NAME_MAX_LENGTH = 100;
    private static final String DEFAULT_OPEN_MESSAGE = "Thank you for your ticket, please describe your request below.";
    private static final String DEFAULT_FIRST_RESPONSE_MESSAGE = "Thank you for your ticket, {{staff.mention}} will be with you soon.";
    private static final String DEFAULT_CREATION_MESSAGE = "Click the button below to create a ticket.";
    private static final String DEFAULT_BUTTON_LABEL = "Create ticket";
    private static final String DEFAULT_BUTTON_EMOJI = "\uD83D\uDCE9";
    private static final String APPLICATION_APPROVE_BUTTON_PREFIX = "lifecycle_application_approve";
    private static final String APPLICATION_REJECT_BUTTON_PREFIX = "lifecycle_application_reject";
    private static final LifecycleService lifecycleService = new LifecycleService();

    public static class TicketCreateRequest {
        private String requesterUserId;
        private String requesterDisplayName;
        private String subject;
        private String openMessageOverride;
        private MessageTemplate openMessageTemplateOverride;
        private List<String> additionalUserIds = new ArrayList<>();
        private String autoAssignHandlerUserId;
        private boolean renameWithHandler;
        private String transcriptChannelOverride;

        public String getRequesterUserId() { return requesterUserId; }
        public TicketCreateRequest setRequesterUserId(String requesterUserId) { this.requesterUserId = requesterUserId; return this; }

        public String getRequesterDisplayName() { return requesterDisplayName; }
        public TicketCreateRequest setRequesterDisplayName(String requesterDisplayName) { this.requesterDisplayName = requesterDisplayName; return this; }

        public String getSubject() { return subject; }
        public TicketCreateRequest setSubject(String subject) { this.subject = subject; return this; }

        public String getOpenMessageOverride() { return openMessageOverride; }
        public TicketCreateRequest setOpenMessageOverride(String openMessageOverride) { this.openMessageOverride = openMessageOverride; return this; }

        public MessageTemplate getOpenMessageTemplateOverride() { return openMessageTemplateOverride; }
        public TicketCreateRequest setOpenMessageTemplateOverride(MessageTemplate openMessageTemplateOverride) { this.openMessageTemplateOverride = openMessageTemplateOverride; return this; }

        public List<String> getAdditionalUserIds() { return additionalUserIds; }
        public TicketCreateRequest setAdditionalUserIds(List<String> additionalUserIds) {
            this.additionalUserIds = additionalUserIds != null ? new ArrayList<>(additionalUserIds) : new ArrayList<>();
            return this;
        }

        public String getAutoAssignHandlerUserId() { return autoAssignHandlerUserId; }
        public TicketCreateRequest setAutoAssignHandlerUserId(String autoAssignHandlerUserId) { this.autoAssignHandlerUserId = autoAssignHandlerUserId; return this; }

        public boolean isRenameWithHandler() { return renameWithHandler; }
        public TicketCreateRequest setRenameWithHandler(boolean renameWithHandler) { this.renameWithHandler = renameWithHandler; return this; }

        public String getTranscriptChannelOverride() { return transcriptChannelOverride; }
        public TicketCreateRequest setTranscriptChannelOverride(String transcriptChannelOverride) { this.transcriptChannelOverride = transcriptChannelOverride; return this; }
    }

    public static class TicketCreationPreview {
        private String categoryId;
        private int ticketNumber;
        private String channelName;
        private String requesterUserId;
        private String requesterDisplayName;
        private String openMessage;
        private List<String> additionalUserIds = new ArrayList<>();
        private String autoAssignHandlerUserId;
        private String transcriptChannelId;

        public String getCategoryId() { return categoryId; }
        public void setCategoryId(String categoryId) { this.categoryId = categoryId; }

        public int getTicketNumber() { return ticketNumber; }
        public void setTicketNumber(int ticketNumber) { this.ticketNumber = ticketNumber; }

        public String getChannelName() { return channelName; }
        public void setChannelName(String channelName) { this.channelName = channelName; }

        public String getRequesterUserId() { return requesterUserId; }
        public void setRequesterUserId(String requesterUserId) { this.requesterUserId = requesterUserId; }

        public String getRequesterDisplayName() { return requesterDisplayName; }
        public void setRequesterDisplayName(String requesterDisplayName) { this.requesterDisplayName = requesterDisplayName; }

        public String getOpenMessage() { return openMessage; }
        public void setOpenMessage(String openMessage) { this.openMessage = openMessage; }

        public List<String> getAdditionalUserIds() { return additionalUserIds; }
        public void setAdditionalUserIds(List<String> additionalUserIds) { this.additionalUserIds = additionalUserIds != null ? additionalUserIds : new ArrayList<>(); }

        public String getAutoAssignHandlerUserId() { return autoAssignHandlerUserId; }
        public void setAutoAssignHandlerUserId(String autoAssignHandlerUserId) { this.autoAssignHandlerUserId = autoAssignHandlerUserId; }

        public String getTranscriptChannelId() { return transcriptChannelId; }
        public void setTranscriptChannelId(String transcriptChannelId) { this.transcriptChannelId = transcriptChannelId; }
    }

    public static class CreatedTicketResult {
        public final Ticket ticket;
        public final TextChannel channel;

        public CreatedTicketResult(Ticket ticket, TextChannel channel) {
            this.ticket = ticket;
            this.channel = channel;
        }
    }

    public static class PanelSyncResult {
        public final String mode;
        public final TextChannel channel;
        public final String messageId;

        public PanelSyncResult(String mode, TextChannel channel, String messageId) {
            this.mode = mode;
            this.channel = channel;
            this.messageId = messageId;
        }
    }

    public static String sanitizeChannelNameSegment(String input, int maxLen) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String s = input.toLowerCase().trim()
                .replaceAll("[^a-z0-9_\\s-]", "")
                .replaceAll("\\s+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
        if (s.length() > maxLen) {
            s = s.substring(0, maxLen).replaceAll("-+$", "");
        }
        return s.isEmpty() ? "" : s;
    }

    public static String buildTicketChannelName(String slug, int number, String handlerSegment) {
        String base = sanitizeChannelNameSegment(slug, 30) + "-" + number;
        if (handlerSegment == null || handlerSegment.isBlank()) {
            return truncateChannelName(base, DISCORD_CHANNEL_NAME_MAX_LENGTH);
        }
        String handler = sanitizeChannelNameSegment(handlerSegment, 40);
        if (handler.isEmpty()) {
            return truncateChannelName(base, DISCORD_CHANNEL_NAME_MAX_LENGTH);
        }
        return truncateChannelName(base + "-" + handler, DISCORD_CHANNEL_NAME_MAX_LENGTH);
    }

    private static String truncateChannelName(String name, int max) {
        if (name == null || name.length() <= max) {
            return name;
        }
        return name.substring(0, max).replaceAll("-+$", "");
    }

    public static String replacePlaceholders(String template, String requesterId, String requesterName) {
        if (template == null || template.isBlank()) {
            return template;
        }
        String out = template;
        if (requesterName != null) {
            out = out.replace("{{requester.name}}", requesterName);
        }
        if (requesterId != null) {
            out = out.replace("{{requester.id}}", requesterId);
            out = out.replace("{{requester.mention}}", "<@" + requesterId + ">");
        }
        return out;
    }

    private static GuildFeature getTicketsFeature(Guild guild) {
        if (guild == null) {
            return null;
        }
        GuildConfig guildConfig = GuildsUtils.findGuildByID(guild.getId());
        return guildConfig != null ? guildConfig.getFeature(GuildFeatureType.TICKETS) : null;
    }

    public static boolean isTicketsFeatureEnabled(Guild guild) {
        GuildFeature feature = getTicketsFeature(guild);
        return feature != null && feature.isEnabled();
    }

    private static void requireTicketsFeatureEnabled(Guild guild) {
        if (!isTicketsFeatureEnabled(guild)) {
            throw new IllegalArgumentException("Tickets are disabled for this guild");
        }
    }

    public static String resolveGlobalManagerRoleId(Guild guild) {
        GuildFeature feature = getTicketsFeature(guild);
        if (feature == null || feature.getOption("manager_role") == null) {
            return null;
        }
        String roleId = feature.getOption("manager_role").getValue();
        return FeatureRoleUtil.isConfiguredRoleId(roleId) ? roleId : null;
    }

    public static String resolveGlobalTranscriptChannelId(Guild guild) {
        GuildFeature feature = getTicketsFeature(guild);
        if (feature == null || feature.getOption("transcript_channel") == null) {
            return null;
        }
        String channelId = feature.getOption("transcript_channel").getValue();
        return channelId != null && !channelId.isBlank() ? channelId : null;
    }

    public static String resolveManagerRoleId(Guild guild, TicketCategory category) {
        if (category != null && FeatureRoleUtil.isConfiguredRoleId(category.getManagerRoleId())) {
            return category.getManagerRoleId();
        }
        return resolveGlobalManagerRoleId(guild);
    }

    public static String resolveTranscriptChannelId(Guild guild, TicketCategory category, String overrideTranscriptChannelId) {
        if (overrideTranscriptChannelId != null && !overrideTranscriptChannelId.isBlank()) {
            return overrideTranscriptChannelId;
        }
        if (category != null && category.getTranscriptChannelId() != null && !category.getTranscriptChannelId().isBlank()) {
            return category.getTranscriptChannelId();
        }
        return resolveGlobalTranscriptChannelId(guild);
    }

    public static String resolveTranscriptChannelId(Ticket ticket, Guild guild) {
        if (ticket != null && ticket.getTranscriptChannelId() != null && !ticket.getTranscriptChannelId().isBlank()) {
            return ticket.getTranscriptChannelId();
        }
        TicketCategory category = null;
        if (ticket != null && ticket.getCategoryId() != null && !ticket.getCategoryId().isBlank()) {
            category = TicketCategoryUtils.findById(ticket.getCategoryId()).orElse(null);
        }
        return resolveTranscriptChannelId(guild, category, null);
    }

    public static void validateCategoryConfiguration(Guild guild, TicketCategory category) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild is required");
        }
        if (category == null) {
            throw new IllegalArgumentException("Ticket category is required");
        }
        String discordCategoryId = category.getDiscordCategoryId();
        if (discordCategoryId == null || discordCategoryId.isBlank()) {
            throw new IllegalArgumentException("Ticket category is misconfigured: no Discord category set");
        }
        if (guild.getCategoryById(discordCategoryId) == null) {
            throw new IllegalArgumentException("Ticket category is misconfigured: Discord category not found");
        }
        String managerRoleId = resolveManagerRoleId(guild, category);
        if (managerRoleId == null || managerRoleId.isBlank()) {
            throw new IllegalArgumentException("Ticket category is misconfigured: no manager role configured on the category or tickets feature");
        }
        if (guild.getRoleById(managerRoleId) == null) {
            throw new IllegalArgumentException("Ticket category is misconfigured: manager role not found");
        }
    }

    public static MessageTemplate resolveFirstResponseTemplate(Ticket ticket, Role staffRole) {
        MessageTemplate template = null;
        if (ticket.getCategoryId() != null && !ticket.getCategoryId().isBlank()) {
            Optional<TicketCategory> cat = TicketCategoryUtils.findById(ticket.getCategoryId());
            if (cat.isPresent()) {
                template = cat.get().resolveFirstResponseTemplate();
            }
        }
        if (template == null || template.isEmpty()) {
            template = MessageTemplate.fromContent(DEFAULT_FIRST_RESPONSE_MESSAGE);
        }
        return replacePlaceholders(template, Map.of(
                "{{staff.mention}}", staffRole != null ? staffRole.getAsMention() : "A staff member"
        ));
    }

    public static String resolveFirstResponseMessage(Ticket ticket, Role staffRole) {
        return previewMessageText(resolveFirstResponseTemplate(ticket, staffRole), DEFAULT_FIRST_RESPONSE_MESSAGE);
    }

    public static TicketCreationPreview previewForCategory(Guild guild, TicketCategory category, TicketCreateRequest request) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild is required");
        }
        if (category == null) {
            throw new IllegalArgumentException("Ticket category is required");
        }
        if (request == null || request.getRequesterUserId() == null || request.getRequesterUserId().isBlank()) {
            throw new IllegalArgumentException("Requester user ID is required");
        }

        requireTicketsFeatureEnabled(guild);
        validateCategoryConfiguration(guild, category);

        TicketCreationPreview preview = new TicketCreationPreview();
        preview.setCategoryId(category.getSnowflakeID());
        preview.setRequesterUserId(request.getRequesterUserId());
        preview.setRequesterDisplayName(resolveRequesterDisplayName(guild, request));
        preview.setTicketNumber(category.getTicketCounter() + 1);
        preview.setOpenMessage(previewMessageText(resolveOpenMessageTemplate(category, request.getRequesterUserId(), preview.getRequesterDisplayName(), request), DEFAULT_OPEN_MESSAGE));
        preview.setAdditionalUserIds(request.getAdditionalUserIds());
        preview.setAutoAssignHandlerUserId(request.getAutoAssignHandlerUserId());
        preview.setTranscriptChannelId(resolveTranscriptChannelId(guild, category, request.getTranscriptChannelOverride()));
        preview.setChannelName(buildTicketChannelName(category.getSlug() != null ? category.getSlug() : "ticket", preview.getTicketNumber(),
                resolveHandlerSegment(guild, request, request.isRenameWithHandler())));
        return preview;
    }

    public static CreatedTicketResult createForCategory(Guild guild, TicketCategory category, TicketCreateRequest request) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild is required");
        }
        if (category == null) {
            throw new IllegalArgumentException("Ticket category is required");
        }
        if (request == null || request.getRequesterUserId() == null || request.getRequesterUserId().isBlank()) {
            throw new IllegalArgumentException("Requester user ID is required");
        }

        requireTicketsFeatureEnabled(guild);
        validateCategoryConfiguration(guild, category);
        Category discordCategory = guild.getCategoryById(category.getDiscordCategoryId());
        TicketCreationPreview preview = previewForCategory(guild, category, request);
        TicketCategoryUtils.getAndIncrementTicketCounter(category);
        TextChannel channel = discordCategory.createTextChannel(preview.getChannelName()).complete();
        CreatedTicketResult result = createInChannel(guild, category, channel, request, preview.getRequesterDisplayName());

        UserStorage requesterStorage = UsersUtils.getConfig(request.getRequesterUserId()).getStorage();
        requesterStorage.addStartedTicket(guild.getId(), category.getSnowflakeID()).updateSelf();
        publishTicketUpdated(result.ticket, "created", request.getRequesterUserId(), false);
        return result;
    }

    /**
     * Existing entry point kept for buttons/legacy callers.
     */
    public static CreatedTicketResult createInChannel(Guild guild, TicketCategory category, TextChannel channel, String initiatorId, String initiatorName) {
        TicketCreateRequest request = new TicketCreateRequest()
                .setRequesterUserId(initiatorId)
                .setRequesterDisplayName(initiatorName);
        return createInChannel(guild, category, channel, request, initiatorName);
    }

    private static CreatedTicketResult createInChannel(
            Guild guild,
            TicketCategory category,
            TextChannel channel,
            TicketCreateRequest request,
            String resolvedRequesterName
    ) {
        int number = category.getTicketCounter();
        String requesterId = request.getRequesterUserId();
        String requesterName = resolvedRequesterName != null ? resolvedRequesterName : resolveRequesterDisplayName(guild, request);
        MessageTemplate openMessageTemplate = resolveOpenMessageTemplate(category, requesterId, requesterName, request);

        Ticket ticket = new Ticket(channel.getId(), number, category.getSnowflakeID(), requesterId, requesterName);
        ticket.setGuildId(guild.getId());
        ticket.setSubject(request.getSubject());
        String resolvedTranscriptChannelId = resolveTranscriptChannelId(guild, category, request.getTranscriptChannelOverride());
        if (resolvedTranscriptChannelId != null && !resolvedTranscriptChannelId.isBlank()) {
            ticket.setTranscriptChannelId(resolvedTranscriptChannelId);
        }
        ticket.touchActivity(requesterId, Ticket.TicketActivitySide.USER);
        ticket.updateSelf();

        queueMessageTemplate(channel, openMessageTemplate, buildLifecycleApplicationActionRows(guild, ticket));
        channel.getManager().sync().queue();
        grantTicketUserPermissions(channel, requesterId);

        for (String additionalUserId : request.getAdditionalUserIds()) {
            if (additionalUserId == null || additionalUserId.isBlank() || additionalUserId.equals(requesterId)) {
                continue;
            }
            Member additionalMember = guild.getMemberById(additionalUserId);
            if (additionalMember != null) {
                grantTicketUserPermissions(channel, additionalUserId);
                ticket.addUser(additionalUserId, additionalMember.getEffectiveName());
            }
        }

        if (request.getAutoAssignHandlerUserId() != null && !request.getAutoAssignHandlerUserId().isBlank()) {
            Member handler = guild.getMemberById(request.getAutoAssignHandlerUserId());
            if (handler != null) {
                setHandler(ticket, channel, handler, category, request.isRenameWithHandler());
            }
        }

        ticket.updateSelf();
        lifecycleService.handleLifecycleTicketCreated(guild, ticket);
        return new CreatedTicketResult(ticket, channel);
    }

    private static void grantTicketUserPermissions(TextChannel channel, String userId) {
        channel.getManager().putMemberPermissionOverride(
                Long.parseLong(userId),
                List.of(
                        Permission.MESSAGE_SEND,
                        Permission.MESSAGE_HISTORY,
                        Permission.MESSAGE_ADD_REACTION,
                        Permission.MESSAGE_ATTACH_FILES,
                        Permission.MESSAGE_EMBED_LINKS,
                        Permission.VIEW_CHANNEL
                ),
                List.of()
        ).queue();
    }

    private static String resolveRequesterDisplayName(Guild guild, TicketCreateRequest request) {
        if (request.getRequesterDisplayName() != null && !request.getRequesterDisplayName().isBlank()) {
            return request.getRequesterDisplayName();
        }
        Member requester = guild.getMemberById(request.getRequesterUserId());
        if (requester != null) {
            return requester.getEffectiveName();
        }
        return request.getRequesterUserId();
    }

    public static MessageTemplate resolveOpenMessageTemplate(TicketCategory category, String requesterId, String requesterName, TicketCreateRequest request) {
        MessageTemplate template = request != null ? request.getOpenMessageTemplateOverride() : null;
        if ((template == null || template.isEmpty()) && request != null && request.getOpenMessageOverride() != null && !request.getOpenMessageOverride().isBlank()) {
            template = MessageTemplate.fromContent(request.getOpenMessageOverride());
        }
        if ((template == null || template.isEmpty()) && category != null) {
            template = category.resolveOpenMessageTemplate();
        }
        if (template == null || template.isEmpty()) {
            template = MessageTemplate.fromContent(DEFAULT_OPEN_MESSAGE);
        }
        return replacePlaceholders(template, Map.of(
                "{{requester.name}}", requesterName != null ? requesterName : "",
                "{{requester.id}}", requesterId != null ? requesterId : "",
                "{{requester.mention}}", requesterId != null ? "<@" + requesterId + ">" : ""
        ));
    }

    private static MessageTemplate replacePlaceholders(MessageTemplate template, Map<String, String> replacements) {
        if (template == null) {
            return null;
        }
        MessageTemplate copy = new MessageTemplate().setContent(replaceTemplateValue(template.getContent(), replacements));
        if (template.getEmbed() != null) {
            MessageTemplate.EmbedData embed = new MessageTemplate.EmbedData()
                    .setTitle(replaceTemplateValue(template.getEmbed().getTitle(), replacements))
                    .setDescription(replaceTemplateValue(template.getEmbed().getDescription(), replacements))
                    .setUrl(replaceTemplateValue(template.getEmbed().getUrl(), replacements))
                    .setColor(template.getEmbed().getColor())
                    .setTimestamp(template.getEmbed().isTimestamp())
                    .setThumbnailUrl(replaceTemplateValue(template.getEmbed().getThumbnailUrl(), replacements))
                    .setImageUrl(replaceTemplateValue(template.getEmbed().getImageUrl(), replacements));
            if (template.getEmbed().getAuthor() != null) {
                embed.setAuthor(new MessageTemplate.AuthorData()
                        .setName(replaceTemplateValue(template.getEmbed().getAuthor().getName(), replacements))
                        .setUrl(replaceTemplateValue(template.getEmbed().getAuthor().getUrl(), replacements))
                        .setIconUrl(replaceTemplateValue(template.getEmbed().getAuthor().getIconUrl(), replacements)));
            }
            if (template.getEmbed().getFooter() != null) {
                embed.setFooter(new MessageTemplate.FooterData()
                        .setText(replaceTemplateValue(template.getEmbed().getFooter().getText(), replacements))
                        .setIconUrl(replaceTemplateValue(template.getEmbed().getFooter().getIconUrl(), replacements)));
            }
            List<MessageTemplate.EmbedField> fields = new ArrayList<>();
            for (MessageTemplate.EmbedField field : template.getEmbed().getFields() != null ? template.getEmbed().getFields() : List.<MessageTemplate.EmbedField>of()) {
                fields.add(new MessageTemplate.EmbedField()
                        .setName(replaceTemplateValue(field.getName(), replacements))
                        .setValue(replaceTemplateValue(field.getValue(), replacements))
                        .setInline(field.isInline()));
            }
            embed.setFields(fields);
            if (!embed.isEmpty()) {
                copy.setEmbed(embed);
            }
        }
        List<MessageTemplate.LinkButton> buttons = new ArrayList<>();
        for (MessageTemplate.LinkButton linkButton : template.getLinkButtons() != null ? template.getLinkButtons() : List.<MessageTemplate.LinkButton>of()) {
            buttons.add(new MessageTemplate.LinkButton()
                    .setLabel(replaceTemplateValue(linkButton.getLabel(), replacements))
                    .setUrl(replaceTemplateValue(linkButton.getUrl(), replacements))
                    .setEmoji(linkButton.getEmoji()));
        }
        copy.setLinkButtons(buttons);
        return copy;
    }

    private static String replaceTemplateValue(String value, Map<String, String> replacements) {
        if (value == null || value.isBlank() || replacements == null || replacements.isEmpty()) {
            return value;
        }
        String out = value;
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            out = out.replace(entry.getKey(), entry.getValue() != null ? entry.getValue() : "");
        }
        return out;
    }

    private static String previewMessageText(MessageTemplate template, String fallback) {
        if (template == null || template.isEmpty()) {
            return fallback;
        }
        if (template.getContent() != null && !template.getContent().isBlank()) {
            return template.getContent();
        }
        if (template.getEmbed() != null) {
            if (template.getEmbed().getDescription() != null && !template.getEmbed().getDescription().isBlank()) {
                return template.getEmbed().getDescription();
            }
            if (template.getEmbed().getTitle() != null && !template.getEmbed().getTitle().isBlank()) {
                return template.getEmbed().getTitle();
            }
        }
        return fallback;
    }

    public static Message sendMessageTemplate(TextChannel channel, MessageTemplate template, List<ActionRow> extraRows) {
        MessageTemplate safeTemplate = template != null && !template.isEmpty() ? template : MessageTemplate.fromContent(DEFAULT_OPEN_MESSAGE);
        net.dv8tion.jda.api.entities.MessageEmbed embed = MessageTemplateRenderer.buildEmbed(safeTemplate);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(safeTemplate, extraRows);
        String content = safeTemplate.getContent();

        if (embed != null && content != null && !content.isBlank()) {
            var action = channel.sendMessage(content).setEmbeds(embed);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            return action.complete();
        }
        if (embed != null) {
            var action = channel.sendMessageEmbeds(embed);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            return action.complete();
        }
        var action = channel.sendMessage(content != null && !content.isBlank() ? content : DEFAULT_OPEN_MESSAGE);
        if (!rows.isEmpty()) {
            action.setComponents(rows);
        }
        return action.complete();
    }

    public static void queueMessageTemplate(TextChannel channel, MessageTemplate template, List<ActionRow> extraRows) {
        MessageTemplate safeTemplate = template != null && !template.isEmpty() ? template : MessageTemplate.fromContent(DEFAULT_OPEN_MESSAGE);
        net.dv8tion.jda.api.entities.MessageEmbed embed = MessageTemplateRenderer.buildEmbed(safeTemplate);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(safeTemplate, extraRows);
        String content = safeTemplate.getContent();

        if (embed != null && content != null && !content.isBlank()) {
            var action = channel.sendMessage(content).setEmbeds(embed);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.queue();
            return;
        }
        if (embed != null) {
            var action = channel.sendMessageEmbeds(embed);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.queue();
            return;
        }
        var action = channel.sendMessage(content != null && !content.isBlank() ? content : DEFAULT_OPEN_MESSAGE);
        if (!rows.isEmpty()) {
            action.setComponents(rows);
        }
        action.queue();
    }

    public static void editMessageTemplate(Message message, MessageTemplate template, List<ActionRow> extraRows) {
        MessageTemplate safeTemplate = template != null && !template.isEmpty() ? template : MessageTemplate.fromContent(DEFAULT_CREATION_MESSAGE);
        net.dv8tion.jda.api.entities.MessageEmbed embed = MessageTemplateRenderer.buildEmbed(safeTemplate);
        List<ActionRow> rows = MessageTemplateRenderer.mergeActionRows(safeTemplate, extraRows);
        String content = safeTemplate.getContent();

        if (embed != null && content != null && !content.isBlank()) {
            var action = message.editMessage(content).setEmbeds(embed);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.complete();
            return;
        }
        if (embed != null) {
            var action = message.editMessageEmbeds(embed);
            if (!rows.isEmpty()) {
                action.setComponents(rows);
            }
            action.complete();
            return;
        }
        var action = message.editMessage(content != null && !content.isBlank() ? content : DEFAULT_CREATION_MESSAGE);
        if (!rows.isEmpty()) {
            action.setComponents(rows);
        }
        action.complete();
    }
    private static String resolveHandlerSegment(Guild guild, TicketCreateRequest request, boolean renameWithHandler) {
        if (!renameWithHandler || request.getAutoAssignHandlerUserId() == null || request.getAutoAssignHandlerUserId().isBlank()) {
            return null;
        }
        Member handler = guild.getMemberById(request.getAutoAssignHandlerUserId());
        if (handler == null) {
            return null;
        }
        return handler.getNickname() != null && !handler.getNickname().isBlank()
                ? handler.getNickname()
                : handler.getUser().getName();
    }

    public static boolean hasAnyTicketManagerRole(Member member, Guild guild) {
        if (member == null || guild == null) {
            return false;
        }
        Set<String> managerRoleIds = new java.util.LinkedHashSet<>();
        String globalRoleId = resolveGlobalManagerRoleId(guild);
        if (FeatureRoleUtil.isConfiguredRoleId(globalRoleId)) {
            managerRoleIds.add(globalRoleId);
        }
        managerRoleIds.addAll(TicketCategoryUtils.findManagerRoleIdsByGuildId(guild.getId()));
        return FeatureRoleUtil.memberHasAnyRole(member, guild, managerRoleIds);
    }

    public static boolean canViewTickets(Member member, Guild guild) {
        return isTicketsFeatureEnabled(guild)
                && member != null
                && (member.hasPermission(Permission.MANAGE_SERVER) || hasAnyTicketManagerRole(member, guild));
    }

    public static boolean canManageTicket(Member member, Ticket ticket, Guild guild) {
        if (!isTicketsFeatureEnabled(guild)) {
            return false;
        }
        if (member == null || ticket == null || guild == null) {
            return false;
        }
        if (member.hasPermission(Permission.MANAGE_SERVER)) {
            return true;
        }
        Role managerRole = resolveManagerRole(ticket, guild);
        return managerRole != null && member.getRoles().contains(managerRole);
    }

    public static void publishTicketUpdated(Ticket ticket, String action, String updatedBy, boolean includeMessages) {
        publishTicketUpdated(ticket, action, updatedBy, includeMessages, null);
    }

    public static void publishTicketUpdated(Ticket ticket, String action, String updatedBy, boolean includeMessages, Ticket beforeTicket) {
        if (ticket == null || ticket.getGuildId() == null || ticket.getGuildId().isBlank()) {
            return;
        }
        RealtimeEvents.publishTicketUpdated(
                ticket.getGuildId(),
                ticket.getSnowflakeID(),
                action,
                updatedBy != null ? updatedBy : "",
                beforeTicket != null ? toTicketMap(beforeTicket, includeMessages) : null,
                toTicketMap(ticket, includeMessages)
        );
    }

    private static void clearStartedTicket(Ticket ticket, String guildId) {
        String initiatorId = ticket.getInitatiorID();
        if (initiatorId == null || initiatorId.isBlank() || guildId == null || guildId.isBlank()) {
            return;
        }
        UserStorage storage = UsersUtils.getConfig(initiatorId).getStorage();
        if (ticket.getCategoryId() != null && !ticket.getCategoryId().isBlank()) {
            storage.removeStartedTicket(guildId, ticket.getCategoryId()).updateSelf();
        }
    }

    public static Ticket markClosed(
            Ticket ticket,
            String guildId,
            String reason,
            String actorUserId,
            Ticket.TicketActivitySide side,
            boolean recordActivity
    ) {
        Ticket beforeTicket = cloneTicket(ticket);
        ticket.setStatus(Ticket.TicketStatus.CLOSED);
        if (ticket.getClosedAt() == null) {
            ticket.setClosedAt(System.currentTimeMillis());
        }
        if (reason != null && !reason.isBlank()) {
            ticket.setCloseReason(reason);
        }
        if (recordActivity && side != null) {
            ticket.touchActivity(actorUserId, side);
        }
        clearStartedTicket(ticket, guildId != null ? guildId : ticket.getGuildId());
        ticket.updateSelf();
        publishTicketUpdated(ticket, "closed", actorUserId, false, beforeTicket);
        return ticket;
    }

    public static void markClosedWhenChannelDeleted(Ticket ticket) {
        boolean shouldRecordActivity = ticket.getStatus() != Ticket.TicketStatus.CLOSED;
        markClosed(ticket, ticket.getGuildId(), ticket.getCloseReason(), null, Ticket.TicketActivitySide.SYSTEM, shouldRecordActivity);
    }

    public static void close(
            Ticket ticket,
            Guild guild,
            String transcriptChannelId,
            String reason,
            EmbedBuilder dmEmbed,
            String actorUserId,
            Ticket.TicketActivitySide side
    ) {
        markClosed(ticket, guild != null ? guild.getId() : ticket.getGuildId(), reason, actorUserId, side, true);
        String fileName = String.format("ticket-%s.json", ticket.getNumber());
        FileUtils.writeToJson(fileName, "tickets", ticket);
        File ticketFile = new File(Bot.config.getDirectory() + Bot.fileSep + "tickets" + Bot.fileSep + fileName);
        TextChannel transcriptChannel = transcriptChannelId != null && !transcriptChannelId.isBlank()
                ? guild.getTextChannelById(transcriptChannelId) : null;
        if (transcriptChannel != null) {
            transcriptChannel.sendFiles(FileUpload.fromData(ticketFile))
                    .setContent(String.format("Ticket %s closed\nReason: %s", ticket.getNumber(), reason != null ? reason : "No reason provided")).queue();
        }
        TextChannel ticketChannel = guild.getTextChannelById(ticket.getSnowflakeID());
        if (ticketChannel != null) {
            ticketChannel.getManager().putMemberPermissionOverride(Long.parseLong(ticket.getInitatiorID()),
                    List.of(), List.of(Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY,
                            Permission.MESSAGE_ADD_REACTION, Permission.MESSAGE_ATTACH_FILES,
                            Permission.MESSAGE_EMBED_LINKS, Permission.VIEW_CHANNEL)).queue();
            ticketChannel.delete().queueAfter(10, TimeUnit.SECONDS);
        }
        if (dmEmbed != null) {
            ticket.getUsers().keySet().forEach(id -> {
                if (!id.equals(Bot.jda.getSelfUser().getId())) {
                    Bot.jda.openPrivateChannelById(id).queue(pc ->
                            pc.sendFiles(FileUpload.fromData(ticketFile)).setEmbeds(dmEmbed.build()).queue());
                }
            });
        }
    }

    public static void close(Ticket ticket, Guild guild, String transcriptChannelId, String reason, EmbedBuilder dmEmbed) {
        close(ticket, guild, transcriptChannelId, reason, dmEmbed, null, Ticket.TicketActivitySide.SYSTEM);
    }

    public static Role resolveManagerRole(Ticket ticket, Guild guild) {
        TicketCategory category = null;
        if (ticket != null) {
            String categoryId = ticket.getCategoryId();
            if (categoryId != null && !categoryId.isBlank()) {
                category = TicketCategoryUtils.findById(categoryId).orElse(null);
            }
        }
        String roleId = resolveManagerRoleId(guild, category);
        return FeatureRoleUtil.isConfiguredRoleId(roleId) ? guild.getRoleById(roleId) : null;
    }

    public static TicketCategory requireCategory(Ticket ticket) {
        if (ticket == null || ticket.getCategoryId() == null || ticket.getCategoryId().isBlank()) {
            throw new IllegalArgumentException("Ticket is missing a ticket category");
        }
        return TicketCategoryUtils.findById(ticket.getCategoryId())
                .orElseThrow(() -> new IllegalArgumentException("Ticket category no longer exists"));
    }

    public static void setHandler(Ticket ticket, TextChannel channel, Member handler, TicketCategory category) {
        boolean rename = category != null && category.isAppendHandlerToName();
        setHandler(ticket, channel, handler, category, rename);
    }

    public static void setHandler(Ticket ticket, TextChannel channel, Member handler, TicketCategory category, boolean renameWithHandler) {
        Ticket beforeTicket = cloneTicket(ticket);
        ticket.setHandlerID(handler.getId());
        ticket.addStaff(handler.getId(), handler.getEffectiveName());
        ticket.touchActivity(handler.getId(), Ticket.TicketActivitySide.STAFF);
        ticket.updateSelf();
        if (renameWithHandler && category != null) {
            String handlerSegment = handler.getNickname() != null && !handler.getNickname().isBlank()
                    ? handler.getNickname() : handler.getUser().getName();
            String slug = category.getSlug() != null ? category.getSlug() : "ticket";
            String newName = buildTicketChannelName(slug, ticket.getNumber(), handlerSegment);
            channel.getManager().setName(newName).queue();
        }
        publishTicketUpdated(ticket, "assigned", handler.getId(), false, beforeTicket);
    }

    private static Ticket cloneTicket(Ticket ticket) {
        if (ticket == null) {
            return null;
        }
        return GsonUtils.getGson().fromJson(GsonUtils.toJson(ticket), Ticket.class);
    }

    public static PanelSyncResult syncCategoryPanel(Guild guild, TicketCategory category, TextChannel targetChannel) {
        if (guild == null) {
            throw new IllegalArgumentException("Guild is required");
        }
        if (category == null) {
            throw new IllegalArgumentException("Ticket category is required");
        }
        if (targetChannel == null) {
            throw new IllegalArgumentException("Target channel is required");
        }

        requireTicketsFeatureEnabled(guild);
        validateCategoryConfiguration(guild, category);

        Message previousMessage = null;
        TextChannel previousChannel = null;
        if (category.getCreationMessageChannelId() != null && !category.getCreationMessageChannelId().isBlank()
                && category.getCreationMessageId() != null && !category.getCreationMessageId().isBlank()) {
            previousChannel = guild.getTextChannelById(category.getCreationMessageChannelId());
            if (previousChannel != null) {
                try {
                    previousMessage = previousChannel.retrieveMessageById(category.getCreationMessageId()).complete();
                } catch (Exception ignored) {
                    previousMessage = null;
                }
            }
        }

        MessageTemplate panelTemplate = category.resolvePanelMessageTemplate();
        if (panelTemplate == null || panelTemplate.isEmpty()) {
            panelTemplate = MessageTemplate.fromContent(DEFAULT_CREATION_MESSAGE);
        }
        Button button = buildCreationButton(guild.getId(), category);
        List<ActionRow> extraRows = List.of(ActionRow.of(button));

        if (previousMessage != null && previousChannel != null && previousChannel.getId().equals(targetChannel.getId())) {
            editMessageTemplate(previousMessage, panelTemplate, extraRows);
            category.setCreationMessageChannelId(targetChannel.getId());
            category.setCreationMessageId(previousMessage.getId());
            TicketCategoryUtils.save(category);
            return new PanelSyncResult("updated", targetChannel, previousMessage.getId());
        }

        if (previousMessage != null) {
            try {
                previousMessage.delete().complete();
            } catch (Exception ignored) {
                // Best-effort cleanup when panels are moved.
            }
        }

        Message created = sendMessageTemplate(targetChannel, panelTemplate, extraRows);
        category.setCreationMessageChannelId(targetChannel.getId());
        category.setCreationMessageId(created.getId());
        TicketCategoryUtils.save(category);
        return new PanelSyncResult(previousMessage != null ? "replaced" : "created", targetChannel, created.getId());
    }

    public static Button buildCreationButton(String guildId, TicketCategory category) {
        String buttonCustomId = buildCreationButtonCustomId(guildId, category.getSnowflakeID());
        String buttonLabel = category.getButtonLabel() != null && !category.getButtonLabel().isBlank()
                ? category.getButtonLabel()
                : DEFAULT_BUTTON_LABEL;
        Button button = Button.of(ButtonStyle.PRIMARY, buttonCustomId, buttonLabel);
        String emojiRaw = category.getButtonEmoji() != null && !category.getButtonEmoji().isBlank()
                ? category.getButtonEmoji()
                : DEFAULT_BUTTON_EMOJI;
        try {
            return button.withEmoji(Emoji.fromUnicode(emojiRaw));
        } catch (Exception ignored) {
            return button.withEmoji(Emoji.fromUnicode(DEFAULT_BUTTON_EMOJI));
        }
    }

    public static String buildCreationButtonCustomId(String guildId, String categoryId) {
        return "tickets_create_button:" + guildId + ":" + categoryId;
    }

    public static String buildLifecycleApplicationApproveButtonId(String ticketId) {
        return APPLICATION_APPROVE_BUTTON_PREFIX + ":" + ticketId;
    }

    public static String buildLifecycleApplicationRejectButtonId(String ticketId) {
        return APPLICATION_REJECT_BUTTON_PREFIX + ":" + ticketId;
    }

    public static Map<String, Object> toTicketMap(Ticket ticket) {
        return toTicketMap(ticket, false);
    }

    public static Map<String, Object> toTicketMap(Ticket ticket, boolean includeMessages) {
        Map<String, Object> mapped = new HashMap<>();
        mapped.put("snowflakeID", ticket.getSnowflakeID());
        mapped.put("number", ticket.getNumber());
        mapped.put("guildId", ticket.getGuildId());
        mapped.put("categoryId", ticket.getCategoryId());
        mapped.put("initatiorID", ticket.getInitatiorID());
        mapped.put("users", ticket.getUsers());
        mapped.put("handlerID", ticket.getHandlerID());
        mapped.put("staff", ticket.getStaff());
        mapped.put("subject", ticket.getSubject());
        mapped.put("status", ticket.getStatus() != null ? ticket.getStatus().name() : null);
        mapped.put("closeReason", ticket.getCloseReason());
        mapped.put("closedAt", ticket.getClosedAt());
        mapped.put("lastActivityAt", ticket.getLastActivityAt());
        mapped.put("lastActivityUserId", ticket.getLastActivityUserId());
        mapped.put("lastActivitySide", ticket.getLastActivitySide() != null ? ticket.getLastActivitySide().name() : null);

        Optional<TicketCategory> categoryOpt = ticket.getCategoryId() != null && !ticket.getCategoryId().isBlank()
                ? TicketCategoryUtils.findById(ticket.getCategoryId())
                : Optional.empty();
        mapped.put("categoryName", categoryOpt.map(TicketCategory::getName).orElse(null));
        mapped.put("categorySlug", categoryOpt.map(TicketCategory::getSlug).orElse(null));
        mapped.put("initiatorName", ticket.getUsers() != null && ticket.getInitatiorID() != null ? ticket.getUsers().get(ticket.getInitatiorID()) : null);
        mapped.put("handlerName", ticket.getStaff() != null && ticket.getHandlerID() != null ? ticket.getStaff().get(ticket.getHandlerID()) : null);
        if (ticket.getGuildId() != null && ticket.getInitatiorID() != null) {
            net.dv8tion.jda.api.entities.Guild guild = Bot.jda.getGuildById(ticket.getGuildId());
            if (guild != null && lifecycleService.getConfig(guild).isApplicationCategory(ticket.getCategoryId())) {
                mapped.put("lifecycleKind", "application");
            }
            lifecycleService.findLifecycle(ticket.getGuildId(), ticket.getInitatiorID()).ifPresent(lifecycle -> {
                mapped.put("lifecycleUserId", lifecycle.getUserId());
                mapped.put("lifecycleStage", lifecycle.getStage().getApiValue());
            });
        }

        if (includeMessages) {
            List<Map<String, Object>> messageList = new ArrayList<>();
            for (Ticket.TicketMessage message : ticket.getMessages() != null ? ticket.getMessages() : List.<Ticket.TicketMessage>of()) {
                Map<String, Object> messageMap = new HashMap<>();
                messageMap.put("messageID", message.getMessageID());
                messageMap.put("authorID", message.getAuthorID());
                messageMap.put("timestamp", message.getTimestamp());
                messageMap.put("authorProfileURL", message.getAuthorProfileURL());
                messageMap.put("content", message.getContent());
                messageMap.put("attachments", message.getAttachments() != null ? message.getAttachments() : List.of());
                messageList.add(messageMap);
            }
            mapped.put("messages", messageList);
        }

        return mapped;
    }

    private static List<ActionRow> buildLifecycleApplicationActionRows(Guild guild, Ticket ticket) {
        if (!lifecycleService.isApplicationTicket(guild, ticket)) {
            return List.of();
        }
        return List.of(ActionRow.of(
                Button.success(buildLifecycleApplicationApproveButtonId(ticket.getSnowflakeID()), "Approve"),
                Button.danger(buildLifecycleApplicationRejectButtonId(ticket.getSnowflakeID()), "Reject")
        ));
    }
}







