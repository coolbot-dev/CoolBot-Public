package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.messages.MessageTemplate;

import java.util.UUID;

/**
 * Ticket category config: first-class DB entity stored in collection "ticket_categories".
 * Each category has its own slug, manager role, messages, and panel config.
 */
public class TicketCategory extends DBObject {
    private String guildId;
    private String name;
    private String slug;
    private String discordCategoryId;
    private String managerRoleId;
    private String transcriptChannelId;

    private String openMessage;
    private String firstResponseMessage;
    private String creationMessage;

    private MessageTemplate openMessageTemplate;
    private MessageTemplate firstResponseTemplate;
    private MessageTemplate panelMessageTemplate;

    private String buttonLabel;
    private String buttonEmoji;
    private String creationMessageChannelId;
    private String creationMessageId;
    private int ticketCounter;
    private boolean appendHandlerToName = true;

    public TicketCategory() {
        super(UUID.randomUUID().toString().replaceAll("-", ""));
    }

    public TicketCategory(String guildId, String name, String slug) {
        super(UUID.randomUUID().toString().replaceAll("-", ""));
        this.guildId = guildId;
        this.name = name;
        this.slug = slug != null ? slug : "ticket";
        this.ticketCounter = 0;
    }

    public MessageTemplate resolveOpenMessageTemplate() {
        if (openMessageTemplate != null && !openMessageTemplate.isEmpty()) {
            return openMessageTemplate;
        }
        if (openMessage != null && !openMessage.isBlank()) {
            return MessageTemplate.fromContent(openMessage);
        }
        return null;
    }

    public MessageTemplate resolveFirstResponseTemplate() {
        if (firstResponseTemplate != null && !firstResponseTemplate.isEmpty()) {
            return firstResponseTemplate;
        }
        if (firstResponseMessage != null && !firstResponseMessage.isBlank()) {
            return MessageTemplate.fromContent(firstResponseMessage);
        }
        return null;
    }

    public MessageTemplate resolvePanelMessageTemplate() {
        if (panelMessageTemplate != null && !panelMessageTemplate.isEmpty()) {
            return panelMessageTemplate;
        }
        if (creationMessage != null && !creationMessage.isBlank()) {
            return MessageTemplate.fromContent(creationMessage);
        }
        return null;
    }

    public String getGuildId() {
        return guildId;
    }

    public void setGuildId(String guildId) {
        this.guildId = guildId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getDiscordCategoryId() {
        return discordCategoryId;
    }

    public void setDiscordCategoryId(String discordCategoryId) {
        this.discordCategoryId = discordCategoryId;
    }

    public String getManagerRoleId() {
        return managerRoleId;
    }

    public void setManagerRoleId(String managerRoleId) {
        this.managerRoleId = managerRoleId;
    }

    public String getTranscriptChannelId() {
        return transcriptChannelId;
    }

    public void setTranscriptChannelId(String transcriptChannelId) {
        this.transcriptChannelId = transcriptChannelId;
    }

    public String getOpenMessage() {
        return openMessage;
    }

    public void setOpenMessage(String openMessage) {
        this.openMessage = openMessage;
    }

    public String getFirstResponseMessage() {
        return firstResponseMessage;
    }

    public void setFirstResponseMessage(String firstResponseMessage) {
        this.firstResponseMessage = firstResponseMessage;
    }

    public String getCreationMessage() {
        return creationMessage;
    }

    public void setCreationMessage(String creationMessage) {
        this.creationMessage = creationMessage;
    }

    public MessageTemplate getOpenMessageTemplate() {
        return openMessageTemplate;
    }

    public void setOpenMessageTemplate(MessageTemplate openMessageTemplate) {
        this.openMessageTemplate = openMessageTemplate;
    }

    public MessageTemplate getFirstResponseTemplate() {
        return firstResponseTemplate;
    }

    public void setFirstResponseTemplate(MessageTemplate firstResponseTemplate) {
        this.firstResponseTemplate = firstResponseTemplate;
    }

    public MessageTemplate getPanelMessageTemplate() {
        return panelMessageTemplate;
    }

    public void setPanelMessageTemplate(MessageTemplate panelMessageTemplate) {
        this.panelMessageTemplate = panelMessageTemplate;
    }

    public String getButtonLabel() {
        return buttonLabel;
    }

    public void setButtonLabel(String buttonLabel) {
        this.buttonLabel = buttonLabel;
    }

    public String getButtonEmoji() {
        return buttonEmoji;
    }

    public void setButtonEmoji(String buttonEmoji) {
        this.buttonEmoji = buttonEmoji;
    }

    public String getCreationMessageChannelId() {
        return creationMessageChannelId;
    }

    public void setCreationMessageChannelId(String creationMessageChannelId) {
        this.creationMessageChannelId = creationMessageChannelId;
    }

    public String getCreationMessageId() {
        return creationMessageId;
    }

    public void setCreationMessageId(String creationMessageId) {
        this.creationMessageId = creationMessageId;
    }

    public int getTicketCounter() {
        return ticketCounter;
    }

    public void setTicketCounter(int ticketCounter) {
        this.ticketCounter = ticketCounter;
    }

    public boolean isAppendHandlerToName() {
        return appendHandlerToName;
    }

    public void setAppendHandlerToName(boolean appendHandlerToName) {
        this.appendHandlerToName = appendHandlerToName;
    }
}
