package dev.coolbot.bot.interactions.commands.roster;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.GsonUtils;
import net.dv8tion.jda.api.components.container.Container;
import net.dv8tion.jda.api.components.container.ContainerChildComponent;
import net.dv8tion.jda.api.components.textdisplay.TextDisplay;
import org.bson.Document;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import java.util.*;
import static com.mongodb.client.model.Filters.*;

/** Personal, ephemeral agenda. Includes confirmed and tentative signups in nested roles. */
public class RosterMyListCommand extends CommandBase {
    public static List<String> signupRoles(Roster roster, String userId) {
        roster.syncRolesMapFromVCGroups();
        List<String> result = new ArrayList<>();
        for (var role : roster.getRoles().values()) {
            if ("none".equals(role.getId())) continue;
            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                for (var sub : role.getSubRoles().values()) addRole(result, sub, userId, role.getRoleName() + " / ");
            } else addRole(result, role, userId, "");
        }
        return result;
    }

    private static void addRole(List<String> result, Roster.RosterRole role, String userId, String prefix) {
        if (role.getMemberIDs() != null && role.getMemberIDs().contains(userId)) result.add(prefix + role.getRoleName());
        else if (role.getTentativeMemberIDs() != null && role.getTentativeMemberIDs().contains(userId))
            result.add(prefix + role.getRoleName() + " (tentative)");
    }

    public static boolean isUpcomingOrLive(Roster roster, long now) {
        return !roster.isDraft() && !roster.isTemplate() && !roster.isArchived() && !roster.isEnded()
            && (roster.isStarted() || roster.getStartTimeMs() >= now);
    }

    @Override public void handle(SlashCommandContext ctx) {
        if (ctx.getGuild() == null) { ctx.respondE("Use this command in a server to see your roster signups."); return; }
        if (!RosterChecks.canUsePublicRosterSlashCommands(ctx.getGuild(), ctx.getMember())) {
            ctx.respondE("You don't have permission to use roster commands."); return;
        }
        ctx.getEvent().deferReply(true).queue(hook -> {
            try {
                List<Roster> rosters = new ArrayList<>();
                for (Document doc : Bot.database.getCollection("roster").find(eq("guildID", ctx.getGuild().getId()))) {
                    Roster roster = GsonUtils.getGson().fromJson(doc.toJson(), Roster.class);
                    if (isUpcomingOrLive(roster, System.currentTimeMillis()) && !signupRoles(roster, ctx.getMember().getId()).isEmpty()) rosters.add(roster);
                }
                rosters.sort(Comparator.comparing((Roster r) -> !r.isStarted()).thenComparingLong(Roster::getStartTimeMs));
                List<ContainerChildComponent> content = new ArrayList<>();
                content.add(TextDisplay.of("## Your rosters\n" + (rosters.isEmpty()
                    ? "You haven't signed up for any upcoming operations in this server. Use `/rstr list` to find one."
                    : "Your upcoming and live operations in this server.")));
                int pages = Math.max(1, (rosters.size() + 7) / 8);
                int requestedPage = ctx.getOptions("page") == null ? 1 : ctx.getOptions("page").getAsInt();
                int page = Math.max(1, Math.min(pages, requestedPage));
                int offset = (page - 1) * 8;
                int shown = 0;
                for (Roster roster : rosters.subList(offset, Math.min(offset + 8, rosters.size()))) {
                    String title = roster.getName().replaceAll("[\\[\\]\\r\\n]", " ");
                    if (title.length() > 100) title = title.substring(0, 97) + "…";
                    String link = roster.getChannelID() != null && roster.getMessageID() != null
                        ? "[" + title + "](https://discord.com/channels/" + roster.getGuildID() + "/" + roster.getChannelID() + "/" + roster.getMessageID() + ")" : title;
                    String roles = String.join(", ", signupRoles(roster, ctx.getMember().getId()));
                    if (roles.length() > 160) roles = roles.substring(0, 157) + "…";
                    content.add(TextDisplay.of("### " + link + "\n" + (roster.isStarted() ? "**Live now**" : "<t:" + roster.getStartTimeSeconds() + ":F> · <t:" + roster.getStartTimeSeconds() + ":R>") + "\nYour role: " + roles));
                    shown++;
                }
                if (!rosters.isEmpty()) content.add(TextDisplay.of("-# Page " + page + " of " + pages + " · " + rosters.size() + " operations. Confirmed and tentative signups included." + (page < pages ? " Use `/rstr mylist page:" + (page + 1) + "` for more." : "")));
                hook.editOriginalComponents(Container.of(content)).useComponentsV2().queue();
            } catch (Exception e) {
                dev.coolbot.bot.utils.Log.logStackTrace(e);
                hook.editOriginal("Couldn't load your signups. Please try `/rstr mylist` again.").queue();
            }
        });
    }
    @Override public String getName() { return "rstr mylist"; }
    @Override public String getHelp() { return "See your upcoming and live roster signups in this server"; }
    @Override public List<OptionData> getOptions() { return List.of(new OptionData(OptionType.INTEGER, "page", "Page of your signup agenda", false).setMinValue(1)); }
    @Override public String category() { return "Roster"; }
}
