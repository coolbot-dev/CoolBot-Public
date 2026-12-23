package dev.coolbot.bot.interactions.commands.vc;

import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;

public class VCHelpCommand extends AbstractVCChannelCommand {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        OptionMapping ephemeralOption = ctx.getOptions("ephemeral");
        boolean ephemeral = ephemeralOption == null || ephemeralOption.getAsBoolean();
        boolean userTargetedEnabled = VCCommandSupport.allowUserTargetedActions(ctx.getGuildConfig());
        String userTargetedLines = userTargetedEnabled
            ? """
            `/vc permit user:<user>` - Allow a user into the channel.
            `/vc reject user:<user>` - Deny a user from the channel.
            """
            : "";
        ctx.respond("""
            **VC Manager commands**
            `/vc info` - Show info about the temporary voice channel you are in.
            `/vc claim` - Claim ownership if the owner is no longer present.
            `/vc transfer user:<user>` - Transfer ownership to another member in the channel.
            `/vc rename name:<name>` - Rename your current temporary voice channel.
            `/vc limit limit:<0-99>` - Set the current channel user limit. `0` is unlimited.
            `/vc lock` / `/vc unlock` - Lock or unlock your channel.
            """ + userTargetedLines + """
            `/vc kick user:<user>` - Kick a user from the channel.
            `/vc defaults` - Show your personal defaults.
            `/vc defaultname name:<name>` - Set your default channel name. Don't include `name` to clear.
            `/vc defaultlimit limit:<0-99>` - Set your default channel limit. Don't include `limit` to clear.

            Default names support `{user}` and `{activity}`.
            """, ephemeral);
    }

    @Override
    public String getName() {
        return "vc help";
    }

    @Override
    public String getHelp() {
        return "Show VC Manager commands.";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.BOOLEAN, "ephemeral", "Whether only you can see the help message. Defaults to true.", false));
    }
}
