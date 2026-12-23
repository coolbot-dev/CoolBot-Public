package dev.coolbot.bot.interactions.commands.kb;

import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.managers.guild.features.GuildFeature;
import dev.coolbot.bot.managers.guild.features.GuildFeatureType;
import dev.coolbot.bot.utils.DashboardUrls;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.mediagallery.MediaGallery;
import net.dv8tion.jda.api.components.mediagallery.MediaGalleryItem;
import net.dv8tion.jda.api.components.separator.Separator;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import org.bson.Document;

import java.util.ArrayList;
import java.util.List;

/**
 * /kb article slug:… - resolve article, check view permission, reply with Components V2 message (title, markdown body, images, dashboard link).
 */
public class KbArticleCommand extends CommandBase {

    private static final int BODY_MAX_LENGTH = 4000;
    private static final int MAX_IMAGES = 4;

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (ctx.getGuild() == null) {
            ctx.respondE("This command can only be used in a server.");
            return;
        }
        String guildId = ctx.getGuild().getId();
        GuildFeature feature = ctx.getGuildConfig().getFeature(GuildFeatureType.GUILD_KB);
        if (feature == null || !feature.isEnabled()) {
            ctx.respondE("Guild KB is not enabled in this server.");
            return;
        }
        String slug = ctx.getOptions("slug") != null ? ctx.getOptions("slug").getAsString() : null;
        if (slug == null || slug.isBlank()) {
            ctx.respondE("Please provide an article slug (e.g. `getting-started`).");
            return;
        }
        slug = slug.trim();
        Document doc = GuildKbArticleUtils.findByIdOrSlug(guildId, slug);
        if (doc == null) {
            ctx.respondE("Article not found: `" + slug + "`.");
            return;
        }
        if (doc.get("deletedAt") != null) {
            ctx.respondE("That article is not available.");
            return;
        }
        Member member = ctx.getMember();
        if (member == null) {
            ctx.respondE("Could not resolve your membership.");
            return;
        }
        boolean canEdit = hasEditRole(member, feature);
        if (!canEdit) {
            if (!GuildKbArticleUtils.isPublished(doc)) {
                ctx.respondE("That article is not available.");
                return;
            }
            List<String> viewRoles = GuildKbArticleUtils.getViewRoles(doc);
            if (!viewRoles.isEmpty()) {
                boolean hasView = false;
                for (String roleId : viewRoles) {
                    if (roleId == null || roleId.isBlank()) continue;
                    Role r = ctx.getGuild().getRoleById(roleId);
                    if (r != null && member.getRoles().contains(r)) {
                        hasView = true;
                        break;
                    }
                }
                if (!hasView) {
                    ctx.respondE("You do not have permission to view that article.");
                    return;
                }
            }
        }
        String title = doc.getString("title");
        if (title == null || title.isBlank()) title = "KB Article";
        String summary = GuildKbArticleUtils.getSummary(doc);
        String content = doc.getString("content");
        String url = DashboardUrls.kbArticle(guildId, slug);

        // Build Components V2 container: title, body with newlines/markdown, images, footer
        List<ContainerChildComponent> children = new ArrayList<>();
        children.add(TextDisplay.of("# [" + title + "](" + url + ")\n"));

        // Body: summary or HTML converted to Discord markdown (newlines preserved)
        String body = summary != null && !summary.isBlank()
                ? (summary.length() > BODY_MAX_LENGTH ? summary.substring(0, BODY_MAX_LENGTH - 3) + "..." : summary)
                : (content != null ? GuildKbArticleUtils.htmlToDiscordMarkdown(content, BODY_MAX_LENGTH) : "");
        if (body.isEmpty()) body = "No description.";
        children.add(TextDisplay.of(body));

        // Images (up to 4 for MediaGallery)
        List<String> imageUrls = content != null ? GuildKbArticleUtils.extractImageUrls(content, MAX_IMAGES) : List.of();
        if (!imageUrls.isEmpty()) {
            List<MediaGalleryItem> items = new ArrayList<>();
            for (String imageUrl : imageUrls) {
                if (imageUrl != null && !imageUrl.isBlank()) items.add(MediaGalleryItem.fromUrl(imageUrl));
            }
            if (!items.isEmpty()) children.add(MediaGallery.of(items));
        }

        children.add(Separator.create(true, Separator.Spacing.SMALL));
        children.add(TextDisplay.of("-# [View on dashboard](" + url + ")"));

        boolean ephemeral = true;
        if (ctx.getOptions("ephemeral") != null) {
            ephemeral = ctx.getOptions("ephemeral").getAsBoolean();
        }
        ctx.getEvent().reply("").useComponentsV2().setComponents(Container.of(children)).setEphemeral(ephemeral).queue();
    }

    private static boolean hasEditRole(Member member, GuildFeature feature) {
        if (member == null || feature == null) return false;
        for (String roleId : feature.getOption("edit_role").getValues()) {
            if (roleId == null || "DEFAULT_VALUE".equals(roleId) || "unknown".equals(roleId)) continue;
            Role r = member.getGuild().getRoleById(roleId);
            if (r != null && member.getRoles().contains(r)) return true;
        }
        return false;
    }

    @Override
    public String getName() {
        return "kb article";
    }

    @Override
    public String getHelp() {
        return "Open a knowledge base article by slug";
    }

    @Override
    public String category() {
        return "Utility";
    }

    @Override
    public List<OptionData> getOptions() {
        List<OptionData> opts = new ArrayList<>();
        opts.add(new OptionData(OptionType.STRING, "slug", "Article slug (e.g. getting-started)", true).setAutoComplete(true));
        opts.add(new OptionData(OptionType.BOOLEAN, "ephemeral", "Only you see the reply (default: yes)", false));
        return opts;
    }

    @Override
    public DefaultMemberPermissions getPerms() {
        return DefaultMemberPermissions.ENABLED;
    }
}
