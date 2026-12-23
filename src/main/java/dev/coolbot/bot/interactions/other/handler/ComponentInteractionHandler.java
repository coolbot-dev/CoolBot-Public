package dev.coolbot.bot.interactions.other.handler;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.objects.Workflow;
import dev.coolbot.bot.interactions.other.*;
import dev.coolbot.bot.interactions.other.button.*;
import dev.coolbot.bot.interactions.other.button.LocalizationApproveButton;
import dev.coolbot.bot.interactions.other.button.LocalizationDenyButton;
import dev.coolbot.bot.managers.GuildManager;
import dev.coolbot.bot.managers.workflow.WorkflowExecutor;
import dev.coolbot.bot.managers.workflow.WorkflowExecutionContext;
import dev.coolbot.bot.managers.workflow.WorkflowErrorHandler;
import dev.coolbot.bot.managers.workflow.WorkflowService;
import dev.coolbot.bot.utils.Log;
import dev.coolbot.bot.utils.LogLevel;
import dev.coolbot.bot.utils.exceptions.CommandDoesNotExistException;
import dev.coolbot.bot.utils.exceptions.CommandFailedExecutionException;
import net.dv8tion.jda.api.events.interaction.GenericInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.EntitySelectInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

public class ComponentInteractionHandler {

    private final List<IGenericComponentInteraction> interactions = new ArrayList<>();


    public ComponentInteractionHandler() {

        Log.log(LogLevel.INFO, "ComponentInteractionHandler Startup!");

        addInteraction(new EmbedDelete());
        addInteraction(new UnoPlay());
        addInteraction(new UnoTurn());
        addInteraction(new UnoStringSelect());
        addInteraction(new UnoWildButton());
        addInteraction(new FNWatch());
        addInteraction(new FNUnwatch());
        addInteraction(new WFNodeUnfollow());
        addInteraction(new WFNodeFollow());
        addInteraction(new WFTypeUnfollow());
        addInteraction(new WFMuteFissure());
        addInteraction(new WFMarketFollowItem());
        addInteraction(new WFMarketFollowItemModal());
        addInteraction(new WFMarketUnfollowItem());
        addInteraction(new TicketCreate());
        addInteraction(new LifecycleApplicationApproveButton());
        addInteraction(new LifecycleApplicationRejectButton());
        addInteraction(new SCCompBoardAdd());
        addInteraction(new SCCompBoardUse());
        addInteraction(new RosterCreationModal());
        addInteraction(new RosterStringSelect());
        addInteraction(new RosterEditModal());
        addInteraction(new SpinButton());
        addInteraction(new SpinClearButton());
        addInteraction(new RosterStartButton());
        addInteraction(new RosterEndButton());
        addInteraction(new RosterVCButton());
        addInteraction(new RosterStartModal());
        addInteraction(new RosterEndModal());
        addInteraction(new RosterDeleteButton());
        addInteraction(new RosterReminderToggleButton());
        addInteraction(new RosterOrganizerStartReminderMuteButton());
        addInteraction(new RosterFeedbackModal()); // Register modal BEFORE button to match first
        addInteraction(new RosterFeedbackButton());
        addInteraction(new RosterJoinButton());
        addInteraction(new RosterJoinModal());
        addInteraction(new RosterVoteSlotSelect());
        addInteraction(new RosterVoteTemplateSelect());
        addInteraction(new AIRequestInputModal()); // modal before button so modal submit matches first
        addInteraction(new AIRequestInputButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.AIRosterPublishButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RosterVoteHubButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RosterVoteBoardRefreshButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RosterAttendancePageButton());
        addInteraction(new RosterJoinVCGroupSSM());
        addInteraction(new RosterLeaveButton());
        addInteraction(new RosterSwapStatusButton());
        addInteraction(new dev.coolbot.bot.interactions.other.PollVoteSSM());
        addInteraction(new dev.coolbot.bot.interactions.other.button.PollCloseButton());
        addInteraction(new ExhangRefreshButton());
        addInteraction(new ExhangRemindToggleButton());
        addInteraction(new ExhangRemindButton());
        addInteraction(new LocalizationApproveButton());
        addInteraction(new LocalizationDenyButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RsiVerifyButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RsiVerifyModalHandler());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RsiCompareApproveButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.OwnerUpdateConfirmButton());

        // ComponentsV2 INTERACTIONS
        addInteraction(new ComponentsV2ButtonHandler());
        addInteraction(new ComponentsV2EntitySelectHandler());
        addInteraction(new ComponentsV2StringSelectHandler());
        
        // GAMBLING INTERACTIONS
        addInteraction(new dev.coolbot.bot.interactions.other.button.BlackjackHitButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.BlackjackStandButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.BlackjackDoubleButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.BlackjackPlayAgainButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RouletteSpinButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.SlotsSpinButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.CoinflipFlipButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.CoinflipPlayAgainButton());
        addInteraction(new dev.coolbot.bot.interactions.other.RouletteStringSelect());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RouletteNumberButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RouletteNumberRangeButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RouletteBackButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RoulettePlayAgainButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.UnoJoinButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.UnoStartButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RandomListJoinButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RandomListLeaveButton());
        addInteraction(new dev.coolbot.bot.interactions.other.button.RandomListStartButton());


    }


    private void addInteraction(IGenericComponentInteraction cmd) {
        interactions.add(cmd);
    }


    @Nullable
    public IGenericComponentInteraction getInteraction(String name) {
        // Find the longest matching interaction name to prefer more specific matches
        // (e.g., "roster_join_modal" should match before "roster_join")
        IGenericComponentInteraction bestMatch = null;
        int bestMatchLength = 0;
        
        for (IGenericComponentInteraction cmd : this.interactions) {
            String cmdName = cmd.getName();
            if (name.startsWith(cmdName)) {
                // Prefer longer matches (more specific)
                if (cmdName.length() > bestMatchLength) {
                    bestMatch = cmd;
                    bestMatchLength = cmdName.length();
                }
            }
        }

        return bestMatch;
    }

    public List<IGenericComponentInteraction> getInteractions() {
        return interactions;
    }

    public void handle(GenericInteractionCreateEvent event) throws CommandFailedExecutionException, CommandDoesNotExistException {
        // Early return if bot is not ready (update/restart in progress)
        if (!dev.coolbot.bot.Bot.isReady) {
            return;
        }
        
        GenericInteractionContext ctx = null;


        if (event instanceof GenericComponentInteractionCreateEvent componentEvent) {
            String componentId = componentEvent.getComponentId();
            
            // Check for workflow interactions first (format: "workflow:{snowflakeID}")
            if (componentId != null && componentId.startsWith("workflow:")) {
                handleWorkflowInteraction(componentEvent, componentId);
                return;
            }
            
            IGenericComponentInteraction baseInteraction = getInteraction(componentId);
            if (componentId.startsWith("bep") || componentId.startsWith("music_sel") || componentId.startsWith("enable") || componentId.startsWith("disable")) {
                return;
            }
            if (baseInteraction == null) {
                throw new CommandDoesNotExistException(String.format("Interaction %s does not exist!", componentId));
            }


            if (componentEvent instanceof ButtonInteractionEvent btnEvent) {
                // Check if this is actually a button interaction (not entity select handler matched by prefix)
                if (!(baseInteraction instanceof IButtonInteraction)) {
                    // Try to find a more specific button handler
                    // This handles cases where entity select handler matches "componentsv2_es_btn_" buttons
                    if (componentId.startsWith("componentsv2_es_btn_")) {
                        // Find the button handler instead
                        IGenericComponentInteraction buttonHandler = getInteraction("componentsv2_btn");
                        if (buttonHandler instanceof IButtonInteraction) {
                            baseInteraction = buttonHandler;
                        } else {
                            throw new CommandDoesNotExistException(String.format("Button interaction handler not found for %s", componentId));
                        }
                    } else {
                        throw new ClassCastException(String.format("Interaction %s is not a button interaction", componentId));
                    }
                }
                
                IButtonInteraction interaction = (IButtonInteraction) baseInteraction;
                ctx = new ButtonInteractionContext(btnEvent);
                if (interaction.canDefer()) {
                    if(componentId.startsWith("sc_") || componentId.startsWith("exhang") || 
                       componentId.startsWith("roulette:number") || componentId.startsWith("roulette:back") ||
                       componentId.startsWith("roulette:numberrange") ||
                       componentId.startsWith("roster_attendance_page:")){
                        componentEvent.deferEdit().queue(null, error ->
                                Log.warn("Failed to defer component edit | " + Log.context(componentEvent.getGuild(), componentEvent.getUser().getId())
                                        + " componentId=" + componentId
                                        + " error=" + error.getMessage()));
                    } else {
                        componentEvent.deferReply().setEphemeral(true).queue(null, error ->
                                Log.warn("Failed to defer component reply | " + Log.context(componentEvent.getGuild(), componentEvent.getUser().getId())
                                        + " componentId=" + componentId
                                        + " error=" + error.getMessage()));
                    }

                }
                interaction.handle((ButtonInteractionContext) ctx);

            } else if (componentEvent instanceof StringSelectInteractionEvent ssiEvent) {
                // Check if this is actually a string select interaction (not entity select handler matched by prefix)
                if (!(baseInteraction instanceof ISSMInteraction)) {
                    // Try to find a string select handler
                    // This handles cases where entity select handler matches "componentsv2_es_" string selects
                    if (componentId.startsWith("componentsv2_es_")) {
                        // Search for ComponentsV2StringSelectHandler specifically
                        IGenericComponentInteraction stringSelectHandler = null;
                        for (IGenericComponentInteraction inter : interactions) {
                            if (inter instanceof ISSMInteraction && 
                                inter.getClass().getSimpleName().equals("ComponentsV2StringSelectHandler") &&
                                inter.getName().equals("componentsv2_es")) {
                                stringSelectHandler = inter;
                                break;
                            }
                        }
                        if (stringSelectHandler != null) {
                            baseInteraction = stringSelectHandler;
                        } else {
                            throw new ClassCastException(String.format("String select interaction handler not found for %s", componentId));
                        }
                    } else {
                        throw new ClassCastException(String.format("Interaction %s is not a string select interaction", componentId));
                    }
                }
                
                ISSMInteraction interaction = (ISSMInteraction) baseInteraction;
                ctx = new SSMInteractionContext(ssiEvent);
                if (interaction.canDefer()) {
                    componentEvent.deferEdit().queue(null, error ->
                            Log.warn("Failed to defer string-select edit | " + Log.context(componentEvent.getGuild(), componentEvent.getUser().getId())
                                    + " componentId=" + componentId
                                    + " error=" + error.getMessage()));
                }

                interaction.handle((SSMInteractionContext) ctx);
            } else if (componentEvent instanceof EntitySelectInteractionEvent esiEvent) {
                IEntitySelectInteraction interaction = (IEntitySelectInteraction) baseInteraction;
                ctx = new EntitySelectInteractionContext(esiEvent);
                if (interaction.canDefer()) {
                    componentEvent.deferReply().setEphemeral(true).queue(null, error ->
                            Log.warn("Failed to defer entity-select reply | " + Log.context(componentEvent.getGuild(), componentEvent.getUser().getId())
                                    + " componentId=" + componentId
                                    + " error=" + error.getMessage()));
                }

                interaction.handle((EntitySelectInteractionContext) ctx);
            } else {
                componentEvent.reply(String.format("Interaction %s not found!", componentId)).queue();
            }
        } else if (event instanceof ModalInteractionEvent modalEvent) {
            String componentId = modalEvent.getModalId();
            IModalInteraction interaction = (IModalInteraction) getInteraction(componentId);


            if(componentId.equals("quote_create") || componentId.startsWith("tag")){
                return;
            }

            if (interaction == null) {
                throw new CommandDoesNotExistException(String.format("Interaction %s does not exist!", componentId));
            }



            // Check for workflow modals before default handler (format: "workflow:{snowflakeID}")
            String modalId = modalEvent.getModalId();
            if (modalId != null && modalId.startsWith("workflow:")) {
                handleWorkflowModal(modalEvent, modalId);
                return;
            }
            
            ctx = new ModalInteractionContext(modalEvent);
            interaction.handle((ModalInteractionContext) ctx);
        }


    }
    
    /**
     * Handles workflow interactions (buttons, selects).
     */
    private void handleWorkflowInteraction(GenericComponentInteractionCreateEvent componentEvent, String componentId) {
        try {
            // Parse workflow snowflakeID from componentId (format: "workflow:{snowflakeID}")
            String snowflakeID = componentId.substring("workflow:".length());
            
            if (componentEvent.getGuild() == null) {
                componentEvent.reply("Workflow interactions can only be used in a guild.").setEphemeral(true).queue();
                return;
            }
            
            GuildManager guildManager = Bot.guildManagers.get(componentEvent.getGuild().getId());
            if (guildManager == null) {
                componentEvent.reply("Guild manager not found.").setEphemeral(true).queue();
                return;
            }
            
            // Load workflow
            WorkflowService workflowService = new WorkflowService();
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            
            if (workflow == null || !workflow.isActive()) {
                componentEvent.reply("Workflow not found or inactive.").setEphemeral(true).queue();
                return;
            }
            
            // Check workflow type matches interaction type
            Workflow.WorkflowType expectedType = null;
            if (componentEvent instanceof ButtonInteractionEvent) {
                expectedType = Workflow.WorkflowType.BUTTON_HANDLER;
            } else if (componentEvent instanceof StringSelectInteractionEvent ||
                       componentEvent instanceof EntitySelectInteractionEvent) {
                expectedType = Workflow.WorkflowType.SELECT_HANDLER;
            }
            
            if (expectedType != null && workflow.getType() != expectedType) {
                componentEvent.reply("Workflow type mismatch.").setEphemeral(true).queue();
                return;
            }
            
            // Check required roles
            if (!workflow.getRequiredRoles().isEmpty() && componentEvent.getMember() != null) {
                boolean hasRequiredRole = workflow.getRequiredRoles().stream()
                    .anyMatch(roleId -> componentEvent.getMember().getRoles().stream()
                        .anyMatch(r -> r.getId().equals(roleId)));
                if (!hasRequiredRole) {
                    componentEvent.reply("You do not have the required role to execute this workflow.").setEphemeral(true).queue();
                    return;
                }
            }
            
            // Create execution context (loads global variables automatically)
            WorkflowExecutionContext context = WorkflowExecutionContext.create(componentEvent, workflow, guildManager);
            
            // Execute workflow
            WorkflowExecutor executor = new WorkflowExecutor();
            executor.execute(workflow, context);
            
            // Send error reply if workflow failed and no reply was sent
            if (context.hasError() && !context.isReplySent()) {
                WorkflowErrorHandler.sendErrorReplyIfNeeded(context);
            }
            
        } catch (Exception e) {
            Log.error("Error executing workflow interaction", e);
            if (!componentEvent.isAcknowledged()) {
                componentEvent.reply("An error occurred while executing the workflow.").setEphemeral(true).queue();
            } else if (componentEvent.getHook() != null) {
                componentEvent.getHook().sendMessage("An error occurred while executing the workflow.").setEphemeral(true).queue();
            }
        }
    }
    
    /**
     * Handles workflow modal interactions.
     */
    private void handleWorkflowModal(ModalInteractionEvent modalEvent, String modalId) {
        try {
            // Parse workflow snowflakeID from modalId (format: "workflow:{snowflakeID}")
            String snowflakeID = modalId.substring("workflow:".length());
            
            if (modalEvent.getGuild() == null) {
                modalEvent.reply("Workflow modals can only be used in a guild.").setEphemeral(true).queue();
                return;
            }
            
            GuildManager guildManager = Bot.guildManagers.get(modalEvent.getGuild().getId());
            if (guildManager == null) {
                modalEvent.reply("Guild manager not found.").setEphemeral(true).queue();
                return;
            }
            
            // Load workflow
            WorkflowService workflowService = new WorkflowService();
            Workflow workflow = workflowService.getWorkflow(snowflakeID);
            
            if (workflow == null || !workflow.isActive()) {
                modalEvent.reply("Workflow not found or inactive.").setEphemeral(true).queue();
                return;
            }
            
            if (workflow.getType() != Workflow.WorkflowType.MODAL_HANDLER) {
                modalEvent.reply("Workflow type mismatch.").setEphemeral(true).queue();
                return;
            }
            
            // Check required roles
            if (!workflow.getRequiredRoles().isEmpty() && modalEvent.getMember() != null) {
                boolean hasRequiredRole = workflow.getRequiredRoles().stream()
                    .anyMatch(roleId -> modalEvent.getMember().getRoles().stream()
                        .anyMatch(r -> r.getId().equals(roleId)));
                if (!hasRequiredRole) {
                    modalEvent.reply("You do not have the required role to execute this workflow.").setEphemeral(true).queue();
                    return;
                }
            }
            
            // Create execution context (loads global variables automatically)
            WorkflowExecutionContext context = WorkflowExecutionContext.create(modalEvent, workflow, guildManager);
            
            // Execute workflow
            WorkflowExecutor executor = new WorkflowExecutor();
            executor.execute(workflow, context);
            
            // Send error reply if workflow failed and no reply was sent
            if (context.hasError() && !context.isReplySent()) {
                WorkflowErrorHandler.sendErrorReplyIfNeeded(context);
            }
            
        } catch (Exception e) {
            Log.error("Error executing workflow modal", e);
            if (!modalEvent.isAcknowledged()) {
                modalEvent.reply("An error occurred while executing the workflow.").setEphemeral(true).queue();
            } else if (modalEvent.getHook() != null) {
                modalEvent.getHook().sendMessage("An error occurred while executing the workflow.").setEphemeral(true).queue();
            }
        }
    }


}
