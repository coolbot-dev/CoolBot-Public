package dev.coolbot.bot.interactions.commands.handler;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.game.*;
import dev.coolbot.bot.interactions.commands.game.starcitizen.*;
import dev.coolbot.bot.interactions.commands.general.*;
import dev.coolbot.bot.interactions.commands.guild.*;
import dev.coolbot.bot.interactions.commands.owner.*;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.workflow.WorkflowExecutor;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.managers.workflow.WorkflowErrorHandler;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.NamedThreadPoolExecutor;
import dev.coolbot.bot.utils.exceptions.CommandDoesNotExistException;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.IntegrationType;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData;
import net.dv8tion.jda.internal.interactions.CommandDataImpl;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static dev.coolbot.bot.db.dbutils.GuildsUtils.findGuildByID;

/**
 * The HybridCommandHandler class is responsible for managing commands, subcommands, and their execution.
 */
public class HybridCommandHandler {

    public static final BlockingQueue<Runnable> commandQueue = new ArrayBlockingQueue<Runnable>(200);
    private static final ThreadPoolExecutor executor = new NamedThreadPoolExecutor(4, 8, 100, TimeUnit.SECONDS, "CommandThread");
    private final List<CommandBase> commands = new ArrayList<>();
    List<SlashCommandData> slashCommands = new ArrayList<>();
    Map<CommandBase, List<CommandBase>> subCommands = new HashMap<>();
    Map<CommandBase, Map<String, List<CommandBase>>> groupedSubCommands = new HashMap<>();
    Map<String, List<SubcommandData>> guildSubcommands = new HashMap<>();
    Map<String, List<SubcommandData>> ownerSubcommands = new HashMap<>();


    GenericBaseCommand bot = new GenericBaseCommand("bot");
    GenericBaseCommand rr = new GenericBaseCommand("rr", "Guild");
    GenericBaseCommand uno = new GenericBaseCommand("uno", "Game");
    GenericBaseCommand time = new GenericBaseCommand("time", null, IntegrationType.ALL);
    GenericBaseCommand todos = new GenericBaseCommand("todos");
    GenericBaseCommand guilddata = new GenericBaseCommand("guilddata", "Guild");

    /**
     * A class that represents a command handler for hybrid commands.
     */
    public HybridCommandHandler() {


        Log.logEntry(getClass().getSimpleName(), "<init>");

        addCommand(new PingCommand());
        addCommand(new RemindCommand());
        addCommand(new InviteCommand());
        addCommand(new WhoisCommand());
        addCommand(new RoleStatCommand());

        addCommand(new HelpSlashCommand(this));
        addCommand(new GuildInfoCommand());
        if (Bot.config.isPublicOnInternet) {
            addCommand(new ResetTOTPCommand());
        }
        addCommand(new UptimeCommand(), bot);
        addCommand(new BotVersionCommand(), bot);
        addCommand(new BotInfoCommand(), bot);
        addCommand(new MessageHistoryCommand());
        addCommand(new UrabanCommand());
        addCommand(new SCExecHangarCommand());
        addCommand(new SCExecHangarPersistentCommand());
        addCommand(new SCCompboardCommand());
        addCommand(new SCRemoveCompboardCommand());

        addCommand(new SpinCommand());
        addCommand(new RandomListCommand());
        addCommand(new MoveAllCommand());

        addCommand(new QuoteCommand());
        addCommand(new UnoStartCommand(), uno);
        addCommand(new UnoJoinCommand(), uno);
        addCommand(new UnoCreateCommand(), uno);
        addCommand(new UnoEndCommand(), uno);
        
        // GAMBLING COMMANDS - Now moved to guild-specific (see GuildManager.addGuildSpecificCommands)
        addCommand(new VoteStartCommand());
        addCommand(new TimeInCommand(), time);
        addCommand(new TimeAtCommand(), time);
        addCommand(new dev.coolbot.bot.interactions.commands.general.TimezoneCommand());
        addCommand(new TodosAddCommand(), todos);
        addCommand(new TodosRemoveCommand(), todos);
        addCommand(new TodosCompleteCommand(), todos);
        addCommand(new TodoCommand());
        addCommand(new AvatarCommand());

        // AUDIO


        // TICKETS






        // GUILD
        addCommand(new PurgeCommand());
        addCommand(new ChannelDeleteCommand(), GenericBaseCommand.of("channel", "Guild"));
        addGuildCommand(new GuildPrefixCommand());
        addGuildCommand(new GuildSyncInfoCommand(), "sync");
        addGuildCommand(new GuildSyncOpenCommand(), "sync");
        addGuildCommand(new GuildSyncFollowCommand(), "sync");
        addGuildCommand(new GuildSyncCloseCommand(), "sync");
        addGuildCommand(new GuildSyncUnfollowCommand(), "sync");
        addGuildCommand(new GuildTokenRegisterCommand(), "token");
        addGuildCommand(new GuildTokenUnregisterCommand(), "token");
        addGuildCommand(new GuildTokenViewCommand(), "token");
        addGuildCommand(new GuildTokenListCommand(), "token");
        addGuildCommand(new HealthCheckCommand());
        addGuildCommand(new GuildUpdateCommandsCommand());
        addCommand(new GuildDataExportCommand(), guilddata);
        addCommand(new RRAddCommand(), rr);
        addCommand(new RRRemoveCommand(), rr);
        addCommand(new AltsCommand());
        addCommand(new ArchiveChannelCommand());

        // AI


        // OWNER

        addOwnerCommand(new TestCommand());
        addOwnerCommand(new EvalCommand());
        addOwnerCommand(new ShutdownCommand());
        addOwnerCommand(new RestartCommand());
        addOwnerCommand(new BalanceAdjustCommand());
        addOwnerCommand(new BotUpdateCommand());
        addOwnerCommand(new DelMsgCommand());
        addOwnerCommand(new TokenCreateCommand(), "token");
        addOwnerCommand(new TokenGrantCommand(), "token");
        addOwnerCommand(new TokenRevokeCommand(), "token");
        addOwnerCommand(new TokenMaxUsesCommand(), "token");
        addOwnerCommand(new TokenEnabledCommand(), "token");
        addOwnerCommand(new TokenViewCommand(), "token");
        addOwnerCommand(new FNUpdateForceCommand());
        addOwnerCommand(new LinkTimelineToRosterCommand());
        addOwnerCommand(new MigrateTentativeRolesCommand());
        addOwnerCommand(new TestRecurringRosterCommand());
        addCommand(new BotVarSetCommand());
        finalizeOwnerCommands();
        finalizeGuildCommands();
        finalizeSubCommands();


        Bot.globalInteractionsManager.globalInteractionsData.addAll(slashCommands);


        Log.logEntry(getClass().getSimpleName(), "HybridCommandHandler", "Slash command initialization complete, added " + slashCommands.size() + " commands");
    }



    public void finalizeGuildCommands() {
        List<SubcommandGroupData> groupData = new ArrayList<>();
        List<SubcommandData> subData = new ArrayList<>();
        for (Map.Entry<String, List<SubcommandData>> entry : guildSubcommands.entrySet()) {
            if (entry.getKey().equals("base")) {
                subData.addAll(entry.getValue());
            } else {
                groupData.add(new SubcommandGroupData(entry.getKey(), entry.getKey() + " group")
                        .addSubcommands(entry.getValue()));
            }
        }
        slashCommands.add(new CommandDataImpl("guild", "Guild related commands, for users with MANAGE_SERVER")
                .addSubcommandGroups(groupData)
                .addSubcommands(subData)
                .setIntegrationTypes(IntegrationType.GUILD_INSTALL)
                .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER, Permission.ADMINISTRATOR)));
    }

    /**
     * Finalizes the owner commands by adding them to the slashCommands list.
     * The owner commands are added to the global slash command list used by the bot.
     * The method retrieves the owner subcommands from the ownerSubcommands field,
     * creates SubcommandGroupData and SubcommandData objects, and adds them to the
     * groupData and subData lists respectively. The final CommandDataImpl object is
     * created with the command name "owner" and description "Commands for the bot owner",
     * and it is added to the slashCommands list using the addSubcommandGroups and addSubcommands methods.
     * The CommandDataImpl object is set to be available in all guilds (setGuildOnly(false))
     * and to have the default permissions enabled (setDefaultPermissions(DefaultMemberPermissions.ENABLED)).
     *
     * @see SubcommandGroupData
     * @see SubcommandData
     * @see CommandDataImpl
     * @see DefaultMemberPermissions
     */
    public void finalizeOwnerCommands() {
        List<SubcommandGroupData> groupData = new ArrayList<>();
        List<SubcommandData> subData = new ArrayList<>();
        for (Map.Entry<String, List<SubcommandData>> entry : ownerSubcommands.entrySet()) {
            if (entry.getKey().equals("base")) {
                subData.addAll(entry.getValue());
            } else {
                groupData.add(new SubcommandGroupData(entry.getKey(), entry.getKey() + " group")
                        .addSubcommands(entry.getValue()));
            }
        }
        slashCommands.add(new CommandDataImpl("owner", "Commands for the bot owner")
                .addSubcommandGroups(groupData)
                .addSubcommands(subData)
                .setIntegrationTypes(IntegrationType.GUILD_INSTALL)
                .setDefaultPermissions(DefaultMemberPermissions.ENABLED));
    }


    /**
     * Adds a guild command to the command handler.
     *
     * @param cmd          the command to add
     * @param subGroupName the name of the subcommand group to add the command to
     */
    public void addGuildCommand(CommandBase cmd, String subGroupName) {
        List<SubcommandData> subcommandData = guildSubcommands.get(subGroupName);
        if (subcommandData == null) {
            subcommandData = new ArrayList<>();
        }
        subcommandData.add(new SubcommandData(cmd.getLastName(), cmd.getShortHelp()).addOptions(cmd.getOptions()));
        commands.add(cmd);
        guildSubcommands.put(subGroupName, subcommandData);
    }

    /**
     * Adds a guild command to the command handler.
     *
     * @param cmd the command to add
     */
    public void addGuildCommand(CommandBase cmd) {
        addGuildCommand(cmd, "base");
    }

    /**
     * Adds an owner command to the command handler for a specific subcommand group.
     *
     * @param cmd          the command to add
     * @param subGroupName the name of the subcommand group to add the command to
     * @throws NullPointerException if cmd is null
     */
    public void addOwnerCommand(CommandBase cmd, String subGroupName) {
        List<SubcommandData> subcommandData = ownerSubcommands.get(subGroupName);
        if (subcommandData == null) {
            subcommandData = new ArrayList<>();
        }
        subcommandData.add(new SubcommandData(cmd.getLastName(), cmd.getShortHelp()).addOptions(cmd.getOptions()));
        commands.add(cmd);
        ownerSubcommands.put(subGroupName, subcommandData);
    }

    /**
     * Adds an owner command to the command handler for a specific subcommand group.
     *
     * @param cmd the command to add
     * @param cmd the command to add
     * @throws NullPointerException if cmd is null
     */
    public void addOwnerCommand(CommandBase cmd) {
        addOwnerCommand(cmd, "base");
    }


    /**
     * Adds a command to the command handler.
     *
     * @param cmd the command to add
     */
    private void addCommand(CommandBase cmd) {
        boolean nameFound = this.commands.stream().anyMatch((it) -> it.getName().equalsIgnoreCase(cmd.getName()));

        if (nameFound) {
            throw new IllegalArgumentException("A command with this name already exists!");
        }
        commands.add(cmd);
        slashCommands.add(new CommandDataImpl(cmd.getLastName(), cmd.getShortHelp())
                .addOptions(cmd.getOptions())
                .setIntegrationTypes(cmd.getintegrationTypes())
                .setDefaultPermissions(cmd.getPerms()));
    }

    /**
     * Adds a command to the command handler. This method adds the command to the "commands" list.
     * If the "subOf" parameter is provided, it also adds the command to the corresponding list in the "subCommands" map.
     *
     * @param cmd   the command to add
     * @param subOf the parent command for grouping subcommands (optional)
     */
    private void addCommand(CommandBase cmd, CommandBase subOf) {
        commands.add(cmd);
        List<CommandBase> commandBases = subCommands.computeIfAbsent(subOf, ignored -> new ArrayList<>());
        commandBases.add(cmd);
        subCommands.put(subOf, commandBases);
    }

    private void addCommand(CommandBase cmd, CommandBase subOf, String subGroupName) {
        commands.add(cmd);
        Map<String, List<CommandBase>> groupMap = groupedSubCommands.computeIfAbsent(subOf, ignored -> new HashMap<>());
        List<CommandBase> grouped = groupMap.computeIfAbsent(subGroupName, ignored -> new ArrayList<>());
        grouped.add(cmd);
    }

    /**
     * Finalizes the subcommands by adding them to the slashCommands list.
     */
    private void finalizeSubCommands() {
        Set<CommandBase> bases = new LinkedHashSet<>();
        bases.addAll(subCommands.keySet());
        bases.addAll(groupedSubCommands.keySet());
        for (CommandBase base : bases) {
            Map<String, List<CommandBase>> groups = groupedSubCommands.get(base);
            if (groups != null && !groups.isEmpty()) {
                List<SubcommandGroupData> groupData = new ArrayList<>();
                for (Map.Entry<String, List<CommandBase>> entry : groups.entrySet()) {
                    List<SubcommandData> grouped = new ArrayList<>();
                    for (CommandBase cmd : entry.getValue()) {
                        grouped.add(new SubcommandData(cmd.getLastName(), cmd.getShortHelp())
                                .addOptions(cmd.getOptions()));
                    }
                    groupData.add(new SubcommandGroupData(entry.getKey(), entry.getKey() + " commands")
                            .addSubcommands(grouped));
                }
                slashCommands.add(new CommandDataImpl(base.getName(), base.getShortHelp())
                        .addSubcommandGroups(groupData)
                        .setDefaultPermissions(base.getPerms())
                        .setIntegrationTypes(base.getintegrationTypes()));
                continue;
            }

            List<SubcommandData> cmdList = new ArrayList<>();
            for (CommandBase cmd : subCommands.getOrDefault(base, List.of())) {
                cmdList.add(new SubcommandData(cmd.getLastName(), cmd.getShortHelp())
                        .addOptions(cmd.getOptions()));
            }
            slashCommands.add(new CommandDataImpl(base.getName(), base.getShortHelp())
                    .addSubcommands(cmdList)
                    .setDefaultPermissions(base.getPerms())
                    .setIntegrationTypes(base.getintegrationTypes()));
        }
    }

    /**
     * Retrieves the CommandBase object with the given name.
     *
     * @param name the name of the command
     * @return the CommandBase object with the given name, or null if not found
     */
    @Nullable
    public CommandBase getCommand(String name,  Guild guild) {

        for (CommandBase cmd : this.commands) {
            boolean thisCommand = name.equals(cmd.getName());
            if (thisCommand) {
                return cmd;
            }
        }
        if(guild == null){
            return null;
        }
        GuildManager guildManager = Bot.guildManagers.get(guild.getId());
        if (guildManager == null) {
            return null;
        }
        List<CommandBase> guildCommands = guildManager.getCommands();
        for (CommandBase cmd : guildCommands) {
            String cmdName = cmd.getName();
            boolean thisCommand = cmdName.equals(name);

            if (thisCommand) {
                return cmd;
            }
        }

        return null;
    }


    public List<CommandBase> getCommands() {
        return commands;
    }

    /**
     * Handles a slash command interaction event.
     *
     * @param event the SlashCommandInteractionEvent representing the interaction event
     * @throws CommandFailedExecutionException if the command fails to execute
     * @throws CommandDoesNotExistException    if the command does not exist
     */
    public void handle(SlashCommandInteractionEvent event) throws CommandFailedExecutionException, CommandDoesNotExistException {
        CommandBase cmd;


        cmd = this.getCommand(event.getFullCommandName(), event.getGuild());
        boolean isFromGuild = event.getIntegrationOwners().isGuildIntegration() && event.getGuild() != null;

        GuildConfig guildConfig = null;
        if (isFromGuild) {
            guildConfig = findGuildByID(event.getGuild().getId());
        }
        if (cmd == null) {
            // Check for workflows first (new system)
            if (isFromGuild && event.getGuild() != null) {
                GuildManager guildManager = Bot.guildManagers.get(event.getGuild().getId());
                if (guildManager != null) {
                    dev.coolbot.bot.db.objects.Workflow workflow = guildManager.getWorkflowByName(event.getName());
                    if (workflow != null && workflow.isActive() && 
                        workflow.getType() == dev.coolbot.bot.db.objects.Workflow.WorkflowType.SLASH_COMMAND) {
                        executeWorkflow(workflow, event, guildManager);
                        return;
                    }
                }
            }

            throw new CommandDoesNotExistException();
        }


        if (cmd.isGuildCommand() && !event.getIntegrationOwners().isGuildIntegration()) {
            event.reply("This command only works in a guild!").setEphemeral(true).queue();
            return;
        }


        if (cmd.category().equals("Warframe") && (guildConfig == null || !guildConfig.isWarframe())) {
            event.reply("Warframe commands are disabled in this server!").setEphemeral(true).queue();
        } else if (cmd.category().equals("Guild") && !event.getMember().hasPermission(Permission.MANAGE_SERVER)) {
            event.reply("You do not have the required permissions to run this command!").setEphemeral(true).queue();
        } else if (cmd.category().equals("Owner") && !event.getUser().getId().equals(Bot.config.getOwnerID())) {
            event.reply("Only the bot owner can run this command!").setEphemeral(true).queue();
        } else {
            SlashCommandContext ctx = new SlashCommandContext(event);

            try {

                if (executor.getQueue().isEmpty()) {
                    Log.format(LogLevel.INFO, "CommandQueue is empty, executing %s now!", cmd.getName());
                } else {
                    Log.format( LogLevel.INFO, "Scheduling command %s for execution", cmd.getName());
                }
                executor.execute(cmd.withContext(ctx));
            } catch (Exception ex) {
                Log.logStackTrace(ex);
                event.reply("The command failed execution! [Please report this issue](" + Bot.config.issuesURL + ")").setEphemeral(true).queue();
            }

        }
    }

    /**
     * Retrieves an array of command names from the command handler.
     *
     * @return an array of command names
     */
    public String[] getCommandNames() {
        List<String> list = new ArrayList<>();
        int i = 0;
        for (CommandBase command : commands) {
            i++;
            list.add(command.getName());
            if (i > 24) {
                break;
            }
        }

        return list.toArray(new String[0]);
    }

    /**
     * Returns full slash command names (e.g. "help", "roster list", "gpt") for use by the AI
     * so it only suggests commands that actually exist. Includes subcommands as "parent sub".
     */
    public List<String> getFullCommandNames() {
        List<String> out = new ArrayList<>();
        Set<CommandBase> fromSubs = new HashSet<>();
        for (Map.Entry<CommandBase, List<CommandBase>> e : subCommands.entrySet()) {
            CommandBase parent = e.getKey();
            String parentName = parent != null ? parent.getName() : null;
            if (parentName == null || parentName.isBlank()) continue;
            for (CommandBase sub : e.getValue()) {
                if (sub != null) {
                    fromSubs.add(sub);
                    String subName = sub.getLastName();
                    out.add(parentName + (subName != null && !subName.isBlank() ? " " + subName : ""));
                }
            }
        }
        for (CommandBase cmd : commands) {
            if (cmd != null && !fromSubs.contains(cmd)) {
                String name = cmd.getName();
                if (name != null && !name.isBlank()) out.add(name);
            }
        }
        return out;
    }



    /**
     * Executes a workflow.
     */
    private void executeWorkflow(Workflow workflow, SlashCommandInteractionEvent event, GuildManager guildManager) {
        try {
            Log.debug("Executing workflow: " + workflow.getName());
            
            // Check required roles
            if (!workflow.getRequiredRoles().isEmpty()) {
                boolean hasRequiredRole = false;
                if (event.getMember() != null) {
                    for (String roleId : workflow.getRequiredRoles()) {
                        if (event.getMember().getRoles().stream().anyMatch(r -> r.getId().equals(roleId))) {
                            hasRequiredRole = true;
                            break;
                        }
                    }
                }
                if (!hasRequiredRole) {
                    event.reply("You do not have the required role to execute this workflow.").setEphemeral(true).queue();
                    return;
                }
            }
            
            // Create execution context (loads global variables automatically)
            WorkflowExecutionContext context = WorkflowExecutionContext.create(event, workflow, guildManager);
            
            // Execute workflow
            WorkflowExecutor executor = new WorkflowExecutor();
            executor.execute(workflow, context);
            
            // Send error reply if workflow failed and no reply was sent
            if (context.hasError() && !context.isReplySent()) {
                WorkflowErrorHandler.sendErrorReplyIfNeeded(context);
            }
            
            Log.debug("Workflow execution completed: " + workflow.getName());
        } catch (Exception e) {
            Log.error("Error executing workflow: " + workflow.getName(), e);
            String details = e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage().trim() : "Unexpected workflow execution error";
            String userMessage = "Workflow execution failed: " + details;
            if (!event.isAcknowledged()) {
                event.reply(userMessage).setEphemeral(true).queue();
            } else {
                event.getHook().sendMessage(userMessage).setEphemeral(true).queue();
            }
        }
    }

}
