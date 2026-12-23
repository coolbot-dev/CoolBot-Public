package dev.coolbot.bot.interactions.commands.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.theokanning.openai.completion.chat.*;
import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.UsersUtils;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.channel.concrete.ThreadChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.utils.Log.error;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class GPTThread extends Thread {
    private final SlashCommandContext ctx;
    private final String prompt;
    private final String model;
    private final GPTThreadType type;
    private List<ChatMessage> messages;
    private ThreadChannel threadChannel;
    private final int retention;
    private final int timeout;


    public GPTThread(SlashCommandContext ctx, String prompt, GPTThreadType type) {
        this.ctx = ctx;
        this.prompt = prompt;
        this.type = type;
        retention = Bot.config.getVar(type.maxMessages).asInt();
        timeout = Bot.config.getVar(type.secondsToLive).asInt();
        model = Bot.config.getVar(type.model).asString();

    }

    public static void saveChatToDisk(List<ChatMessage> messages) {
        String flag = System.getenv("AI_DEBUG_DUMPS");
        if (flag == null || (!"1".equals(flag) && !"true".equalsIgnoreCase(flag))) {
            return;
        }
        Gson gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

        String logPath = Bot.config.getDirectory() + Bot.fileSep + "GPTLogs" + Bot.fileSep + new Date().getTime() + "-gpt_conversation.json";
        File logFile = new File(logPath);
        PrintStream write;
        try {
            write = new PrintStream(logFile);
        } catch (FileNotFoundException e) {
            logStackTrace(e);
            return;
        }
        write.print(gson.toJson(messages));
        write.close();
    }

    @Override
    public void run() {
        String systemMessage;
        String promptTemplate = type.getSystemPrompt();
        if (type.equals(GPTThreadType.ANSWER) || type.equals(GPTThreadType.CODE)) {
            systemMessage = promptTemplate != null ? promptTemplate : type.system;
        } else {
            try {
                systemMessage = String.format(
                        promptTemplate,
                        ctx.getGuild().getName(),
                        ctx.getGuild().getOwner(),
                        ctx.getChannel().getName(),
                        new Date().getTime(),
                        Bot.config.getAiMentionExampleUserId()
                );
            } catch (Exception e) {
                // Owner-edited legacy_chat may have wrong %s count; fall back to in-code default with format
                dev.coolbot.bot.utils.Log.warn("Legacy chat prompt format failed (needs 5 %s: server, owner, channel, time, mentionExampleUserId), using default: " + e.getMessage());
                try {
                    systemMessage = String.format(
                            type.system,
                            ctx.getGuild().getName(),
                            ctx.getGuild().getOwner(),
                            ctx.getChannel().getName(),
                            new Date().getTime(),
                            Bot.config.getAiMentionExampleUserId()
                    );
                } catch (Exception ignored) {
                    systemMessage = type.system;
                }
            }
        }

        TextChannel channel = ctx.getChannel().asTextChannel();
        String userEffectiveName = ctx.getMember().getEffectiveName();
        String botEffectiveName = ctx.getSelfMember().getEffectiveName();
        messages = new ArrayList<>();
        messages.add(new SystemMessage(systemMessage));

        try {
            getNextCompletion(prompt, ctx.getMember(), List.of());

        } catch (Exception e) {
            ctx.getEvent().getHook().sendMessage("There was an issue with the OpenAI API!").setEphemeral(true).queue();
            Bot.gptSessions.remove(ctx.getAuthorId());
            logStackTrace(e);
            return;
        }

        this.threadChannel = channel.createThreadChannel(userEffectiveName + "'s conversation with " + botEffectiveName).setAutoArchiveDuration(ThreadChannel.AutoArchiveDuration.TIME_1_HOUR).complete();

        threadChannel.sendMessageEmbeds(EmbedUtils.getBuilder()
                .setAuthor(ctx.getMember().getEffectiveName(), ctx.getMember().getEffectiveAvatarUrl(), ctx.getMember().getEffectiveAvatarUrl())
                .setTitle("Model: `" + model + "` Prompt:")
                .setDescription("```" + prompt + "```")
                .setFooter("Say \"end\" or \"!end\" at any time to end the chat session")
                .setColor(142)
                .build()).queue();

        try {
            List<ChatMessage> finalMessages = messages;
            String messageToSend = messages.getLast().getTextContent();

            if (messageToSend.length() < 2000) {
                threadChannel.sendMessage(messageToSend).queue((message1 -> getNextUserMessage(finalMessages, threadChannel)));
            } else {
                threadChannel.sendMessage(messageToSend.substring(0, 1999)).queue();
                threadChannel.sendMessage(messageToSend.substring(1999)).queue((message1 -> getNextUserMessage(finalMessages, threadChannel)));
            }
        } catch (Exception e) {
            threadChannel.sendMessage("There was an issue with the OpenAI API!").queue();
            saveChatToDisk(messages);
            lockThread(threadChannel);
            logStackTrace(e);
        }


    }

    public void cleanup() {
        try {
            threadChannel.sendMessage("Ending session due to bot stop / restart request!").queue();
        } catch (Exception e) {}
        saveChatToDisk(messages);
        lockThread(threadChannel);
    }

    public void getNextCompletion(String prompt, Member user, List<String> urls) {

        ChatFunctionDynamic imageGen = ChatFunctionDynamic.builder()
                .name("gen_image")
                .description("Generate/Draw/Create an image")
                .addProperty(ChatFunctionProperty.builder()
                        .name("prompt")
                        .type("string")
                        .description("What type of image to generate?")
                        .build())
                .build();
    String userTimezone = UsersUtils.findUserByID(user.getId()).getTimezone();
    String botContext = "bot_context, user_id=" + user.getId() + ",user_name=" + user.getEffectiveName() + ",unix_timestamp=" + new Date().getTime()
        + (userTimezone != null && !userTimezone.isBlank() ? ", timezone=" + userTimezone + " (use for times in user's local time)" : "");
        ChatMessage message = new UserMessage(botContext + "\n" + prompt, user.getId());

        if(!urls.isEmpty()){
            message = UserMessage.buildImageMessage(botContext + "\n" + prompt, urls.toArray(new String[0]));
        }

        messages.add(message);
        ChatCompletionRequest completionRequest = ChatCompletionRequest.builder()
                .model(model)
                .user(user.getId())
                .maxTokens(3000)
                .functions(List.of(imageGen))
                .messages(messages)
                .build();

        AssistantMessage responseMessage = new dev.coolbot.bot.services.OpenRouterServiceManager().getService(user.getGuild().getId()).createChatCompletion(completionRequest).getChoices().getFirst().getMessage();
        messages.add(responseMessage);
        ChatFunctionCall functionCall = responseMessage.getFunctionCall();
        if (functionCall != null) {
            if (functionCall.getName().equals("gen_image")) {
                String imagePrompt = functionCall.getArguments().get("prompt").asText();
                var image = new dev.coolbot.bot.services.AIImageGenerationService().generateImage(
                        imagePrompt, null, null, user.getGuild().getId(), user.getId(),
                        user.getEffectiveName(), user.getEffectiveAvatarUrl());
                if (image != null) {
                    String imageUrl = image.attachment() == null
                            ? image.embed().getImage().getUrl()
                            : threadChannel.sendFiles(image.uploads()).complete().getAttachments().getFirst().getUrl();
                    messages.add(new FunctionMessage(imageUrl, "gen_image"));
                }
            }
        }
    }
    public void getNextUserMessage(List<ChatMessage> messages, ThreadChannel threadChannel) {
        Bot.waiter.waitForEvent(
                MessageReceivedEvent.class,
                (e) -> e.getChannel().getId().equals(threadChannel.getId()) && !e.getAuthor().isBot(),
                (e) -> {
                    if (messages.size() > retention) {
                        messages.remove(1);
                    }
                    try {
                        Message message = e.getMessage();
                        String contentRaw = message.getContentRaw();
                        // Have to throw an exception to escape this hell
                        if (contentRaw.equalsIgnoreCase("end") || contentRaw.equalsIgnoreCase("!end")) {
                            message.reply("Goodbye!").queue();
                            throw new CommandFailedExecutionException();
                        }

                        threadChannel.sendTyping().queue();


                        List<String> urls = new ArrayList<>();

                        message.getAttachments().forEach(att -> {
                            if(att.getUrl().contains("png") || att.getUrl().contains("jpg") || att.getUrl().contains("webp")){
                                if(model.contains("4")){
                                    urls.add(att.getUrl());
                                }

                            }
                        });

                        getNextCompletion(contentRaw, Objects.requireNonNull(e.getMember()), urls);

                        // if message is larger than 2000 chars, we have to split it up. Hopefully it doesn't return something larger than 4k lol
                        ChatMessage messageToSend = messages.getLast();

                        String textContent = messageToSend.getTextContent();
                        if (textContent.length() < 2000) {
                            message.reply(textContent).queue((message1 -> getNextUserMessage(messages, threadChannel)));
                        } else {
                            message.reply(textContent.substring(0, 1999)).queue();
                            message.reply(textContent.substring(1999)).queue((message1 -> getNextUserMessage(messages, threadChannel)));
                        }

                    } catch (Exception ex) {
                        if (ex.getClass().equals(CommandFailedExecutionException.class)) {
                            saveChatToDisk(messages);
                            lockThread(threadChannel);
                        } else {
                            error("An error occurred during a GPT session!");
                            logStackTrace(ex);
                            saveChatToDisk(messages);
                            threadChannel.sendMessage("The OpenAI API timed out!").queue();
                            lockThread(threadChannel);
                        }
                    }
                },
                timeout, TimeUnit.SECONDS,
                () -> {
                    saveChatToDisk(messages);
                    threadChannel.sendMessage(timeout + " seconds elapsed without any messages in this thread, ending session.").queue();
                    lockThread(threadChannel);
                }
        );
    }

    public void lockThread(ThreadChannel channel) {
        channel.getManager().setLocked(true).queue();
        channel.getManager().setArchived(true).queueAfter(1, TimeUnit.SECONDS, e ->
                Bot.gptSessions.remove(ctx.getAuthorId()));
    }
}