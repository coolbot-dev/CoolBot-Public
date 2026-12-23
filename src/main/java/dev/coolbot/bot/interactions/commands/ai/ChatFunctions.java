package dev.coolbot.bot.interactions.commands.ai;

import com.theokanning.openai.completion.chat.ChatFunction;
import com.theokanning.openai.service.FunctionExecutor;
import dev.coolbot.bot.interactions.commands.ai.functions.ConvertTime;

import java.util.ArrayList;
import java.util.List;

public class ChatFunctions {
    private final FunctionExecutor executor;
    private final List<ChatFunction> functions;

    public ChatFunctions() {
        functions = new ArrayList<>();

        functions.add(ChatFunction.builder()
                .name("convert_time_string")
                .description("Convert a Unix timestamp to a string")
                .executor(ConvertTime.class, c -> new ConvertTime.TimeResponse(c.unixTime))
                .build());

        executor = new FunctionExecutor(functions);
    }


    public List<ChatFunction> getFunctions() {
        return executor.getFunctions();
    }

    public FunctionExecutor getExecutor() {
        return executor;
    }
}
