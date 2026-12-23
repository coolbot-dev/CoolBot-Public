package dev.coolbot.bot.interactions.other.button;

import dev.coolbot.bot.db.objects.UserConfig;
import dev.coolbot.bot.interactions.other.handler.ISSMInteraction;
import dev.coolbot.bot.interactions.other.handler.SSMInteractionContext;
import net.dv8tion.jda.api.components.selections.SelectOption;

import java.time.ZoneId;
import java.time.ZonedDateTime;

public class WFMuteFissure implements ISSMInteraction {
    @Override
    public void handle(SSMInteractionContext ctx) {
        SelectOption selectOption = ctx.getEvent().getSelectedOptions().get(0);
        ZonedDateTime newTime = ZonedDateTime.now(ZoneId.of("UTC")).plusMinutes(Long.parseLong(selectOption.getValue()));
        UserConfig userConfig = ctx.getUserConfig();
        userConfig.setMuteFissuresUntil(newTime.toEpochSecond()).updateSelf(false);
        ctx.respond("You will not receive alerts for fissures until <t:" + newTime.toEpochSecond() + ":f>");
    }

    @Override
    public String getName() {
        return "wf_fissure_mute";
    }
}
