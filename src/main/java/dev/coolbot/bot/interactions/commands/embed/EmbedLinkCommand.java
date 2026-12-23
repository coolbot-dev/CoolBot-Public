package dev.coolbot.bot.interactions.commands.embed;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.CustomEmbed;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.util.List;
import java.util.Optional;

public class EmbedLinkCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        String embedID = ctx.getOptions("embedid").getAsString();
        Optional<CustomEmbed> embedByID = DBUtils.findEmbedByID(embedID);
        if(embedByID.isEmpty()){
            ctx.respondE(String.format("Cannot find the embed %s", embedID));
            return;
        }
        CustomEmbed embed = embedByID.get();
        
        // Check if user can manage this embed
        if(!canManageEmbed(ctx, embed)){
            ctx.respondE("You cannot perform commands on this embed!");
            return;
        }

        // Allow re-linking if messageID is null (message was deleted), even if draft=false
        if(!embed.isDraft() && embed.getMessageID() != null){
            ctx.respondE(String.format("This embed is already linked at https://discord.com/channels/%s/%s/%s", 
                embed.getGuildID(), embed.getChannelID(), embed.getMessageID()));
            return;
        }

        // Validate that the embed has content before trying to send it
        if(embed.isEmpty()){
            ctx.respondE("Cannot link an empty embed! Please add at least a title, description, field, author, footer, thumbnail, or image.");
            return;
        }

        embed.setChannelID(ctx.getChannel().getId());
        embed.setDraft(false);
        try{
            net.dv8tion.jda.api.entities.MessageEmbed messageEmbed = embed.asEmbed();
            if (embed.getMessageContent() != null && !embed.getMessageContent().isEmpty()) {
                ctx.getChannel().sendMessage(embed.getMessageContent()).setEmbeds(messageEmbed).queue(message -> {
                    embed.setMessageID(message.getId()).updateSelf();
                });
            } else {
                ctx.getChannel().sendMessageEmbeds(messageEmbed).queue(message -> {
                    embed.setMessageID(message.getId()).updateSelf();
                });
            }
        } catch (IllegalStateException e){
            // Catch the specific "Cannot build an empty embed!" error
            Log.error("EmbedLinkCommand: Attempted to send empty embed - embedId=" + embedID);
            Log.logStackTrace(e);
            ctx.respondE("Cannot link an empty embed! Please add at least a title, description, field, author, footer, thumbnail, or image.");
            // Revert the draft status since we failed to link
            embed.setDraft(true);
            embed.setChannelID(null);
            embed.updateSelf();
            return;
        } catch (Exception e){
            Log.logStackTrace(e);
            ctx.respondE("Failed to send embed message. Please try again.");
            // Revert the draft status since we failed to link
            embed.setDraft(true);
            embed.setChannelID(null);
            embed.updateSelf();
            return;
        }

        ctx.respondE("Embed linked! Refresh the page on web");
    }
    
    private boolean canManageEmbed(SlashCommandContext ctx, CustomEmbed embed) {
        // Check if member has MANAGE_SERVER permission
        return ctx.getMember().hasPermission(Permission.MANAGE_SERVER);
    }

    @Override
    public String getName() {
        return "embed link";
    }

    @Override
    public String getHelp() {
        return "Link an embed that was created on web";
    }

    @Override
    public String category() {
        return "Embed";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "embedid", "The id of the embed to link", true));
    }
}

