package dev.coolbot.bot.interactions.commands.general;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.OnlineStatus;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class RoleStatCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        Role role = ctx.getOptions("role").getAsRole();
        Guild guild = ctx.getGuild();
        List<Member> membersWithRoles = guild.getMembersWithRoles(role);

        AtomicInteger online = new AtomicInteger();
        AtomicInteger away = new AtomicInteger();
        AtomicInteger dnd = new AtomicInteger();
        AtomicInteger offline = new AtomicInteger();

        AtomicInteger total = new AtomicInteger();

        membersWithRoles.forEach(member -> {
            total.getAndIncrement();

            if (member.getOnlineStatus().equals(OnlineStatus.ONLINE)) online.getAndIncrement();
            if (member.getOnlineStatus().equals(OnlineStatus.IDLE)) away.getAndIncrement();
            if (member.getOnlineStatus().equals(OnlineStatus.DO_NOT_DISTURB)) dnd.getAndIncrement();
            if (member.getOnlineStatus().equals(OnlineStatus.OFFLINE)) offline.getAndIncrement();
            if (member.getOnlineStatus().equals(OnlineStatus.UNKNOWN)) offline.getAndIncrement();
            if (member.getOnlineStatus().equals(OnlineStatus.INVISIBLE)) offline.getAndIncrement();
        });


        EmbedBuilder builder = EmbedUtils.getBuilder();
        builder.setTitle(role.getName() + " statistics");
        builder.setDescription(String.format("Total members: %s\nOnline members: %s\nAway members: %s\nDND members: %s\nOffline members: %s\nPercent online: %.02f",
                total.get(), online.get(), away.get(), dnd.get(), offline.get(), (((double) online.get() / total.get())) * 100));
        ctx.respondEmbed(builder.build());
    }

    @Override
    public String getName() {
        return "rolestat";
    }

    @Override
    public String getHelp() {
        return "Get statistics about a role\nUsage: /rolestat role:@role";
    }

    @Override
    public String category() {
        return "Management";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.ROLE, "role", "The role to get the stats for", true));
    }
}
