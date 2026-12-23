package dev.coolbot.bot.interactions.commands.tag;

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

public class TagCreateCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

        Modal.Builder builder = Modal.create("tag_create", "Create a Tag");
        boolean embed = ctx.getOptions("embed").getAsBoolean();


        builder.addComponents(Label.of("Name", TextInput.create("tag_create_name", TextInputStyle.SHORT)
                .setMinLength(2)
                .setMaxLength(32)
                .setRequired(true).build()));
        if (embed) {
            builder.addComponents(Label.of("Title", TextInput.create("tag_create_title", TextInputStyle.SHORT)
                    .setMinLength(1)
                    .setMaxLength(32)
                    .setRequired(true)
                    .build()));
        }
        builder.addComponents(Label.of("Content", TextInput.create("tag_create_content", TextInputStyle.PARAGRAPH)
                .setMinLength(10)
                .setMaxLength(1000)
                .setRequired(true)
                .build()));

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
        return "tag create";
    }

    @Override
    public List<OptionData> getOptions() {
        ArrayList<OptionData> optionData = new ArrayList<>();
        optionData.add(new OptionData(OptionType.BOOLEAN, "embed", "Whether or not the tag will be an embed", true));
        return optionData;
    }

    @Override
    public String getHelp() {
        return "Creates a new tag, if one does not already exist.\nUsage: /tag create embed:bool";
    }

    @Override
    public String category() {
        return "Tag";
    }
}
