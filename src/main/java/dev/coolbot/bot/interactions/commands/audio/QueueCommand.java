package dev.coolbot.bot.interactions.commands.audio;

import com.jagrosh.jdautilities.menu.ButtonEmbedPaginator;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.EmbedUtils;
import dev.coolbot.bot.utils.GeneralUtils;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.EmbedBuilder;

import java.awt.*;
import java.util.concurrent.BlockingQueue;

public class QueueCommand extends CommandBase {

    @Override
    public void handle(SlashCommandContext ctx) {
        if (AudioUtils.getMemberVoiceChannel(ctx.getMember()) == null) {
            ctx.respond("You must be in a voice channel to use this command!");
            return;
        }

        PlayerManager.AudioSession session = PlayerManager.getInstance().findSessionForContextChannel(ctx);
        if (session == null) {
            ctx.respond("There is no audio session in your voice channel!");
            return;
        }

        BlockingQueue<AudioTrack> queue = session.getMusicManager().scheduler.queue;
        if (queue.isEmpty()) {
            ctx.respond("There is no queue!");
            return;
        }

        ButtonEmbedPaginator.Builder pbuilder = EmbedUtils.getBPbuilder();
        EmbedBuilder eb = EmbedUtils.getBuilder();
        eb.setColor(Color.green);
        int trackCount = 0;
        for (AudioTrack track : queue) {
            eb.addField("#" + (trackCount + 1) + ": " + track.getInfo().title,
                    "By: [" + track.getInfo().author + "](" + track.getInfo().uri + ")" + " Length: " + GeneralUtils.getUptime(track.getDuration()),
                    false);

            trackCount++;
            if (trackCount % 15 == 0 || trackCount == queue.size()) {
                pbuilder.addItems(eb.build());
                eb.clearFields();
            }
        }
        ctx.respondE("Pending...");
        pbuilder.build().paginate(ctx.getChannel(), 1);
    }

    @Override
    public String getName() {
        return "queue";
    }

    @Override
    public String getHelp() {
        return "Returns the current AudioTrack queue\nUsage: /queue";
    }

    @Override
    public String category() {
        return "Audio";
    }
}
