package dev.coolbot.bot.listeners;

import dev.coolbot.bot.db.dbutils.FederationUtils;
import dev.coolbot.bot.db.objects.Federation;
import dev.coolbot.bot.services.federation.FederationBridgeRegistry;
import dev.coolbot.bot.services.federation.FederationRelayService;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public class FederationBridgeListener extends ListenerAdapter {

    @Override
    public void onMessageReceived(@NotNull MessageReceivedEvent event) {
        if (!event.isFromGuild() || event.getAuthor().isBot() || event.getAuthor().isSystem()) {
            return;
        }
        String chId = event.getChannel().getId();
        List<FederationBridgeRegistry.Binding> bindings = FederationBridgeRegistry.bindingsForSource(chId);
        if (bindings.isEmpty()) {
            return;
        }
        String raw = event.getMessage().getContentRaw();
        if (raw == null || raw.isBlank()) {
            return;
        }
        Member mem = event.getMember();
        String label = mem != null ? mem.getEffectiveName() : event.getAuthor().getName();
        String fromGuild = event.getGuild().getId();
        long now = System.currentTimeMillis();
        for (FederationBridgeRegistry.Binding b : bindings) {
            if (!fromGuild.equals(b.sourceGuildId)) {
                continue;
            }
            Federation fed = FederationUtils.findById(b.federationId).orElse(null);
            if (fed == null || !"active".equals(fed.getStatus())) {
                continue;
            }
            if (now >= fed.getBridgeEndsAt()) {
                continue;
            }
            FederationRelayService.forwardBridgeMessage(fed, fromGuild, label, raw);
        }
    }
}
