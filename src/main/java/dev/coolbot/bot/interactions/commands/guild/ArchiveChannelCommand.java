package dev.coolbot.bot.interactions.commands.guild;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.coolbot.bot.gui.EnhancedExportMessage;
import dev.coolbot.bot.utils.FileUtils;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.filedisplay.FileDisplay;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.utils.FileUpload;

import java.io.File;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ArchiveChannelCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        super.handle(ctx);
        
        try {
            // Get channel option (defaults to current channel if not specified)
            TextChannel targetChannel = ctx.getOptions("channel") != null ? 
                ctx.getOptions("channel").getAsChannel().asTextChannel() : 
                ctx.getChannel().asTextChannel();
            
            // Get message limit option (defaults to 1000 if not specified)
            int messageLimit = ctx.getOptions("limit") != null ? 
                Math.min(Math.max(ctx.getOptions("limit").getAsInt(), 1), 10000) : 1000;
            
            // Get format option (defaults to "both" if not specified)
            String format = ctx.getOptions("format") != null ? 
                ctx.getOptions("format").getAsString() : "both";
            
            // Check permissions for the target channel
            if (!ctx.getMember().hasPermission(targetChannel, Permission.MESSAGE_HISTORY)) {
                ctx.reply("You don't have permission to view message history in that channel.");
                return;
            }
            
            // Send initial response
            ctx.reply("Starting channel archive... This may take a while for large channels.");
            
            // Fetch messages
            List<Message> messages = targetChannel.getIterableHistory()
                    .takeAsync(messageLimit)
                    .join();
            
            if (messages.isEmpty()) {
                ctx.getEvent().getHook().editOriginal("No messages found in this channel.").queue();
                return;
            }
            
            // Convert to enhanced export format
            List<EnhancedExportMessage> exportMessages = new ArrayList<>();
            for (Message message : messages) {
                try {
                    exportMessages.add(new EnhancedExportMessage(message));
                } catch (Exception e) {
                    Log.error("Error processing message " + message.getId() + ": " + e.getMessage());
                    // Continue processing other messages
                }
            }
            
            // Generate timestamp for file naming
            String timestamp = OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
            String channelName = targetChannel.getName().replaceAll("[^a-zA-Z0-9_-]", "_");
            String baseFileName = String.format("archive_%s_%s_%s", channelName, timestamp, messages.size());
            
            // Generate exports based on format option
            List<String> generatedFiles = new ArrayList<>();
            
            if (format.equals("json") || format.equals("both")) {
                String jsonFileName = baseFileName + ".json";
                boolean jsonSuccess = FileUtils.writeToJson(jsonFileName, exportMessages);
                if (jsonSuccess) {
                    generatedFiles.add(jsonFileName);
                }
            }
            
            if (format.equals("html") || format.equals("both")) {
                String htmlFileName = baseFileName + ".html";
                try {
                    generateHtmlExport(exportMessages, targetChannel, htmlFileName);
                    generatedFiles.add(htmlFileName);
                } catch (Exception e) {
                    Log.error("Failed to generate HTML export: " + e.getMessage());
                }
            }
            
            // Send completion message
            StringBuilder response = new StringBuilder();
            response.append("## ✅ Channel archive completed!\n");
            response.append(String.format("**Channel:** %s\n", targetChannel.getAsMention()));
            response.append(String.format("**Messages archived:** %d\n", messages.size()));
            response.append(String.format("**Format:** %s\n", format));
            response.append("**Files generated:**\n");

            List<ContainerChildComponent> children = new ArrayList<>();
            children.add(TextDisplay.of(response.toString()));
            List<File> toDel = new ArrayList<>();
            for (String fileName : generatedFiles) {
                File file = FileUtils.getFile(fileName);
                toDel.add(file);
                children.add(FileDisplay.fromFile(FileUpload.fromData(file)));
            }
            
            ctx.getEvent().getHook().editOriginal("").useComponentsV2().setComponents(Container.of(children)).queue();
            for (File file : toDel) {
                file.delete();
            }
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.getEvent().getHook().editOriginal("An error occurred while archiving the channel: " + e.getMessage()).queue();
        }
    }
    
    private void generateHtmlExport(List<EnhancedExportMessage> messages, TextChannel channel, String fileName) {
        try {
            StringBuilder html = new StringBuilder();
            
            // HTML header
            html.append("<!DOCTYPE html>\n");
            html.append("<html lang=\"en\">\n");
            html.append("<head>\n");
            html.append("    <meta charset=\"UTF-8\">\n");
            html.append("    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
            html.append("    <title>Channel Archive - ").append(channel.getName()).append("</title>\n");
            html.append("    <style>\n");
            html.append(getHtmlStyles());
            html.append("    </style>\n");
            html.append("    <script>\n");
            html.append("        function toggleThread(messageId) {\n");
            html.append("            const threadMessages = document.getElementById('thread-' + messageId);\n");
            html.append("            const toggle = document.getElementById('toggle-' + messageId);\n");
            html.append("            \n");
            html.append("            if (threadMessages.style.display === 'none') {\n");
            html.append("                threadMessages.style.display = 'block';\n");
            html.append("                toggle.textContent = '▲';\n");
            html.append("            } else {\n");
            html.append("                threadMessages.style.display = 'none';\n");
            html.append("                toggle.textContent = '▼';\n");
            html.append("            }\n");
            html.append("        }\n");
            html.append("    </script>\n");
            html.append("</head>\n");
            html.append("<body>\n");
            
            // Header
            html.append("    <header>\n");
            html.append("        <h1>Channel Archive</h1>\n");
            html.append("        <div class=\"archive-info\">\n");
            html.append("            <p><strong>Channel:</strong> #").append(channel.getName()).append("</p>\n");
            html.append("            <p><strong>Guild:</strong> ").append(channel.getGuild().getName()).append("</p>\n");
            html.append("            <p><strong>Messages:</strong> ").append(messages.size()).append("</p>\n");
            html.append("            <p><strong>Archived:</strong> ").append(OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("</p>\n");
            html.append("        </div>\n");
            html.append("    </header>\n");
            
            // Messages (reverse to show oldest first)
            html.append("    <div class=\"messages\">\n");
            List<EnhancedExportMessage> reversedMessages = new ArrayList<>(messages);
            Collections.reverse(reversedMessages);
            for (EnhancedExportMessage message : reversedMessages) {
                html.append(generateMessageHtml(message));
            }
            html.append("    </div>\n");
            
            html.append("</body>\n");
            html.append("</html>\n");
            
            FileUtils.writeToStr(fileName, html.toString());
            
        } catch (Exception e) {
            Log.logStackTrace(e);
            throw new RuntimeException("Failed to generate HTML export", e);
        }
    }
    
    private String generateMessageHtml(EnhancedExportMessage message) {
        StringBuilder html = new StringBuilder();
        
        html.append("        <div class=\"message\" id=\"msg-").append(message.messageId).append("\">\n");
        
        // Author info
        html.append("            <div class=\"message-header\">\n");
        html.append("                <img src=\"").append(message.authorProfileURL).append("\" alt=\"Avatar\" class=\"avatar\">\n");
        html.append("                <span class=\"author\">").append(escapeHtml(message.authorName)).append("</span>\n");
            html.append("                <span class=\"timestamp\">").append(formatTimestamp(message.timeCreated)).append("</span>\n");
        if (message.isPinned) {
            html.append("                <span class=\"pinned\">📌 Pinned</span>\n");
        }
        html.append("            </div>\n");
        
        // Content with markdown parsing
        if (message.contentDisplay != null && !message.contentDisplay.isEmpty()) {
            html.append("            <div class=\"content\">").append(parseMarkdown(message.contentDisplay)).append("</div>\n");
        }
        
        // Attachments
        if (!message.attachments.isEmpty()) {
            html.append("            <div class=\"attachments\">\n");
            for (EnhancedExportMessage.Attachment attachment : message.attachments) {
                html.append("                <div class=\"attachment\">\n");
                html.append("                    <a href=\"").append(attachment.url).append("\" target=\"_blank\">");
                html.append(escapeHtml(attachment.name)).append("</a>\n");
                html.append("                    <span class=\"attachment-size\">(").append(formatFileSize(attachment.size)).append(")</span>\n");
                html.append("                </div>\n");
            }
            html.append("            </div>\n");
        }
        
        // Embeds
        if (!message.embeds.isEmpty()) {
            html.append("            <div class=\"embeds\">\n");
            for (EnhancedExportMessage.Embed embed : message.embeds) {
                html.append("                <div class=\"embed\">\n");
                
                // Author
                if (embed.authorName != null) {
                    html.append("                    <div class=\"embed-author\">\n");
                    if (embed.authorIconUrl != null) {
                        html.append("                        <img src=\"").append(embed.authorIconUrl).append("\" alt=\"Author\" class=\"embed-author-icon\">\n");
                    }
                    if (embed.authorURL != null) {
                        html.append("                        <a href=\"").append(embed.authorURL).append("\" target=\"_blank\" class=\"embed-author-name\">").append(parseMarkdown(embed.authorName)).append("</a>\n");
                    } else {
                        html.append("                        <span class=\"embed-author-name\">").append(parseMarkdown(embed.authorName)).append("</span>\n");
                    }
                    html.append("                    </div>\n");
                }
                
                // Title
                if (embed.title != null) {
                    if (embed.url != null) {
                        html.append("                    <div class=\"embed-title\"><a href=\"").append(embed.url).append("\" target=\"_blank\">").append(parseMarkdown(embed.title)).append("</a></div>\n");
                    } else {
                        html.append("                    <div class=\"embed-title\">").append(parseMarkdown(embed.title)).append("</div>\n");
                    }
                }
                
                // Description
                if (embed.description != null) {
                    html.append("                    <div class=\"embed-description\">").append(parseMarkdown(embed.description)).append("</div>\n");
                }
                
                // Fields
                if (embed.fields != null && !embed.fields.isEmpty()) {
                    html.append("                    <div class=\"embed-fields\">\n");
                    for (Map.Entry<String, String> field : embed.fields.entrySet()) {
                        html.append("                        <div class=\"embed-field\">\n");
                        html.append("                            <div class=\"embed-field-name\">").append(parseMarkdown(field.getKey())).append("</div>\n");
                        html.append("                            <div class=\"embed-field-value\">").append(parseMarkdown(field.getValue())).append("</div>\n");
                        html.append("                        </div>\n");
                    }
                    html.append("                    </div>\n");
                }
                
                // Thumbnail
                if (embed.thumbnailUrl != null) {
                    html.append("                    <div class=\"embed-thumbnail\">\n");
                    html.append("                        <img src=\"").append(embed.thumbnailUrl).append("\" alt=\"Thumbnail\" class=\"embed-thumbnail-img\">\n");
                    html.append("                    </div>\n");
                }
                
                // Image
                if (embed.imageUrl != null) {
                    html.append("                    <div class=\"embed-image\">\n");
                    html.append("                        <img src=\"").append(embed.imageUrl).append("\" alt=\"Image\" class=\"embed-image-img\">\n");
                    html.append("                    </div>\n");
                }
                
                // Footer
                if (embed.footer != null) {
                    html.append("                    <div class=\"embed-footer\">\n");
                    if (embed.footerIconUrl != null) {
                        html.append("                        <img src=\"").append(embed.footerIconUrl).append("\" alt=\"Footer\" class=\"embed-footer-icon\">\n");
                    }
                    html.append("                        <span class=\"embed-footer-text\">").append(parseMarkdown(embed.footer)).append("</span>\n");
                    html.append("                    </div>\n");
                }
                
                // Timestamp
                if (embed.timestamp != null) {
                    html.append("                    <div class=\"embed-timestamp\">").append(embed.timestamp).append("</div>\n");
                }
                
                html.append("                </div>\n");
            }
            html.append("            </div>\n");
        }
        
        // Reactions
        if (!message.reactions.isEmpty()) {
            html.append("            <div class=\"reactions\">\n");
            for (EnhancedExportMessage.Reaction reaction : message.reactions) {
                html.append("                <span class=\"reaction\">\n");
                if (reaction.isCustomEmoji && reaction.emojiUrl != null) {
                    html.append("                    <img src=\"").append(reaction.emojiUrl).append("\" alt=\"").append(escapeHtml(reaction.emojiName)).append("\" class=\"emoji\">\n");
                } else {
                    html.append("                    <span class=\"emoji-text\">").append(escapeHtml(reaction.emojiName)).append("</span>\n");
                }
                html.append("                    <span class=\"reaction-count\">").append(reaction.count).append("</span>\n");
                html.append("                </span>\n");
            }
            html.append("            </div>\n");
        }
        
        // Thread messages
        if (message.threadMessages != null && !message.threadMessages.isEmpty()) {
            html.append("            <div class=\"thread\">\n");
            html.append("                <div class=\"thread-header\" onclick=\"toggleThread('").append(message.messageId).append("')\">\n");
            html.append("                    <span class=\"thread-icon\">🧵</span>\n");
            html.append("                    <span class=\"thread-title\">Thread: ").append(escapeHtml(message.threadName != null ? message.threadName : "Untitled")).append("</span>\n");
            html.append("                    <span class=\"thread-count\">").append(message.threadMessages.size()).append(" messages</span>\n");
            html.append("                    <span class=\"thread-toggle\" id=\"toggle-").append(message.messageId).append("\">▼</span>\n");
            html.append("                </div>\n");
            html.append("                <div class=\"thread-messages\" id=\"thread-").append(message.messageId).append("\" style=\"display: none;\">\n");
            
            // Sort thread messages chronologically (oldest first)
            List<EnhancedExportMessage> sortedThreadMessages = new ArrayList<>(message.threadMessages);
            Collections.sort(sortedThreadMessages, (a, b) -> a.timeCreated.compareTo(b.timeCreated));
            
            for (EnhancedExportMessage threadMessage : sortedThreadMessages) {
                html.append("                    ").append(generateMessageHtml(threadMessage).replace("        <div class=\"message\"", "                    <div class=\"message thread-message\""));
            }
            html.append("                </div>\n");
            html.append("            </div>\n");
        }
        
        html.append("        </div>\n");
        
        return html.toString();
    }
    
    private String getHtmlStyles() {
        return """
            body {
                font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif;
                margin: 0;
                padding: 20px;
                background-color: #36393f;
                color: #dcddde;
                line-height: 1.4;
            }
            header {
                background-color: #2f3136;
                padding: 20px;
                border-radius: 8px;
                margin-bottom: 20px;
            }
            h1 {
                margin: 0 0 10px 0;
                color: #ffffff;
            }
            .archive-info p {
                margin: 5px 0;
                color: #b9bbbe;
            }
            .messages {
                max-width: 1000px;
                margin: 0 auto;
            }
            .message {
                margin-bottom: 20px;
                padding: 10px;
                border-radius: 4px;
                background-color: #2f3136;
            }
            .message-header {
                display: flex;
                align-items: center;
                margin-bottom: 8px;
            }
            .avatar {
                width: 40px;
                height: 40px;
                border-radius: 50%;
                margin-right: 10px;
            }
            .author {
                font-weight: bold;
                color: #ffffff;
                margin-right: 10px;
            }
            .timestamp {
                color: #72767d;
                font-size: 0.9em;
                margin-right: 10px;
            }
            .pinned {
                color: #faa61a;
                font-size: 0.9em;
            }
            .content {
                margin: 8px 0;
                word-wrap: break-word;
            }
            .attachments, .embeds, .reactions {
                margin: 8px 0;
            }
            .attachment {
                background-color: #40444b;
                padding: 8px;
                border-radius: 4px;
                margin: 4px 0;
            }
            .attachment a {
                color: #00b0f4;
                text-decoration: none;
            }
            .attachment a:hover {
                text-decoration: underline;
            }
            .attachment-size {
                color: #72767d;
                font-size: 0.9em;
                margin-left: 8px;
            }
            .embed {
                background-color: #2f3136;
                border-left: 4px solid #5865f2;
                padding: 12px;
                border-radius: 4px;
                margin: 4px 0;
                max-width: 520px;
            }
            .embed-title {
                font-weight: bold;
                color: #ffffff;
                margin-bottom: 4px;
            }
            .embed-title a {
                color: #00b0f4;
                text-decoration: none;
            }
            .embed-title a:hover {
                text-decoration: underline;
            }
            .embed-description {
                color: #dcddde;
                margin-bottom: 8px;
            }
            .embed-author {
                display: flex;
                align-items: center;
                margin-bottom: 8px;
            }
            .embed-author-icon {
                width: 20px;
                height: 20px;
                border-radius: 50%;
                margin-right: 8px;
            }
            .embed-author-name {
                color: #ffffff;
                font-weight: bold;
            }
            .embed-author-name a {
                color: #00b0f4;
                text-decoration: none;
            }
            .embed-author-name a:hover {
                text-decoration: underline;
            }
            .embed-fields {
                margin: 8px 0;
            }
            .embed-field {
                margin: 4px 0;
            }
            .embed-field-name {
                font-weight: bold;
                color: #ffffff;
                margin-bottom: 2px;
            }
            .embed-field-value {
                color: #dcddde;
            }
            .embed-thumbnail {
                float: right;
                margin-left: 16px;
                margin-bottom: 8px;
            }
            .embed-thumbnail-img {
                max-width: 80px;
                max-height: 80px;
                border-radius: 4px;
            }
            .embed-image {
                margin: 8px 0;
            }
            .embed-image-img {
                max-width: 100%;
                border-radius: 4px;
            }
            .embed-footer {
                display: flex;
                align-items: center;
                margin-top: 8px;
                font-size: 0.9em;
            }
            .embed-footer-icon {
                width: 16px;
                height: 16px;
                border-radius: 50%;
                margin-right: 6px;
            }
            .embed-footer-text {
                color: #72767d;
            }
            .embed-timestamp {
                color: #72767d;
                font-size: 0.9em;
                margin-top: 4px;
            }
            .reactions {
                display: flex;
                flex-wrap: wrap;
                gap: 8px;
            }
            .reaction {
                background-color: #40444b;
                padding: 4px 8px;
                border-radius: 12px;
                display: flex;
                align-items: center;
                gap: 4px;
            }
            .emoji {
                width: 16px;
                height: 16px;
            }
            .emoji-text {
                font-size: 0.9em;
            }
            .reaction-count {
                color: #72767d;
                font-size: 0.9em;
            }
            .thread {
                margin: 8px 0;
                border-left: 3px solid #5865f2;
                padding-left: 12px;
                background-color: #2c2f33;
                border-radius: 4px;
            }
            .thread-header {
                display: flex;
                align-items: center;
                gap: 8px;
                padding: 8px 12px;
                border-radius: 4px;
                margin: 8px 0;
                background-color: #40444b;
                cursor: pointer;
                user-select: none;
                transition: background-color 0.2s;
            }
            .thread-header:hover {
                background-color: #4f545c;
            }
            .thread-icon {
                font-size: 1.2em;
            }
            .thread-title {
                font-weight: bold;
                color: #ffffff;
                flex: 1;
            }
            .thread-count {
                color: #72767d;
                font-size: 0.9em;
            }
            .thread-toggle {
                color: #72767d;
                font-size: 0.9em;
                transition: transform 0.2s;
            }
            .thread-messages {
                margin-left: 16px;
            }
            .thread-message {
                margin-bottom: 8px;
                padding: 6px;
                background-color: #36393f;
                border-radius: 4px;
            }
            .thread-message .message-header {
                margin-bottom: 4px;
            }
            .thread-message .avatar {
                width: 24px;
                height: 24px;
            }
            .thread-message .author {
                font-size: 0.9em;
            }
            .thread-message .timestamp {
                font-size: 0.8em;
            }
            pre {
                background-color: #2c2f33;
                padding: 8px;
                border-radius: 4px;
                overflow-x: auto;
                margin: 4px 0;
            }
            code {
                background-color: #2c2f33;
                padding: 2px 4px;
                border-radius: 3px;
                font-family: 'Consolas', 'Monaco', 'Courier New', monospace;
            }
            strong {
                font-weight: bold;
            }
            em {
                font-style: italic;
            }
            del {
                text-decoration: line-through;
            }
            u {
                text-decoration: underline;
            }
            """;
    }
    
    private String parseMarkdown(String text) {
        if (text == null) return "";
        
        // Escape HTML first
        text = escapeHtml(text);
        
        // Bold text (**text** or __text__)
        text = text.replaceAll("\\*\\*(.*?)\\*\\*", "<strong>$1</strong>");
        text = text.replaceAll("__(.*?)__", "<strong>$1</strong>");
        
        // Italic text (*text* or _text_)
        text = text.replaceAll("\\*(.*?)\\*", "<em>$1</em>");
        text = text.replaceAll("_(.*?)_", "<em>$1</em>");
        
        // Strikethrough (~~text~~)
        text = text.replaceAll("~~(.*?)~~", "<del>$1</del>");
        
        // Underline (__text__ - but not if it's already bold)
        text = text.replaceAll("(?<!<strong>)(?<!</strong>)\\b__(.*?)__(?!</strong>)", "<u>$1</u>");
        
        // Code blocks (```code```)
        text = text.replaceAll("```([\\s\\S]*?)```", "<pre><code>$1</code></pre>");
        
        // Inline code (`code`)
        text = text.replaceAll("`([^`]+)`", "<code>$1</code>");
        
        // Links [text](url)
        text = text.replaceAll("\\[([^\\]]+)\\]\\(([^)]+)\\)", "<a href=\"$2\" target=\"_blank\">$1</a>");
        
        // Line breaks
        text = text.replaceAll("\\n", "<br>");
        
        return text;
    }
    
    private String formatTimestamp(String timestamp) {
        try {
            OffsetDateTime dateTime = OffsetDateTime.parse(timestamp);
            return dateTime.format(DateTimeFormatter.ofPattern("MMM dd, yyyy 'at' HH:mm"));
        } catch (Exception e) {
            return timestamp; // Return original if parsing fails
        }
    }
    
    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                  .replace("<", "&lt;")
                  .replace(">", "&gt;")
                  .replace("\"", "&quot;")
                  .replace("'", "&#39;");
    }
    
    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format("%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    @Override
    public String getName() {
        return "archive";
    }

    @Override
    public String getHelp() {
        return "Archive a channel's message history in JSON and/or HTML format. Includes messages, attachments, embeds, reactions, and metadata.";
    }

    @Override
    public DefaultMemberPermissions getPerms() {
        return DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER);
    }
    
    @Override
    public List<OptionData> getOptions() {
        List<OptionData> options = new ArrayList<>();
        
        // Channel option
        options.add(new OptionData(OptionType.CHANNEL, "channel", "The channel to archive (defaults to current channel)", false)
                .setChannelTypes(net.dv8tion.jda.api.entities.channel.ChannelType.TEXT));
        
        // Message limit option
        options.add(new OptionData(OptionType.INTEGER, "limit", "Maximum number of messages to archive (100-10000, default: 1000)", false)
                .setMinValue(100)
                .setMaxValue(10000));
        
        // Format option
        options.add(new OptionData(OptionType.STRING, "format", "Export format: json, html, or both (default: both)", false)
                .addChoice("JSON", "json")
                .addChoice("HTML", "html")
                .addChoice("Both", "both"));
        
        return options;
    }
}
