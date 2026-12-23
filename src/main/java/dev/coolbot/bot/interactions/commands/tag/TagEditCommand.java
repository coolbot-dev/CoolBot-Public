package dev.coolbot.bot.interactions.commands.tag;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Tag;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.modals.Modal;

import java.util.ArrayList;
import java.util.List;

public class TagEditCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        Modal.Builder builder = Modal.create("tag_edit", "Edit a Tag");
        GuildConfig guildConfig = ctx.getGuildConfig();
        String name = ctx.getOptions("name").getAsString();
        if (guildConfig.tagMap.get(name) == null) {
            ctx.respondE("There is no tag with that name");
            return;

        }
        Tag tag = guildConfig.tagMap.get(name);
        boolean embed = tag.isEmbed();

        builder.setTitle("Now editing: " + name);
        if (embed) {
            builder.addComponents(Label.of("Title", TextInput.create("tag_edit_title", TextInputStyle.SHORT)
                    .setMinLength(1)
                    .setMaxLength(32)
                    .setValue(tag.title)
                    .setRequired(true)
                    .build()));
        }
        builder.addComponents(Label.of("Content", TextInput.create("tag_edit_content", TextInputStyle.PARAGRAPH)
                .setMinLength(10)
                .setMaxLength(1000)
                .setValue(tag.content)
                .setRequired(true)
                .build()));


        Bot.tagEditing.put(ctx.getAuthorId(), tag.name);
        ctx.getEvent().replyModal(builder.build()).queue();
/*        if (guildConfig.tagMap.get(name) == null) {
            guildConfig.tagMap.put(name, new Tag(ctx.getAuthorId(), name, content));

            ctx.updateGuildConfig(guildConfig);
            ctx.respond("Tag `" + name + "` created successfully!");
        } else {
            ctx.respondE("Tag already exists!");
        }*/

    }

    @Override
    public String getName() {
        return "tag edit";
    }

    @Override
    public List<OptionData> getOptions() {
        ArrayList<OptionData> optionData = new ArrayList<>();
        optionData.add(new OptionData(OptionType.STRING, "name", "The name of the tag to edit", true)
                .setAutoComplete(true));
        return optionData;
    }

    @Override
    public String getHelp() {
        return "Edits a tag.\nUsage: /tag create embed:bool";
    }

    @Override
    public String category() {
        return "Tag";
    }
}
