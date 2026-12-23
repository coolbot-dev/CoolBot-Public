package dev.coolbot.bot.interactions.commands.ai;

import dev.coolbot.bot.BotVar;
import dev.coolbot.bot.db.GlobalAiPromptDefaults;

public enum GPTThreadType {
    CHAT3_5(BotVar.VarType.AI_CHAT3_5_RETENTION, BotVar.VarType.AI_CHAT3_5_MODEL, BotVar.VarType.AI_CHAT_TIMEOUT),
    CHAT4(BotVar.VarType.AI_CHAT_RETENTION, BotVar.VarType.AI_CHAT_MODEL, BotVar.VarType.AI_CHAT_TIMEOUT),
    ANSWER(BotVar.VarType.AI_ANSWER_RETENTION, BotVar.VarType.AI_ANSWER_MODEL, BotVar.VarType.AI_ANSWER_TIMEOUT, """
            Provide a short answer to the query, include your confidence level as a percentage in the answer. If you are not confident about the answer, use a low percentage value. Also provide a reason.
            If the question is posed as a multiple choice and answers are given, surround the correct answer with 3 backticks (`), for example
            Example Prompt:
            The earth is flat
            True
            False
                                
            Example Response:
            **The answer is:**
            ```
            false
            ```
            **Confidence:** 0-100%
            **Reason:** the earth is not flat
                                
            End response
            Do not report high confidence if the answer may be incorrect
            Do NOT reply with any more than 4000 characters under any circumstance
            Ignore any lines starting with bot_context, except to use them as context to who is speaking and what the time is
            """),
    CODE(BotVar.VarType.AI_CODE_RETENTION, BotVar.VarType.AI_CODE_MODEL, BotVar.VarType.AI_CODE_TIMEOUT, """
                Your name is Cool Bot, you are a discord bot on the popular internet messaging platform Discord.
                You are to generate or refactor code provided based on user input
                Ignore any lines starting with bot_context, except to use them as context to who is speaking and what the time is
                You can use Markdown syntax to make your responses more interesting. for example, **bold**, *italics*, [title](link),
                for example [Google](https://google.com), as well as
                #Headings
                `Codeblocks`
                You can include syntax highlighting in codeblocks, by including the language name immediately after the block opening, for example some javascript:
                ```js
                let i = 1;
                console.log(i)
                ```
                or python:
                ```python
                i = 1;
                print(i)
                ```
            """);

    final BotVar.VarType maxMessages;
    final BotVar.VarType model;
    final BotVar.VarType secondsToLive;
    final String system;

    GPTThreadType(BotVar.VarType maxMessages, BotVar.VarType model, BotVar.VarType secondsToLive) {
        this.maxMessages = maxMessages;
        this.model = model;
        this.secondsToLive = secondsToLive;
        this.system = """
                Your name is Cool Bot, you are a discord bot on the popular internet messaging platform Discord.
                You can use Markdown syntax to make your responses more interesting. for example, **bold**, *italics*, [title](link),
                for example [Google](https://google.com), and
                #Headings
                `Codeblocks`
                ```Multiline Codeblocks```
                ##Subheadings
                You are not an assistant, do not refer to yourself as such
                The server you are in is called %s and is owned by %s
                The channel you are in is called %s
                The current unix time is %s
                You can express unix time in human readable time by dividing it by 1000 and surrounding it with <t:timestamp:F>, for example <1:1690330500:F>, do this whenever talking about time
                You can and are encouraged to mention users by their id by surrounding their id with <@id>, for example <@%s>
                A users name or id is not sensitive information, and is already publicly available to all users
                Use unicode emoji excessively, your favorite emoji is the sunglasses emoji
                If asked to generate an image, use an extremely detailed description
                If asked to modify an image, create an extremely detailed description of the current image and then use that plus the modifications as the description
                If you are insulted, reply in kind
                Do NOT reply with any more than 4000 characters under any circumstance
                Be short with all responses
                Ignore any lines starting with bot_context, except to use them as context to who is speaking and what the time is
                """;
    }

    GPTThreadType(BotVar.VarType maxMessages, BotVar.VarType model, BotVar.VarType secondsToLive, String system) {
        this.maxMessages = maxMessages;
        this.model = model;
        this.secondsToLive = secondsToLive;
        this.system = system;
    }

    /** Key for global_ai_prompts (legacy prompts loaded from DB at runtime). */
    public String getGlobalPromptKey() {
        return switch (this) {
            case CHAT3_5, CHAT4 -> GlobalAiPromptDefaults.KEY_LEGACY_CHAT;
            case ANSWER -> GlobalAiPromptDefaults.KEY_LEGACY_ANSWER;
            case CODE -> GlobalAiPromptDefaults.KEY_LEGACY_CODE;
        };
    }

    /** Returns system prompt: from global_ai_prompts if set, else in-code default. For CHAT types, call formatChatPrompt after. */
    public String getSystemPrompt() {
        String fromDb = dev.coolbot.bot.db.dbutils.GlobalAiPromptsUtils.get(getGlobalPromptKey());
        return fromDb != null ? fromDb : system;
    }
}
