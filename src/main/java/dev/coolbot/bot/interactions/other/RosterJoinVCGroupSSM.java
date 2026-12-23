package dev.coolbot.bot.interactions.other;

import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.Roster;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import dev.coolbot.bot.utils.Log;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.selections.SelectOption;
import net.dv8tion.jda.api.components.selections.StringSelectMenu;
import net.dv8tion.jda.api.modals.Modal;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class RosterJoinVCGroupSSM implements ISSMInteraction {

    @Override
    public void handle(SSMInteractionContext ctx) {
        long startNs = System.nanoTime();
        String componentId = ctx.getId();
        String userId = ctx.getAuthorId();
        Log.info("Component interaction handler start: " + componentId + " by " + userId);
        try {
            // Parse: roster_join_role:rosterId
            String rosterId = ctx.getArg(1);
            if (ctx.getEvent().getValues() == null || ctx.getEvent().getValues().isEmpty()) {
                ctx.respond("Invalid role selection!", true);
                return;
            }
            String selectedValue = ctx.getEvent().getValues().getFirst();
            // Format: "vcGroupId:roleId"
            String[] parts = selectedValue.split(":", 2);
            if (parts.length != 2) {
                ctx.respond("Invalid role selection!", true);
                return;
            }
            String vcGroupId = parts[0];
            String roleId = parts[1];

            Optional<Roster> rosterOpt = DBUtils.findRosterByID(rosterId);
            if (rosterOpt.isEmpty()) {
                ctx.respond("Could not find that roster!", true);
                return;
            }

            Roster roster = rosterOpt.get();

            Roster.VCGroup vcGroup = roster.getVcGroups().get(vcGroupId);
            if (vcGroup == null) {
                ctx.respond("Could not find that VC group!", true);
                return;
            }

            Roster.RosterRole role = vcGroup.getRoles().get(roleId);
            if (role == null) {
                ctx.respond("Could not find that role!", true);
                return;
            }

            // Find user's current status in this specific role
            String currentSubRoleId = null;
            String currentStatus = null;

            // Check if user is in this role directly
            if (role.getMemberIDs().contains(userId)) {
                currentStatus = "confirmed";
            } else if (role.getTentativeMemberIDs().contains(userId)) {
                currentStatus = "tentative";
            }

            // Check sub-roles if they exist
            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                    if (subRole.getMemberIDs().contains(userId)) {
                        currentSubRoleId = subRole.getId();
                        currentStatus = "confirmed";
                        break;
                    } else if (subRole.getTentativeMemberIDs().contains(userId)) {
                        currentSubRoleId = subRole.getId();
                        currentStatus = "tentative";
                        break;
                    }
                }
            }

            // Build modal
            Modal.Builder modal = Modal.create(
                String.format("roster_join_modal:%s:%s:%s", rosterId, vcGroupId, roleId),
                "Join " + role.getRoleName()
            );

            // Sub-role selection if role has sub-roles
            if (role.getSubRoles() != null && !role.getSubRoles().isEmpty()) {
                List<SelectOption> subRoleOptions = new ArrayList<>();
                SelectOption defaultSubRoleOption = null;

                // Check if role is full and has overflow enabled with a required first sub-role
                boolean isFull = false;
                if (role.getMaxMembers() > 0) {
                    int aggregateConfirmed = 0;
                    for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                        if (subRole.getMaxMembers() > 0) {
                            aggregateConfirmed += subRole.getMemberIDs().size();
                        }
                    }
                    isFull = aggregateConfirmed >= role.getMaxMembers();
                }

                // If role is full and has overflow with a required first sub-role, only show that sub-role
                boolean onlyShowRequired = isFull && role.isAllowOverflow() &&
                                           role.getRequiredFirstSubRoleId() != null &&
                                           !role.getRequiredFirstSubRoleId().isEmpty();

                for (Roster.RosterRole subRole : role.getSubRoles().values()) {
                    // Include all sub-roles, even those with maxMembers = 0 (unlimited)

                    // If only showing required sub-role, skip others
                    if (onlyShowRequired && !subRole.getId().equals(role.getRequiredFirstSubRoleId())) {
                        continue;
                    }

                    // Build label - show capacity only if maxMembers > 0
                    String subRoleLabel;
                    if (subRole.getMaxMembers() > 0) {
                        subRoleLabel = subRole.getRoleName() +
                            " [" + subRole.getMemberIDs().size() + "/" + subRole.getMaxMembers() + "]";
                    } else {
                        // Unlimited - just show current count
                        subRoleLabel = subRole.getRoleName() +
                            " [" + subRole.getMemberIDs().size() + "]";
                    }
                    SelectOption subRoleOption = SelectOption.of(subRoleLabel, subRole.getId());
                    subRoleOptions.add(subRoleOption);

                    if (currentSubRoleId != null && subRole.getId().equals(currentSubRoleId)) {
                        defaultSubRoleOption = subRoleOption;
                    }
                }

                if (!subRoleOptions.isEmpty()) {
                    StringSelectMenu.Builder subRoleSelectBuilder = StringSelectMenu.create("join_subrole")
                            .addOptions(subRoleOptions)
                            .setMinValues(1)
                            .setMaxValues(1)
                            .setRequired(true);

                    if (defaultSubRoleOption != null) {
                        subRoleSelectBuilder.setDefaultOptions(defaultSubRoleOption);
                    } else if (onlyShowRequired && role.getRequiredFirstSubRoleId() != null) {
                        // Pre-select the required sub-role if it's the only option
                        for (SelectOption option : subRoleOptions) {
                            if (option.getValue().equals(role.getRequiredFirstSubRoleId())) {
                                subRoleSelectBuilder.setDefaultOptions(option);
                                break;
                            }
                        }
                    }

                    modal.addComponents(Label.of("Sub-Role", subRoleSelectBuilder.build()));
                }
            }

            // Status selection
            SelectOption confirmedOption = SelectOption.of("✓ Confirmed", "confirmed");
            SelectOption tentativeOption = SelectOption.of("? Tentative", "tentative");

            StringSelectMenu.Builder statusSelectBuilder = StringSelectMenu.create("join_status")
                    .addOptions(confirmedOption, tentativeOption)
                    .setMinValues(1)
                    .setMaxValues(1)
                    .setRequired(true);

            if (currentStatus != null) {
                SelectOption defaultStatusOption = currentStatus.equals("confirmed") ? confirmedOption : tentativeOption;
                statusSelectBuilder.setDefaultOptions(defaultStatusOption);
            }

            modal.addComponents(Label.of("Status", statusSelectBuilder.build()));

            ctx.getEvent().replyModal(modal.build()).queue();
        } catch (Exception e) {
            Log.logStackTrace(e);
            ctx.respond("Sorry, I hit an error while opening the join form. Please try again.", true);
        } finally {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
            Log.info("Component interaction handler finish: " + componentId
                    + " by " + userId
                    + " (" + elapsedMs + "ms, acknowledged=" + ctx.getEvent().isAcknowledged() + ")");
        }
    }

    @Override
    public String getName() {
        return "roster_join_role";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}

