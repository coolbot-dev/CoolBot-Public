package dev.coolbot.bot.listeners;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.dbutils.GuildKbArticleUtils;
import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.utils.KbViewPermissionUtil;
import dev.coolbot.bot.utils.TimezoneList;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.commands.handler.HybridCommandHandler;
import dev.coolbot.bot.interactions.context.handler.MessageInteractionHandler;
import dev.coolbot.bot.interactions.other.handler.ComponentInteractionHandler;
import dev.coolbot.bot.services.AIModelService;
import dev.coolbot.bot.utils.DbHealth;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.exceptions.CommandDoesNotExistException;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.MessageContextInteractionEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent;
import net.dv8tion.jda.api.interactions.commands.Command;
import org.jetbrains.annotations.NotNull;

import org.bson.Document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static dev.coolbot.bot.db.dbutils.UsersUtils.findUserByID;
import static dev.coolbot.bot.utils.Log.logStackTrace;

public class InteractionsListener extends CBGenericListener {
    public final HybridCommandHandler slashCommandHandler;
    public final MessageInteractionHandler messageInteractionHandler;
    public final ComponentInteractionHandler componentInteractionHandler;
    /** Shared timezone IDs for /time at and /timezone autocomplete. */
    private static String[] timezoneIds() {
        return TimezoneList.getTimezoneIds();
    }

    public InteractionsListener() {
        super();
        slashCommandHandler = Bot.globalInteractionsManager.slashCommandHandler;
        messageInteractionHandler = Bot.globalInteractionsManager.messageInteractionHandler;
        componentInteractionHandler = new ComponentInteractionHandler();
        Log.logEntry(getClass().getSimpleName(), "<init>");
        Log.logExit(getClass().getSimpleName(), "<init>", null);
    }

    /**
     * Handles the interaction event for a slash command. It delegates the handling to the slashCommandHandler
     * and catches specific exceptions to provide appropriate error responses. If any other exception occurs,
     * it logs the exception stack trace.
     *
     * @param event the SlashCommandInteractionEvent representing the interaction event
     */
    @Override
    public void onSlashCommandInteraction(@NotNull SlashCommandInteractionEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        // The old process will handle these interactions
        if (!Bot.isReady && !DbHealth.shouldAnswerWhileNotReady()) {
            Log.debug("Ignoring slash command interaction - bot not ready (isReady=false)");
            return;
        }
        if (DbHealth.rejectIfUnhealthy(event)) {
            return;
        }
        DbHealth.watchInteraction(event);
        
        // Log command with options and user
        StringBuilder logMsg = new StringBuilder("Command: ").append(event.getName());
        if (event.getOptions() != null && !event.getOptions().isEmpty()) {
            logMsg.append(" [");
            for (int i = 0; i < event.getOptions().size(); i++) {
                if (i > 0) logMsg.append(", ");
                var opt = event.getOptions().get(i);
                logMsg.append(opt.getName()).append("=").append(opt.getAsString());
            }
            logMsg.append("]");
        }
        logMsg.append(" | ").append(Log.context(event.getGuild(), event.getUser().getId()));
        Log.debug(logMsg.toString());
        
        try {
            slashCommandHandler.handle(event);
        } catch (CommandFailedExecutionException e) {
            Log.logStackTrace(e);
            event.reply("The command failed execution! [Please report this issue](" + Bot.config.issuesURL + ")\nError: `" + e.getClass().getName() + " : " + e.getMessage() + "`").setEphemeral(true).queue();
        } catch (CommandDoesNotExistException e) {
            Log.logStackTrace(e);
            event.reply("The command does not exist! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
        } catch (NullPointerException e) {
            Log.logStackTrace(e);
            event.reply("The command failed execution! [Please report this issue](" + Bot.config.issuesURL + ")\nError: `" + e.getClass().getName() + " : " + e.getMessage() + "`").setEphemeral(true).queue();
        } catch (Exception e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            DbHealth.reportFailure(e);
            if (DbHealth.isDbOutage(e)) {
                DbHealth.replyOutage(event);
                return;
            }
            String details = e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage().trim() : "Unexpected command error";
            String userMessage = "The command failed: " + details;
            if (!event.isAcknowledged()) {
                event.reply(userMessage).setEphemeral(true).queue();
            } else if (event.getHook() != null) {
                event.getHook().sendMessage(userMessage).setEphemeral(true).queue();
            }
        }
    }

    /**
     * Handles the interaction event for a message context interaction. It delegates the handling to the messageInteractionHandler
     * and catches specific exceptions to provide appropriate error responses. If any other exception occurs,
     * it logs the exception stack trace.
     *
     * @param event the MessageContextInteractionEvent representing the interaction event
     */
    @Override
    public void onMessageContextInteraction(@NotNull MessageContextInteractionEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady && !DbHealth.shouldAnswerWhileNotReady()) {
            return;
        }
        if (DbHealth.rejectIfUnhealthy(event)) {
            return;
        }
        DbHealth.watchInteraction(event);
        
        Log.logEntry(getClass().getSimpleName(), "onMessageContextInteraction", "event=" + event.getFullCommandName());
        try {
            Log.debugWithContext("Delegating to messageInteractionHandler.handle", "onMessageContextInteraction");
            messageInteractionHandler.handle(event);
        } catch (CommandFailedExecutionException e) {
            Log.logStackTrace(e);
            event.reply("The interaction failed execution! [Please report this issue](" + Bot.config.issuesURL + ")\nError: `" + e.getClass().getName() + " : " + e.getMessage() + "`").setEphemeral(true).queue();
        } catch (CommandDoesNotExistException e) {
            Log.logStackTrace(e);
            event.reply("The interaction does not exist! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
        } catch (Exception e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            String userMessage = "The interaction failed unexpectedly. Please try again.";
            if (!event.isAcknowledged()) {
                event.reply(userMessage).setEphemeral(true).queue(null, error ->
                        Log.warn("Failed to send message-context error reply | " + Log.context(event.getGuild(), event.getUser().getId())
                                + " error=" + error.getMessage()));
            } else if (event.getHook() != null) {
                event.getHook().sendMessage(userMessage).setEphemeral(true).queue(null, error ->
                        Log.warn("Failed to send message-context error followup | " + Log.context(event.getGuild(), event.getUser().getId())
                                + " error=" + error.getMessage()));
            }
        }
        Log.logExit(getClass().getSimpleName(), "onMessageContextInteraction", null);
    }

    /**
     * Handles the creation of a generic component interaction event.
     * It delegates the handling to the componentInteractionHandler and catches specific exceptions to provide appropriate error responses.
     * If any other exception occurs, it logs the exception stack trace.
     *
     * @param event the GenericComponentInteractionCreateEvent representing the interaction event
     * @throws CommandFailedExecutionException if the command execution failed
     * @throws CommandDoesNotExistException    if the command does not exist
     */
    @Override
    public void onGenericComponentInteractionCreate(@NotNull GenericComponentInteractionCreateEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady && !DbHealth.shouldAnswerWhileNotReady()) {
            return;
        }
        if (DbHealth.rejectIfUnhealthy(event)) {
            return;
        }
        DbHealth.watchInteraction(event);

        long startNs = System.nanoTime();
        String componentId = event.getComponentId();
        String userId = event.getUser().getId();
        String context = Log.context(event.getGuild(), userId);
        Log.debug("Component interaction start: " + componentId + " | " + context);
        try {
            componentInteractionHandler.handle(event);
        } catch (CommandFailedExecutionException | CommandDoesNotExistException e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            if (!event.isAcknowledged()) {
                event.reply("There was an error! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
            } else if (event.getHook() != null) {
                event.getHook().sendMessage("There was an error! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
            }
        } catch (Exception e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            DbHealth.reportFailure(e);
            if (DbHealth.isDbOutage(e)) {
                DbHealth.replyOutage(event);
                return;
            }
            if (!event.isAcknowledged()) {
                event.reply("There was an unexpected error! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
            } else if (event.getHook() != null) {
                event.getHook().sendMessage("There was an unexpected error! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
            }
        } finally {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
            Log.debug("Component interaction finish: " + componentId
                    + " | " + context
                    + " (" + elapsedMs + "ms, acknowledged=" + event.isAcknowledged() + ")");
        }
    }

    @Override
    public void onModalInteraction(@NotNull ModalInteractionEvent event) {
        // Early return if bot is not ready (update/restart in progress)
        if (!Bot.isReady && !DbHealth.shouldAnswerWhileNotReady()) {
            return;
        }
        if (DbHealth.rejectIfUnhealthy(event)) {
            return;
        }
        DbHealth.watchInteraction(event);
        
        Log.logEntry(getClass().getSimpleName(), "onModalInteraction", "modalId=" + event.getModalId());
        try {
            Log.debugWithContext("Delegating to componentInteractionHandler.handle", "onModalInteraction");
            componentInteractionHandler.handle(event);
        } catch (CommandFailedExecutionException | CommandDoesNotExistException e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            if (!event.isAcknowledged()) {
                event.reply("There was an error `" + e.getMessage() + "`! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue(null, error ->
                        Log.warn("Failed to send modal error reply | " + Log.context(event.getGuild(), event.getUser().getId())
                                + " modalId=" + event.getModalId() + " error=" + error.getMessage()));
            } else if (event.getHook() != null) {
                event.getHook().sendMessage("There was an error `" + e.getMessage() + "`! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue(null, error ->
                        Log.warn("Failed to send modal error followup | " + Log.context(event.getGuild(), event.getUser().getId())
                                + " modalId=" + event.getModalId() + " error=" + error.getMessage()));
            }
        } catch (Exception e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
            String userMessage = "There was an unexpected error! [Please report this issue](" + Bot.config.issuesURL + ")";
            if (!event.isAcknowledged()) {
                event.reply(userMessage).setEphemeral(true).queue(null, error ->
                        Log.warn("Failed to send modal unexpected-error reply | " + Log.context(event.getGuild(), event.getUser().getId())
                                + " modalId=" + event.getModalId() + " error=" + error.getMessage()));
            } else if (event.getHook() != null) {
                event.getHook().sendMessage(userMessage).setEphemeral(true).queue(null, error ->
                        Log.warn("Failed to send modal unexpected-error followup | " + Log.context(event.getGuild(), event.getUser().getId())
                                + " modalId=" + event.getModalId() + " error=" + error.getMessage()));
            }
        }
        Log.logExit(getClass().getSimpleName(), "onModalInteraction", null);
    }

    /**
     * Handles the auto complete interaction event for commands. It generates and sends the available command choices
     * based on the user's input.
     *
     * @param event the CommandAutoCompleteInteractionEvent representing the interaction event
     */
    @Override
    public void onCommandAutoCompleteInteraction(@NotNull CommandAutoCompleteInteractionEvent event) {
        if (!DbHealth.isHealthy()) {
            event.replyChoices(java.util.List.of()).queue(ok -> {}, err -> {});
            return;
        }
        Log.logEntry(getClass().getSimpleName(), "onCommandAutoCompleteInteraction", "event=" + event.getFullCommandName());
        try {
            Log.debugWithContext("Processing autocomplete for command", "onCommandAutoCompleteInteraction");
            if (event.getName().equals("help") && event.getFocusedOption().getName().equals("command")) {
                List<Command.Choice> options = Stream.of(slashCommandHandler.getCommandNames())
                        .filter(word -> word.startsWith(event.getFocusedOption().getValue()))
                        .map(word -> new Command.Choice(word, word))
                        .collect(Collectors.toList());
                Log.logVar("autocompleteOptions", options, "onCommandAutoCompleteInteraction");
                event.replyChoices(options).queue();
                return;
            }
            if ("roster timeline".equals(event.getFullCommandName())
                    && "roster".equals(event.getFocusedOption().getName())) {
                String search = event.getFocusedOption().getValue() == null
                        ? ""
                        : event.getFocusedOption().getValue().trim().toLowerCase();
                List<Command.Choice> options = DBUtils.findRostersByServer(event.getGuild().getId()).stream()
                        .filter(dev.coolbot.bot.interactions.commands.roster.RosterTimelineCommand::isEligibleLiveRoster)
                        .filter(roster -> search.isEmpty() || String.valueOf(roster.getName()).toLowerCase().contains(search))
                        .limit(25)
                        .map(roster -> new Command.Choice(roster.getName(), roster.getSnowflakeID()))
                        .collect(Collectors.toList());
                event.replyChoices(options).queue();
                return;
            }
            GuildConfig guildConfig = GuildsUtils.findGuildByID(event.getGuild().getId());

            if (event.getFullCommandName().contains("tag") || event.getFullCommandName().equals("t") && event.getFocusedOption().getName().equals("name")) {
                List<Command.Choice> options = Stream.of(guildConfig.get24Tags())
                        .filter(word -> word.startsWith(event.getFocusedOption().getValue()))
                        .map(word -> new Command.Choice(word, word))
                        .collect(Collectors.toList());
                Log.logVar("tagAutocompleteOptions", options, "onCommandAutoCompleteInteraction");
                event.replyChoices(options).queue();
            }
            UserConfig userConfig = findUserByID(event.getUser().getId());
            if (event.getFullCommandName().contains("todos remove") || event.getFullCommandName().equals("todo") && event.getFocusedOption().getName().equals("name")) {
                List<Command.Choice> options = Stream.of(userConfig.get24Todos())
                        .filter(word -> word.startsWith(event.getFocusedOption().getValue()))
                        .map(word -> new Command.Choice(word, word))
                        .collect(Collectors.toList());
                Log.logVar("todoAutocompleteOptions", options, "onCommandAutoCompleteInteraction");
                event.replyChoices(options).queue();
            }
            if (event.getFullCommandName().contains("time at") || event.getFullCommandName().equals("time at") && event.getFocusedOption().getName().equals("timezone")) {
                List<Command.Choice> options = Stream.of(timezoneIds())
                        .filter(word -> word.toLowerCase().startsWith(event.getFocusedOption().getValue().toLowerCase()))
                        .map(word -> new Command.Choice(word, word))
                        .limit(25)
                        .collect(Collectors.toList());
                Log.logVar("timezoneAutocompleteOptions", options, "onCommandAutoCompleteInteraction");
                event.replyChoices(options).queue();
            }
            if (event.getFullCommandName().equals("timezone") && event.getFocusedOption().getName().equals("timezone")) {
                String value = event.getFocusedOption().getValue();
                String search = (value != null ? value : "").trim().toLowerCase();
                List<Command.Choice> options = new ArrayList<>();
                options.add(new Command.Choice("Clear timezone", TimezoneList.CLEAR_VALUE));
                Stream.of(timezoneIds())
                        .filter(word -> search.isEmpty() || word.toLowerCase().contains(search))
                        .map(word -> new Command.Choice(word, word))
                        .limit(24)
                        .forEach(options::add);
                if (options.size() > 25) options = options.subList(0, 25);
                Log.logVar("timezoneCommandAutocompleteOptions", options, "onCommandAutoCompleteInteraction");
                event.replyChoices(options).queue();
            }
            if (event.getFullCommandName().contains("roster") && event.getFocusedOption().getName().equals("role")) {
                try{
                    Optional<Roster> rosterByID = DBUtils.findRosterByID(event.getOption("rosterid").getAsString());
                    if(rosterByID.isEmpty()){
                        event.replyChoices(List.of()).queue();
                        return;
                    }
                    List<Command.Choice> options = new ArrayList<>();
                    Roster roster = rosterByID.get();
                    for (String s : roster.getRoles().keySet()) {
                        Roster.RosterRole role = roster.getRoles().get(s);
                        options.add(new Command.Choice(role.getRoleName(), role.getId()));
                    }
                    if(options.size() > 24){
                        options = options.subList(0, 24);
                    }
                    Log.logVar("rosterRoleAutocompleteOptions", options, "onCommandAutoCompleteInteraction");
                    event.replyChoices(options).queue();
                } catch (Exception e){
                    Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
                }

            }

            // KB article command autocomplete (slug) only articles the user can view
            if (event.getFullCommandName().equals("kb article") && event.getFocusedOption().getName().equals("slug") && event.getGuild() != null && event.getMember() != null) {
                String guildId = event.getGuild().getId();
                String value = event.getFocusedOption().getValue();
                String search = (value != null ? value : "").trim().toLowerCase();
                // List all non-deleted (editors see drafts too; canViewArticle filters by role)
                List<Document> articles = GuildKbArticleUtils.list(guildId, true, false);
                List<Command.Choice> options = articles.stream()
                    .filter(doc -> KbViewPermissionUtil.canViewArticle(event.getMember(), event.getGuild(), doc))
                    .filter(doc -> {
                        String slug = doc.getString("slug");
                        String title = doc.getString("title");
                        if (slug == null && title == null) return false;
                        return search.isEmpty()
                            || (slug != null && slug.toLowerCase().contains(search))
                            || (title != null && title.toLowerCase().contains(search));
                    })
                    .limit(25)
                    .map(doc -> {
                        String slug = doc.getString("slug");
                        String title = doc.getString("title");
                        if (slug == null) slug = "";
                        String name = (title != null && !title.isBlank() ? title : slug);
                        if (name.length() > 100) name = name.substring(0, 97) + "...";
                        return new Command.Choice(name, slug);
                    })
                    .collect(Collectors.toList());
                Log.logVar("kbArticleAutocompleteOptions", options, "onCommandAutoCompleteInteraction");
                event.replyChoices(options).queue();
            }
            
            // AI chat command autocomplete
            if (event.getFullCommandName().equals("ai chat2")) {
                String guildId = event.getGuild().getId();
                AIModelService modelService = new AIModelService();
                
                if (event.getFocusedOption().getName().equals("model")) {
                    List<dev.coolbot.bot.db.objects.GuildAIConfig.AIModel> availableModels = modelService.getAvailableModels(guildId);
                    List<Command.Choice> options = availableModels.stream()
                        .filter(model -> model.id.toLowerCase().contains(event.getFocusedOption().getValue().toLowerCase()))
                        .limit(25)
                        .map(model -> new Command.Choice(model.id + " - " + model.displayName, model.id))
                        .collect(Collectors.toList());
                    event.replyChoices(options).queue();
                } else if (event.getFocusedOption().getName().equals("system_prompt")) {
                    Map<String, String> availablePrompts = modelService.getAllPrompts(guildId);
                    List<Command.Choice> options = availablePrompts.entrySet().stream()
                        .filter(entry -> entry.getKey().toLowerCase().contains(event.getFocusedOption().getValue().toLowerCase()))
                        .limit(25)
                        .map(entry -> new Command.Choice(entry.getKey(), entry.getKey()))
                        .collect(Collectors.toList());
                    event.replyChoices(options).queue();
                }
            }
            
        } catch (Exception e) {
            Log.logStackTrace(e, event.getGuild(), getClass().getSimpleName());
        }
        Log.logExit(getClass().getSimpleName(), "onCommandAutoCompleteInteraction", null);
    }




}
