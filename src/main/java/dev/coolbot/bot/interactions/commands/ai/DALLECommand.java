package dev.coolbot.bot.interactions.commands.ai;

import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.components.actionrow.ActionRow;
import net.dv8tion.jda.api.components.buttons.ButtonStyle;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.internal.components.buttons.ButtonImpl;
import dev.coolbot.bot.services.AIImageGenerationService;

import java.util.List;



public class DALLECommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {
        if (AiCommandGuard.respondIfAiDisabled(ctx)) {
            return;
        }
        String prompt = ctx.getOptions("prompt").getAsString();
        if (prompt.isEmpty()) {
            ctx.respondE("You did not include a prompt!");
            return;
        }
        ctx.getEvent().deferReply().queue();

        String model = "dall-e-2";
        try {
            model = ctx.getOptions("model").getAsString();
        } catch (Exception ignored) {

        }
        String size = "1024x1024";
        try {
            size = ctx.getOptions("size").getAsString();
        } catch (Exception ignored) {

        }
        DALLEThread thread = new DALLEThread(ctx, prompt, model, size);
        thread.start();

    }

    @Override
    public String getName() {
        return "dalle";
    }

    @Override
    public String getHelp() {
        return "Generates an image with the given prompt using OpenRouter\nUsage: /dalle prompt:prompt model:model";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "prompt", "The prompt", true),
                new OptionData(OptionType.STRING, "model", "The model to use", false)
                        .addChoice("GPT Image 1 Mini", "dall-e-2")
                        .addChoice("GPT Image 2", "dall-e-3")
                        .addChoice("GPT Image 1", "gpt-image-1"),
                new OptionData(OptionType.STRING, "size", "The size to use", false)
                        .addChoice("Square", "1024x1024")
                        .addChoice("Tall", "1024x1792")
                        .addChoice("Wide", "1792x1024"));
    }

    @Override
    public String category() {
        return "AI";
    }

    @Override
    public boolean isGuildCommand() {
        return false;
    }

    public static class DALLEThread extends Thread {
        private final SlashCommandContext ctx;
        String prompt;
        String model;
        String size;

        public DALLEThread(SlashCommandContext ctx, String prompt, String model, String size) {

            this.ctx = ctx;
            this.prompt = prompt;
            this.model = model;
            this.size = size;
        }


        @Override
        public void run() {
            if (AiCommandGuard.respondIfAiDisabled(ctx)) {
                return;
            }

            var user = ctx.getEvent().getUser();
            String guildId = ctx.getGuild() == null ? null : ctx.getGuild().getId();
            String openRouterModel = switch (model) {
                case "dall-e-2" -> "openai/gpt-image-1-mini";
                case "dall-e-3" -> "openai/gpt-image-2";
                default -> "openai/gpt-image-1";
            };
            var image = new AIImageGenerationService().generateImage(
                    prompt, openRouterModel, size, guildId, ctx.getAuthorId(),
                    user.getEffectiveName(), user.getEffectiveAvatarUrl());
            if (image == null) {
                ctx.respondE("OpenRouter could not generate an image. Check the API key and available credits.");
                return;
            }
            ctx.getEvent().getHook().sendMessageEmbeds(image.embed()).addFiles(image.uploads())
                    .setComponents(ActionRow.of(new ButtonImpl("embed_del:" + ctx.getAuthorId(), "", ButtonStyle.DANGER, false, Emoji.fromUnicode("\uD83D\uDDD1"))))
                    .queue();
        }
    }
}
