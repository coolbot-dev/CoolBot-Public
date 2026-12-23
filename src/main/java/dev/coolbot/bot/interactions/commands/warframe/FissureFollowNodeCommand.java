package dev.coolbot.bot.interactions.commands.warframe;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.interactions.commands.warframe.apiobjects.Node;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import dev.coolbot.bot.utils.wf.WarframeAPI;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class FissureFollowNodeCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        UserConfig userConfig = ctx.getUserConfig();
        String nodeStr = ctx.getOptions("node").getAsString();
        Node[] nodes = new Node[0];
        try {
            nodes = WarframeAPI.searchNode(nodeStr);
        } catch (IOException e) {
            Log.logStackTrace(e);
            ctx.respondEmbed(EmbedUtils.error(e), true);
        }

        if (nodes.length == 0) {
            ctx.respondE("Could not find any nodes based on your input!");
        }
        List<ButtonImpl> row1 = new ArrayList<>();
        List<ButtonImpl> row2 = new ArrayList<>();
        StringBuilder description = new StringBuilder("### Node(s) found:\n");
        int count = 1;
        for (Node node : nodes) {
            if (count > 5) {
                break;
            }
            row1.add(new ButtonImpl(String.format("wf_node_follow:%s", node.getName()), String.format("#%s", count), ButtonStyle.SUCCESS, false, null));
            row2.add(new ButtonImpl(String.format("wf_node_unfollow:%s", node.getName()), String.format("#%s", count), ButtonStyle.DANGER, false, null));
            description.append("> #").append(count).append(": ").append(node.getType()).append(" against ").append(node.getEnemy()).append(" at ").append(node.getName()).append("\n");
            count++;
        }
        ctx.getEvent().reply(description.toString()).addComponents(ActionRow.of(row1)).addComponents(ActionRow.of(row2)).queue();


    }

    @Override
    public String getName() {
        return "fissure node";
    }

    @Override
    public String getHelp() {
        return "Follow or unfollow a Warframe fissure node for notifications";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    @Override
    public String category() {
        return "Warframe";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "node", "The node to search for", true));
    }
}
