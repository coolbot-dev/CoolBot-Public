package dev.coolbot.bot.db.objects;

import dev.coolbot.bot.api.v1.dataobject.APIMember;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.utils.Log;
import org.bson.Document;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.components.mediagallery.MediaGallery;
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.section.Section;
import net.dv8tion.jda.api.components.thumbnail.Thumbnail;
import net.dv8tion.jda.api.components.buttons.Button;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.components.selections.EntitySelectMenu;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public class CustomComponentsV2 extends DBObject {
    private String guildID;
    private String channelID;
    private String messageID;
    private String ownerID;
    private APIMember owner;
    
    // Title for display in the list
    private String title;
    
    // Container (layout components) - ComponentsV2 messages can only have one container
    private ContainerData container;
    
    // Action rows (interactive components: buttons, entity selects) - max 5 rows
    private List<ActionRowData> actionRows;
    
    // Component order: allows interleaving container children with action rows
    // Format: array of { type: "layout" | "actionRow", index: number }
    private List<ComponentOrderItem> componentOrder;
    
    // State
    private boolean draft;
    private long createdAt;
    private long lastUpdated;

    public CustomComponentsV2(String guildID, String ownerID, APIMember owner) {
        super(UUID.randomUUID().toString().substring(0, 16).replaceAll("-", ""));
        this.guildID = guildID;
        this.ownerID = ownerID;
        this.owner = owner;
        this.container = new ContainerData();
        this.actionRows = new ArrayList<>();
        this.draft = true;
        this.createdAt = System.currentTimeMillis();
        this.lastUpdated = System.currentTimeMillis();
    }

    /**
     * Converts this CustomComponentsV2 to a JDA Container for ComponentsV2 messages.
     * Includes both layout components and action rows (ActionRow is a ContainerChildComponent).
     * @return Container ready to be sent to Discord
     */
    public Container asComponentsV2() {
        return asComponentsV2(null);
    }
    
    public Container asComponentsV2(net.dv8tion.jda.api.entities.Guild guild) {
        List<ContainerChildComponent> children = new ArrayList<>();
        
        // Build layout components list
        List<ContainerChildComponent> layoutComponents = new ArrayList<>();
        if (container != null && container.children != null) {
            for (ContainerChildData childData : container.children) {
                ContainerChildComponent child = convertChildToComponent(childData, guild);
                if (child != null) {
                    layoutComponents.add(child);
                }
            }
        }
        
        // Build action rows list
        List<ContainerChildComponent> actionRowComponents = new ArrayList<>();
        // Discord constraint: 1 select menu OR up to 5 buttons per action row
        if (actionRows != null) {
            for (ActionRowData rowData : actionRows) {
                List<Button> buttons = new ArrayList<>();
                List<EntitySelectMenu> selects = new ArrayList<>();
                
                // Add buttons
                if (rowData.buttons != null) {
                    for (ButtonActionData buttonData : rowData.buttons) {
                        Button button = convertButtonToComponent(buttonData);
                        if (button != null) {
                            buttons.add(button);
                        }
                    }
                }
                
                // Add entity selects or string selects (for role selects with allowed roles)
                List<StringSelectMenu> stringSelects = new ArrayList<>();
                if (rowData.entitySelects != null) {
                    for (EntitySelectActionData selectData : rowData.entitySelects) {
                        // For role selects with allowed roles, use StringSelectMenu instead
                        if ("role".equals(selectData.getEntityType().toLowerCase()) 
                            && selectData.getAllowedRoles() != null 
                            && !selectData.getAllowedRoles().isEmpty()
                            && guild != null) {
                            StringSelectMenu stringSelect = convertRoleSelectToStringSelect(selectData, guild);
                            if (stringSelect != null) {
                                stringSelects.add(stringSelect);
                            }
                        } else {
                            EntitySelectMenu select = convertEntitySelectToComponent(selectData);
                            if (select != null) {
                                selects.add(select);
                            }
                        }
                    }
                }
                
                // Discord constraint: 1 select menu OR up to 5 buttons per action row
                // If there's a select, create one action row per select (only 1 select per row)
                if (!selects.isEmpty()) {
                    for (EntitySelectMenu select : selects) {
                        actionRowComponents.add(ActionRow.of(select));
                    }
                }
                if (!stringSelects.isEmpty()) {
                    for (StringSelectMenu select : stringSelects) {
                        actionRowComponents.add(ActionRow.of(select));
                    }
                }
                // If there are buttons (and no selects), create action rows with up to 5 buttons each
                if (!selects.isEmpty() || !stringSelects.isEmpty()) {
                    // Selects already handled above, skip buttons
                } else if (!buttons.isEmpty()) {
                    for (int i = 0; i < buttons.size(); i += 5) {
                        int endIndex = Math.min(i + 5, buttons.size());
                        actionRowComponents.add(ActionRow.of(buttons.subList(i, endIndex)));
                    }
                }
            }
        }
        
        // Use componentOrder if available, otherwise default to all layouts first, then all action rows
        if (componentOrder != null && !componentOrder.isEmpty()) {
            for (ComponentOrderItem orderItem : componentOrder) {
                if ("layout".equals(orderItem.getType()) && orderItem.getIndex() < layoutComponents.size()) {
                    children.add(layoutComponents.get(orderItem.getIndex()));
                } else if ("actionRow".equals(orderItem.getType()) && orderItem.getIndex() < actionRowComponents.size()) {
                    children.add(actionRowComponents.get(orderItem.getIndex()));
                }
            }
            // Add any remaining items that weren't in the order
            for (int i = 0; i < layoutComponents.size(); i++) {
                boolean inOrder = false;
                for (ComponentOrderItem orderItem : componentOrder) {
                    if ("layout".equals(orderItem.getType()) && orderItem.getIndex() == i) {
                        inOrder = true;
                        break;
                    }
                }
                if (!inOrder) {
                    children.add(layoutComponents.get(i));
                }
            }
            for (int i = 0; i < actionRowComponents.size(); i++) {
                boolean inOrder = false;
                for (ComponentOrderItem orderItem : componentOrder) {
                    if ("actionRow".equals(orderItem.getType()) && orderItem.getIndex() == i) {
                        inOrder = true;
                        break;
                    }
                }
                if (!inOrder) {
                    children.add(actionRowComponents.get(i));
                }
            }
        } else {
            // Default order: all layouts first, then all action rows
            children.addAll(layoutComponents);
            children.addAll(actionRowComponents);
        }
        
        return Container.of(children);
    }
    
    /**
     * Converts action rows to JDA ActionRow components (for backwards compatibility).
     * @return List of ActionRow components ready to be sent to Discord
     * @deprecated Action rows are now included in asComponentsV2()
     */
    @Deprecated
    public List<ActionRow> asActionRows() {
        List<ActionRow> actionRowsList = new ArrayList<>();
        
        if (actionRows != null) {
            for (ActionRowData rowData : actionRows) {
                List<Button> buttons = new ArrayList<>();
                List<EntitySelectMenu> selects = new ArrayList<>();
                
                // Add buttons
                if (rowData.buttons != null) {
                    for (ButtonActionData buttonData : rowData.buttons) {
                        Button button = convertButtonToComponent(buttonData);
                        if (button != null) {
                            buttons.add(button);
                        }
                    }
                }
                
                // Add entity selects
                if (rowData.entitySelects != null) {
                    for (EntitySelectActionData selectData : rowData.entitySelects) {
                        EntitySelectMenu select = convertEntitySelectToComponent(selectData);
                        if (select != null) {
                            selects.add(select);
                        }
                    }
                }
                
                // Discord constraint: 1 select menu OR up to 5 buttons per action row
                // If there's a select, create one action row per select (only 1 select per row)
                if (!selects.isEmpty()) {
                    for (EntitySelectMenu select : selects) {
                        actionRowsList.add(ActionRow.of(select));
                    }
                }
                // If there are buttons (and no selects), create action rows with up to 5 buttons each
                else if (!buttons.isEmpty()) {
                    for (int i = 0; i < buttons.size(); i += 5) {
                        int endIndex = Math.min(i + 5, buttons.size());
                        actionRowsList.add(ActionRow.of(buttons.subList(i, endIndex)));
                    }
                }
            }
        }
        
        return actionRowsList;
    }
    
    private Button convertButtonToComponent(ButtonActionData buttonData) {
        if (buttonData.customId == null || buttonData.customId.isEmpty()) {
            return null;
        }
        
        ButtonStyle style = ButtonStyle.PRIMARY;
        if (buttonData.style != null) {
            switch (buttonData.style.toLowerCase()) {
                case "primary":
                    style = ButtonStyle.PRIMARY;
                    break;
                case "secondary":
                    style = ButtonStyle.SECONDARY;
                    break;
                case "success":
                    style = ButtonStyle.SUCCESS;
                    break;
                case "danger":
                    style = ButtonStyle.DANGER;
                    break;
                case "link":
                    style = ButtonStyle.LINK;
                    break;
            }
        }
        
        Button button = Button.of(style, buttonData.customId, buttonData.label != null ? buttonData.label : "");
        
        if (buttonData.emoji != null && !buttonData.emoji.isEmpty()) {
            try {
                button = button.withEmoji(Emoji.fromUnicode(buttonData.emoji));
            } catch (Exception e) {
                // Try as custom emoji if unicode fails
                try {
                    button = button.withEmoji(Emoji.fromFormatted(buttonData.emoji));
                } catch (Exception e2) {
                    // Ignore emoji if parsing fails
                }
            }
        }
        
        if (buttonData.disabled) {
            button = button.asDisabled();
        }
        
        return button;
    }
    
    private EntitySelectMenu convertEntitySelectToComponent(EntitySelectActionData selectData) {
        if (selectData.customId == null || selectData.customId.isEmpty()) {
            return null;
        }
        
        EntitySelectMenu.SelectTarget targetType;
        switch (selectData.entityType.toLowerCase()) {
            case "user":
                targetType = EntitySelectMenu.SelectTarget.USER;
                break;
            case "role":
                targetType = EntitySelectMenu.SelectTarget.ROLE;
                break;
            default:
                targetType = EntitySelectMenu.SelectTarget.USER;
        }
        
        EntitySelectMenu.Builder builder = EntitySelectMenu.create(selectData.customId, targetType);

        
        if (selectData.placeholder != null && !selectData.placeholder.isEmpty()) {
            builder.setPlaceholder(selectData.placeholder);
        }
        
        if (selectData.minValues != null) {
            builder.setMinValues(selectData.minValues);
        }
        
        if (selectData.maxValues != null) {
            builder.setMaxValues(selectData.maxValues);
        }
        
        if (selectData.disabled) {
            builder.setDisabled(true);
        }
        
        return builder.build();
    }
    
    private StringSelectMenu convertRoleSelectToStringSelect(EntitySelectActionData selectData, Guild guild) {
        if (selectData.customId == null || selectData.customId.isEmpty()) {
            return null;
        }
        
        if (selectData.getAllowedRoles() == null || selectData.getAllowedRoles().isEmpty()) {
            return null;
        }
        
        // Limit to 25 roles (Discord's max for string select)
        List<String> allowedRoleIds = selectData.getAllowedRoles().subList(0, Math.min(25, selectData.getAllowedRoles().size()));
        
        StringSelectMenu.Builder builder = StringSelectMenu.create(selectData.customId);
        
        if (selectData.placeholder != null && !selectData.placeholder.isEmpty()) {
            builder.setPlaceholder(selectData.placeholder);
        }
        
        if (selectData.minValues != null) {
            builder.setMinValues(selectData.minValues);
        }
        
        if (selectData.maxValues != null) {
            builder.setMaxValues(selectData.maxValues);
        }
        
        if (selectData.disabled) {
            builder.setDisabled(true);
        }
        
        // Add role options (role name as label, role ID as value)
        for (String roleId : allowedRoleIds) {
            Role role = guild.getRoleById(roleId);
            if (role != null) {
                builder.addOptions(SelectOption.of(role.getName(), roleId));
            }
        }
        
        return builder.build();
    }

    private ContainerChildComponent convertChildToComponent(ContainerChildData childData, Guild guild) {
        if (childData == null) return null;
        
        switch (childData.type) {
            case "kb_article":
                String kbSlug = childData.slug != null ? childData.slug.trim() : null;
                if (kbSlug != null && !kbSlug.isEmpty() && guild != null) {
                    Document article = GuildKbArticleUtils.findByIdOrSlug(guild.getId(), kbSlug);
                    String artTitle = article != null ? article.getString("title") : null;
                    String linkText = artTitle != null && !artTitle.isEmpty() ? artTitle : ("KB: " + kbSlug);
                    String url = dev.coolbot.bot.utils.DashboardUrls.kbArticle(guild.getId(), kbSlug);
                    return TextDisplay.of("[**" + linkText + "**](" + url + ")");
                }
                if (kbSlug != null && !kbSlug.isEmpty()) {
                    return TextDisplay.of("KB article: `" + kbSlug + "` (link in server)");
                }
                break;
            case "text_display":
                if (childData.text != null && !childData.text.isEmpty()) {
                    return TextDisplay.of(childData.text);
                }
                break;
            case "section":
                // Section requires an accessory (Thumbnail or Button). If no thumbnail, use TextDisplay directly.
                if (childData.text != null && !childData.text.isEmpty()) {
                    TextDisplay textDisplay = TextDisplay.of(childData.text);
                    if (childData.thumbnailUrl != null && !childData.thumbnailUrl.isEmpty()) {
                        Thumbnail thumbnail = Thumbnail.fromUrl(childData.thumbnailUrl);
                        return Section.of(thumbnail, Arrays.asList(textDisplay));
                    } else {
                        // No thumbnail, just return TextDisplay directly (it's a ContainerChildComponent)
                        return textDisplay;
                    }
                } else if (childData.thumbnailUrl != null && !childData.thumbnailUrl.isEmpty()) {
                    // Section with only thumbnail - create empty TextDisplay to satisfy Section requirements
                    Thumbnail thumbnail = Thumbnail.fromUrl(childData.thumbnailUrl);
                    return Section.of(thumbnail, Arrays.asList(TextDisplay.of("")));
                }
                break;
            case "thumbnail":
                // Thumbnail is not a ContainerChildComponent by itself, it's used in Section
                // For standalone thumbnails, we'll create a Section with just the thumbnail and empty text
                if (childData.thumbnailUrl != null && !childData.thumbnailUrl.isEmpty()) {
                    Thumbnail thumbnail = Thumbnail.fromUrl(childData.thumbnailUrl);
                    return Section.of(thumbnail, Arrays.asList(TextDisplay.of("")));
                }
                break;
            case "media_gallery":
                if (childData.mediaItems != null && !childData.mediaItems.isEmpty()) {
                    List<MediaGalleryItem> items = new ArrayList<>();
                    for (MediaItemData itemData : childData.mediaItems) {
                        if (itemData.url != null && !itemData.url.isEmpty()) {
                            MediaGalleryItem item = MediaGalleryItem.fromUrl(itemData.url);
                            if (itemData.alt != null && !itemData.alt.isEmpty()) {
                                item = item.withDescription(itemData.alt);
                            }
                            items.add(item);
                        }
                    }
                    if (!items.isEmpty()) {
                        return MediaGallery.of(items);
                    }
                }
                break;
            case "file":
                // FileDisplay requires FileUpload, not URLs, so we skip file support for now
                // Users can use MediaGallery for images instead
                Log.debug("CustomComponentsV2: File component not supported (requires FileUpload, not URL)");
                break;
            case "separator":
                Separator.Spacing spacing = Separator.Spacing.SMALL;
                if (childData.separatorSpacing != null) {
                    switch (childData.separatorSpacing.toLowerCase()) {
                        case "small":
                            spacing = Separator.Spacing.SMALL;
                            break;
                        case "medium":
                            spacing = Separator.Spacing.SMALL; // MEDIUM doesn't exist, use SMALL
                            break;
                        case "large":
                            spacing = Separator.Spacing.LARGE;
                            break;
                    }
                }
                return Separator.createDivider(spacing);
            default:
                break;
        }
        return null;
    }


    /**
     * Checks if this ComponentsV2 message has any content (is not empty).
     * ComponentsV2 messages cannot have message content, only container children.
     * @return true if the message has at least one container child, false otherwise
     */
    public boolean isEmpty() {
        return container == null || container.children == null || container.children.isEmpty() ||
            container.children.stream().noneMatch(child -> child != null && !isChildEmpty(child));
    }
    
    private boolean isChildEmpty(ContainerChildData child) {
        if (child == null) return true;
        switch (child.type) {
            case "text_display":
                return child.text == null || child.text.isEmpty();
            case "section":
                return (child.text == null || child.text.isEmpty()) && 
                       (child.thumbnailUrl == null || child.thumbnailUrl.isEmpty());
            case "thumbnail":
                return child.thumbnailUrl == null || child.thumbnailUrl.isEmpty();
            case "media_gallery":
                return child.mediaItems == null || child.mediaItems.isEmpty() ||
                    child.mediaItems.stream().noneMatch(item -> item != null && item.url != null && !item.url.isEmpty());
            case "file":
                return child.fileUrl == null || child.fileUrl.isEmpty();
            case "separator":
                return false; // Separators are never empty
            case "kb_article":
                return child.slug == null || child.slug.isEmpty();
            default:
                return true;
        }
    }

    // Getters and Setters
    public String getGuildID() { return guildID; }
    public CustomComponentsV2 setGuildID(String guildID) { this.guildID = guildID; return this; }
    public String getChannelID() { return channelID; }
    public CustomComponentsV2 setChannelID(String channelID) { this.channelID = channelID; return this; }
    public String getMessageID() { return messageID; }
    public CustomComponentsV2 setMessageID(String messageID) { this.messageID = messageID; return this; }
    public String getOwnerID() { return ownerID; }
    public CustomComponentsV2 setOwnerID(String ownerID) { this.ownerID = ownerID; return this; }
    public APIMember getOwner() { return owner; }
    public CustomComponentsV2 setOwner(APIMember owner) { this.owner = owner; return this; }
    public String getTitle() { return title; }
    public CustomComponentsV2 setTitle(String title) { this.title = title; return this; }
    public ContainerData getContainer() { return container; }
    public CustomComponentsV2 setContainer(ContainerData container) { this.container = container; return this; }
    public List<ActionRowData> getActionRows() { return actionRows; }
    public CustomComponentsV2 setActionRows(List<ActionRowData> actionRows) { this.actionRows = actionRows; return this; }
    public List<ComponentOrderItem> getComponentOrder() { return componentOrder; }
    public CustomComponentsV2 setComponentOrder(List<ComponentOrderItem> componentOrder) { this.componentOrder = componentOrder; return this; }
    public boolean isDraft() { return draft; }
    public CustomComponentsV2 setDraft(boolean draft) { this.draft = draft; return this; }
    public long getCreatedAt() { return createdAt; }
    public CustomComponentsV2 setCreatedAt(long createdAt) { this.createdAt = createdAt; return this; }
    public long getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(long lastUpdated) { 
        this.lastUpdated = lastUpdated;
    }

    // Nested data classes for serialization

    public static class ComponentOrderItem {
        private String type; // "layout" or "actionRow"
        private int index;
        
        public String getType() { return type; }
        public ComponentOrderItem setType(String type) { this.type = type; return this; }
        public int getIndex() { return index; }
        public ComponentOrderItem setIndex(int index) { this.index = index; return this; }
    }

    public static class ContainerData {
        private String type; // "container"
        private List<ContainerChildData> children;
        
        public ContainerData() {
            this.children = new ArrayList<>();
        }
        
        public String getType() { return type; }
        public ContainerData setType(String type) { this.type = type; return this; }
        public List<ContainerChildData> getChildren() { return children; }
        public ContainerData setChildren(List<ContainerChildData> children) { this.children = children; return this; }
    }

    public static class ContainerChildData {
        private String type; // "section", "text_display", "thumbnail", "media_gallery", "file", "separator"
        private String text; // For text_display, section
        private String thumbnailUrl; // For thumbnail, section
        private String fileUrl; // For file
        private String filename; // For file
        private String separatorSpacing; // For separator: "small", "medium", "large"
        private List<MediaItemData> mediaItems; // For media_gallery
        private String slug; // For kb_article: Guild KB article slug
        
        public String getType() { return type; }
        public ContainerChildData setType(String type) { this.type = type; return this; }
        public String getText() { return text; }
        public ContainerChildData setText(String text) { this.text = text; return this; }
        public String getThumbnailUrl() { return thumbnailUrl; }
        public ContainerChildData setThumbnailUrl(String thumbnailUrl) { this.thumbnailUrl = thumbnailUrl; return this; }
        public String getFileUrl() { return fileUrl; }
        public ContainerChildData setFileUrl(String fileUrl) { this.fileUrl = fileUrl; return this; }
        public String getFilename() { return filename; }
        public ContainerChildData setFilename(String filename) { this.filename = filename; return this; }
        public String getSeparatorSpacing() { return separatorSpacing; }
        public ContainerChildData setSeparatorSpacing(String separatorSpacing) { this.separatorSpacing = separatorSpacing; return this; }
        public List<MediaItemData> getMediaItems() { return mediaItems; }
        public ContainerChildData setMediaItems(List<MediaItemData> mediaItems) { this.mediaItems = mediaItems; return this; }
        public String getSlug() { return slug; }
        public ContainerChildData setSlug(String slug) { this.slug = slug; return this; }
    }

    public static class MediaItemData {
        private String url;
        private String alt;
        
        public String getUrl() { return url; }
        public MediaItemData setUrl(String url) { this.url = url; return this; }
        public String getAlt() { return alt; }
        public MediaItemData setAlt(String alt) { this.alt = alt; return this; }
    }
    
    public static class ActionRowData {
        private List<ButtonActionData> buttons;
        private List<EntitySelectActionData> entitySelects;
        
        public List<ButtonActionData> getButtons() { return buttons; }
        public ActionRowData setButtons(List<ButtonActionData> buttons) { this.buttons = buttons; return this; }
        public List<EntitySelectActionData> getEntitySelects() { return entitySelects; }
        public ActionRowData setEntitySelects(List<EntitySelectActionData> entitySelects) { this.entitySelects = entitySelects; return this; }
    }
    
    public static class ButtonActionData {
        private String style; // "primary", "secondary", "success", "danger", "link"
        private String label;
        private String emoji;
        private boolean disabled;
        private String customId;
        private String actionType; // "add_role_self", "remove_role_self", "toggle_role_self", "send_dm_self", "add_role", "remove_role", "kick_user", "timeout_user", "send_dm", "send_message"
        private ButtonActionConfig config;
        
        public String getStyle() { return style; }
        public ButtonActionData setStyle(String style) { this.style = style; return this; }
        public String getLabel() { return label; }
        public ButtonActionData setLabel(String label) { this.label = label; return this; }
        public String getEmoji() { return emoji; }
        public ButtonActionData setEmoji(String emoji) { this.emoji = emoji; return this; }
        public boolean isDisabled() { return disabled; }
        public ButtonActionData setDisabled(boolean disabled) { this.disabled = disabled; return this; }
        public String getCustomId() { return customId; }
        public ButtonActionData setCustomId(String customId) { this.customId = customId; return this; }
        public String getActionType() { return actionType; }
        public ButtonActionData setActionType(String actionType) { this.actionType = actionType; return this; }
        public ButtonActionConfig getConfig() { return config; }
        public ButtonActionData setConfig(ButtonActionConfig config) { this.config = config; return this; }
    }
    
    public static class ButtonActionConfig {
        private List<String> rolesToAdd;
        private List<String> rolesToRemove;
        private String roleToToggle;
        private String requiredRole;
        private String dmMessage;
        private String messageContent;
        private Long timeoutDuration; // in seconds
        
        public List<String> getRolesToAdd() { return rolesToAdd; }
        public ButtonActionConfig setRolesToAdd(List<String> rolesToAdd) { this.rolesToAdd = rolesToAdd; return this; }
        public List<String> getRolesToRemove() { return rolesToRemove; }
        public ButtonActionConfig setRolesToRemove(List<String> rolesToRemove) { this.rolesToRemove = rolesToRemove; return this; }
        public String getRoleToToggle() { return roleToToggle; }
        public ButtonActionConfig setRoleToToggle(String roleToToggle) { this.roleToToggle = roleToToggle; return this; }
        public String getRequiredRole() { return requiredRole; }
        public ButtonActionConfig setRequiredRole(String requiredRole) { this.requiredRole = requiredRole; return this; }
        public String getDmMessage() { return dmMessage; }
        public ButtonActionConfig setDmMessage(String dmMessage) { this.dmMessage = dmMessage; return this; }
        public String getMessageContent() { return messageContent; }
        public ButtonActionConfig setMessageContent(String messageContent) { this.messageContent = messageContent; return this; }
        public Long getTimeoutDuration() { return timeoutDuration; }
        public ButtonActionConfig setTimeoutDuration(Long timeoutDuration) { this.timeoutDuration = timeoutDuration; return this; }
    }
    
    public static class EntitySelectActionData {
        private String entityType; // "user", "role", "channel"
        private String placeholder;
        private Integer minValues;
        private Integer maxValues;
        private boolean disabled;
        private String customId;
        private List<ButtonActionData> actionButtons; // Buttons to show after selection
        private String requiredRole; // Required role to use this select menu
        private List<String> allowedRoles; // For role selects: list of role IDs that can be selected (null = all roles)
        
        public String getEntityType() { return entityType; }
        public EntitySelectActionData setEntityType(String entityType) { this.entityType = entityType; return this; }
        public String getPlaceholder() { return placeholder; }
        public EntitySelectActionData setPlaceholder(String placeholder) { this.placeholder = placeholder; return this; }
        public Integer getMinValues() { return minValues; }
        public EntitySelectActionData setMinValues(Integer minValues) { this.minValues = minValues; return this; }
        public Integer getMaxValues() { return maxValues; }
        public EntitySelectActionData setMaxValues(Integer maxValues) { this.maxValues = maxValues; return this; }
        public boolean isDisabled() { return disabled; }
        public EntitySelectActionData setDisabled(boolean disabled) { this.disabled = disabled; return this; }
        public String getCustomId() { return customId; }
        public EntitySelectActionData setCustomId(String customId) { this.customId = customId; return this; }
        public List<ButtonActionData> getActionButtons() { return actionButtons; }
        public EntitySelectActionData setActionButtons(List<ButtonActionData> actionButtons) { this.actionButtons = actionButtons; return this; }
        public String getRequiredRole() { return requiredRole; }
        public EntitySelectActionData setRequiredRole(String requiredRole) { this.requiredRole = requiredRole; return this; }
        public List<String> getAllowedRoles() { return allowedRoles; }
        public EntitySelectActionData setAllowedRoles(List<String> allowedRoles) { this.allowedRoles = allowedRoles; return this; }
    }
}

