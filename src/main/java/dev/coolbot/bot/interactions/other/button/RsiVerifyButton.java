package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.objects.RsiLink;
import dev.coolbot.bot.interactions.other.handler.ButtonInteractionContext;
import dev.coolbot.bot.interactions.other.handler.IButtonInteraction;
import dev.coolbot.bot.services.rsi.RsiLinkRepository;
import net.dv8tion.jda.api.components.label.Label;
import net.dv8tion.jda.api.components.textinput.TextInput;
import net.dv8tion.jda.api.components.textinput.TextInputStyle;
import net.dv8tion.jda.api.modals.Modal;

import java.util.Optional;

/**
 * Handles rsi_verify button: guildId:discordUserId format.
 * Shows modal to enter RSI handle, then scrapes profile for CoolBot: {code}.
 */
public class RsiVerifyButton implements IButtonInteraction {

    private final RsiLinkRepository rsiLinkRepo = new RsiLinkRepository();

    @Override
    public void handle(ButtonInteractionContext ctx) {
        String buttonId = ctx.getId();
        if (!buttonId.startsWith("rsi_verify:")) {
            ctx.respond("Invalid button.", true);
            return;
        }
        String[] parts = buttonId.split(":");
        if (parts.length < 3) {
            ctx.respond("Invalid button format.", true);
            return;
        }
        String guildId = parts[1];
        String discordUserId = parts[2];

        if (!ctx.getAuthorId().equals(discordUserId)) {
            ctx.respond("This button is for you only. Run /rsi link to get your own verification.", true);
            return;
        }

        Optional<RsiLink> linkOpt = rsiLinkRepo.getByGuildAndUser(guildId, discordUserId);
        if (linkOpt.isEmpty() || linkOpt.get().isVerified()) {
            ctx.respond("No pending verification found, or already verified. Run /rsi link to start.", true);
            return;
        }

        RsiLink link = linkOpt.get();
        String code = link.getCode();
        if (code == null || code.isBlank()) {
            ctx.respond("Verification expired. Run /rsi link again.", true);
            return;
        }

        // Show modal to enter RSI handle
        Modal.Builder modalBuilder = Modal.create(
                "rsi_verify_modal:" + guildId + ":" + discordUserId,
                "Verify RSI Account"
        );
        modalBuilder.addComponents(
                Label.of("RSI Handle", TextInput.create("rsi_handle", TextInputStyle.SHORT)
                        .setPlaceholder("RSI handle without @ (e.g. SpaceCadet)")
                        .setMinLength(1)
                        .setMaxLength(64)
                        .setRequired(true)
                        .build())
        );

        ctx.getEvent().replyModal(modalBuilder.build()).queue();
    }

    @Override
    public String getName() {
        return "rsi_verify";
    }

    @Override
    public boolean canDefer() {
        return false;
    }
}
