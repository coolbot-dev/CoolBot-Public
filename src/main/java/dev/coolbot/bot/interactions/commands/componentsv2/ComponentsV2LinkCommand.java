package dev.coolbot.bot.interactions.commands.componentsv2;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomComponentsV2;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;

public class ComponentsV2LinkCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String componentsV2ID = ctx.getOptions("componentsv2id").getAsString();
        Optional<CustomComponentsV2> componentsV2ByID = DBUtils.findComponentsV2ByID(componentsV2ID);

        if (componentsV2ByID.isEmpty()) {
            ctx.respondE(String.format("Cannot find the ComponentsV2 message %s", componentsV2ID));
            return;
        }
        CustomComponentsV2 componentsV2 = componentsV2ByID.get();
        
        // Check if user can manage this ComponentsV2
        if (!canManageComponentsV2(ctx, componentsV2)) {
            ctx.respondE("You cannot perform commands on this ComponentsV2 message!");
            return;
        }

        // Allow re-linking if messageID is null (message was deleted), even if draft=false
        if (!componentsV2.isDraft() && componentsV2.getMessageID() != null) {
            ctx.respondE(String.format("This ComponentsV2 message is already linked at https://discord.com/channels/%s/%s/%s", 
                componentsV2.getGuildID(), componentsV2.getChannelID(), componentsV2.getMessageID()));
            return;
        }

        // Validate that the ComponentsV2 message has content before trying to send it
        if (componentsV2.isEmpty()) {
            ctx.respondE("Cannot link an empty ComponentsV2 message! Please add container components.");
            return;
        }

        componentsV2.setChannelID(ctx.getChannel().getId());
        componentsV2.setDraft(false);
        try {
            net.dv8tion.jda.api.components.container.Container container = componentsV2.asComponentsV2(ctx.getGuild());
            // ComponentsV2 messages cannot have message content, only components
            // Action rows are now included in the container via asComponentsV2()
            ctx.getChannel().sendMessage("").useComponentsV2().setComponents(container).queue(message -> {
                componentsV2.setMessageID(message.getId()).updateSelf();
            });
        } catch (IllegalStateException e) {
            // Catch the specific "Cannot build an empty..." error
            Log.error("ComponentsV2LinkCommand: Attempted to send empty ComponentsV2 - componentsV2Id=" + componentsV2ID);
            Log.logStackTrace(e);
            ctx.respondE("Cannot link an empty ComponentsV2 message! Please add container components.");
            // Revert the draft status since we failed to link
            componentsV2.setDraft(true);
            componentsV2.setChannelID(null);
            componentsV2.updateSelf();
            return;
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respondE("Failed to send ComponentsV2 message. Please try again.");
            // Revert the draft status since we failed to link
            componentsV2.setDraft(true);
            componentsV2.setChannelID(null);
            componentsV2.updateSelf();
            return;
        }

        ctx.respondE("ComponentsV2 message linked! Refresh the page on web");
    }
    
    private boolean canManageComponentsV2(SlashCommandContext ctx, CustomComponentsV2 componentsV2) {
        // Check if member has MANAGE_SERVER permission
        return ctx.getMember().hasPermission(Permission.MANAGE_SERVER);
    }

    @Override
    public String getName() {
        return "componentsv2 link";
    }

    @Override
    public String getHelp() {
        return "Link a ComponentsV2 message that was created on web";
    }

    @Override
    public String category() {
        return "ComponentsV2";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "componentsv2id", "The id of the ComponentsV2 message to link", true));
    }
}

