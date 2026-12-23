package dev.coolbot.bot.interactions.commands.handler;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.CommandStatUtils;
import dev.coolbot.bot.db.objects.metrics.CommandEvent;
import dev.coolbot.bot.managers.MetricsManager;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.exceptions.MissingAccessException;
import net.dv8tion.jda.api.interactions.IntegrationType;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

public abstract class CommandBase implements Runnable, Cloneable {

    SlashCommandContext ctx;

    public CommandBase() {
    }

    public CommandBase(SlashCommandContext ctx) {

    }

    /**
     * Sets the context for the CommandBase object.
     *
     * @param ctx the SlashCommandContext to set as the context
     * @return the CommandBase object
     */
    private CommandBase setContext(SlashCommandContext ctx) {
        this.ctx = ctx;
        return this;
    }

    /**
     * Returns a clone of the commandbase with specified context
     *
     * @param ctx the SlashCommandContext to set as the context
     * @return the CommandBase object
     */
    CommandBase withContext(SlashCommandContext ctx) {
        return clone().setContext(ctx);
    }

    @Override
    public CommandBase clone() {
        try {
            return (CommandBase) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }


    /**
     * Executes the command.
     */
    @Override
    public void run() {
        long startTime = System.nanoTime();
        String commandName = getName();
        String fullCommandName = ctx.getEvent().getFullCommandName();
        String userId = ctx.getUser().getId();
        String guildId = ctx.isFromGuild() ? ctx.getGuild().getId() : null;
        String channelId = ctx.getChannel() != null ? ctx.getChannel().getId() : null;
        String category = category();

        // Extract command options
        List<Map<String, Object>> options = extractCommandOptions(ctx.getAllOptions());

        // Record command attempt (aggregated metrics)
        MetricsManager.commandAttempted(commandName, category);

        // Create command event
        CommandEvent commandEvent = new CommandEvent(commandName, fullCommandName, category);
        commandEvent.setUserId(userId);
        commandEvent.setGuildId(guildId);
        commandEvent.setChannelId(channelId);
        commandEvent.setOptions(options);
        
        // Add useful metadata
        if (ctx.getGuild() != null) {
            commandEvent.addMetadata("guildName", ctx.getGuild().getName());
        }
        if (ctx.isFromGuild() && guildId != null) {
            commandEvent.addMetadata("guildId", guildId);
        }
        if (ctx.getChannel() != null) {
            commandEvent.addMetadata("channelType", ctx.getChannel().getType().name());
            commandEvent.addMetadata("channelName", ctx.getChannel().getName());
        }
        commandEvent.addMetadata("userTag", ctx.getUser().getAsTag());
        commandEvent.addMetadata("isFromGuild", ctx.isFromGuild());
        if (ctx.getEvent() != null) {
            commandEvent.addMetadata("interactionId", ctx.getEvent().getId());
        }
        // Add options to metadata if they exist
        if (options != null && !options.isEmpty()) {
            commandEvent.addMetadata("options", options);
        }

        try {
            handle(ctx);

            long executionTime = (System.nanoTime() - startTime) / 1_000_000; // Convert to ms

            // Record successful execution (aggregated metrics)
            MetricsManager.commandCompleted(commandName, category, executionTime);

            // Update command event with success
            commandEvent.setSuccess(true);
            commandEvent.setExecutionTimeMs(executionTime);
            
            // Store command event
            MetricsManager.storeCommandEvent(commandEvent);

            // Keep the existing CommandStatUtils for backward compatibility
            CommandStatUtils.addRunSuccess(this);
        } catch (Exception e) {
            long executionTime = (System.nanoTime() - startTime) / 1_000_000; // Convert to ms

            // Record failed execution (aggregated metrics)
            MetricsManager.commandFailed(commandName, category, executionTime, e.getClass().getSimpleName());

            // Update command event with error details
            commandEvent.setSuccess(false);
            commandEvent.setExecutionTimeMs(executionTime);
            commandEvent.setErrorType(e.getClass().getSimpleName());
            commandEvent.setErrorMessage(e.getMessage());
            
            // Store truncated stack trace (first 1000 characters)
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            e.printStackTrace(pw);
            String stackTrace = sw.toString();
            if (stackTrace.length() > 1000) {
                stackTrace = stackTrace.substring(0, 1000) + "... (truncated)";
            }
            commandEvent.setStackTrace(stackTrace);
            
            // Store command event
            MetricsManager.storeCommandEvent(commandEvent);

            if(e instanceof MissingAccessException){
                if (!ctx.getEvent().isAcknowledged()) {
                    ctx.respondE("The bot cannot view this channel");
                } else {
                    try {
                        ctx.getEvent().getHook().sendMessage("The bot cannot view this channel").queue();
                    } catch (Exception ignored) {

                    }
                }
            }

            String fromGuild = "";
            if(ctx.isFromGuild()){
                fromGuild = "in guild " + ctx.getGuild().getName();
            }


            Log.format(LogLevel.ERROR, "Exception handling command %s run by %s with arguments %s %s", getClass().getSimpleName(), ctx.getUser().getName(), ctx.getAllOptions(), fromGuild);

            String traceID = Log.logStackTrace(e);
            if (!ctx.getEvent().isAcknowledged()) {
                ctx.respondE("There was an error handling the command! Trace ID `" + traceID + "`");
            } else {
                try {
                    ctx.getEvent().getHook().sendMessage("There was an error handling the command! Trace ID `" + traceID + "`").queue();
                } catch (Exception ignored) {

                }
            }

            // Keep the existing CommandStatUtils for backward compatibility
            CommandStatUtils.addRunFailure(this);
            Log.logStackTrace(e, ctx.getGuild(), "Command: /" + getName());
        }
    }
    
    /**
     * Extract command options as a list of maps with name, type, and value
     */
    private List<Map<String, Object>> extractCommandOptions(List<OptionMapping> optionMappings) {
        List<Map<String, Object>> options = new ArrayList<>();
        
        if (optionMappings == null || optionMappings.isEmpty()) {
            return options;
        }
        
        for (OptionMapping option : optionMappings) {
            Map<String, Object> optionMap = new HashMap<>();
            optionMap.put("name", option.getName());
            optionMap.put("type", option.getType().name());
            
            // Extract value based on type
            try {
                Object value = null;
                switch (option.getType()) {
                    case STRING:
                        value = option.getAsString();
                        break;
                    case INTEGER:
                        value = option.getAsLong();
                        break;
                    case BOOLEAN:
                        value = option.getAsBoolean();
                        break;
                    case USER:
                        value = option.getAsUser().getId(); // Store user ID instead of full object
                        break;
                    case CHANNEL:
                        value = option.getAsChannel().getId(); // Store channel ID instead of full object
                        break;
                    case ROLE:
                        value = option.getAsRole().getId(); // Store role ID instead of full object
                        break;
                    case MENTIONABLE:
                        value = option.getAsMentionable().getId(); // Store mentionable ID
                        break;
                    case NUMBER:
                        value = option.getAsDouble();
                        break;
                    default:
                        value = option.getAsString(); // Fallback to string
                        break;
                }
                optionMap.put("value", value);
            } catch (Exception e) {
                // If we can't extract the value, store as string
                try {
                    optionMap.put("value", option.getAsString());
                } catch (Exception ex) {
                    optionMap.put("value", "***UNABLE_TO_EXTRACT***");
                }
            }
            
            options.add(optionMap);
        }
        
        return options;
    }


    /**
     * Handles the execution of the command.
     *
     * @param ctx the SlashCommandContext object containing the context for the command
     * @throws CommandFailedExecutionException if the command execution fails
     */
    public void handle(SlashCommandContext ctx) throws CommandFailedExecutionException {

    }

    /**
     * Retrieves the name of the command.
     */
    public String getName() {
        return null;
    }

    /**
     * Retrieves the specific help for this command.
     *
     * @return the specific help for this command
     */
    public String getHelp() {
        return "Specific help is not available for this command, please report this [issue](" + Bot.config.issuesURL + ")";
    }

    /**
     * Retrieves a shortened version of the specific help for this command.
     * If the full help contains the word "Usage:", only the text preceding it will be included in the shortened help.
     * If the length of the shortened help plus the ellipsis exceeds 100 characters, it will be truncated to fit within that limit.
     *
     * @return the shortened help for this command, with an ellipsis (i.e., "... use /help {commandName} for full help") if truncated
     */
    public String getShortHelp() {
        String help = getHelp();
        if (help.contains("Usage:")) {
            help = help.substring(0, help.indexOf("Usage:"));
        }
        int length = help.length();
        String elipses = "... use /help " + getName() + " for full help";
        if (length > 100) {
            String shortHelp = help.substring(0, 100 - elipses.length() - 5);
            return shortHelp + elipses;

        }
        return help;
    }

    public int getWordCount() {
        String cmd = getName();
        String[] cmdSplit = cmd.split("\\s+");
        return cmdSplit.length;
    }

    /**
     * Returns the category of the method.
     *
     * @return the category of the method
     */
    public String category() {
        String[] split = getClass().getPackage().getName().split("\\.");
        return GeneralUtils.capitalizeString(split[split.length -1]);
    }

    public boolean isShowInHelp() {
        return true;
    }

    public boolean isGuildCommand() {
        return true;
    }

    public boolean requiresMFA() {
        return category().equals("Owner");
    }

    public String getPackage() {
        return getClass().getPackage().getName();
    }

    public List<OptionData> getOptions() {
        return new ArrayList<>();
    }

    public DefaultMemberPermissions getPerms() {
        return switch (category()) {
            case "Guild" -> DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER);
            default -> DefaultMemberPermissions.ENABLED;
        };
    }

    public String getLastName() {
        if (!getName().contains(" ")) {
            return getName();
        }
        return getName().substring(getName().lastIndexOf(" ") + 1);
    }

    public Set<IntegrationType> getintegrationTypes(){
        if(this.isGuildCommand()){
            return Set.of(IntegrationType.GUILD_INSTALL);
        } else {
            return IntegrationType.ALL;
        }
    }


}
