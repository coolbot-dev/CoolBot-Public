package dev.coolbot.bot.interactions.commands.audio;

import dev.coolbot.bot.db.dbutils.GuildsUtils;
import dev.coolbot.bot.db.objects.GuildConfig;
import dev.coolbot.bot.interactions.commands.handler.CommandBase;
import dev.coolbot.bot.interactions.commands.handler.SlashCommandContext;
import dev.coolbot.bot.utils.audio.AudioUtils;
import dev.coolbot.bot.utils.audio.PlayerManager;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

public class PlayCommand extends CommandBase {
    @Override
    public void handle(SlashCommandContext ctx) {
        VoiceChannel memberChannel = AudioUtils.getMemberVoiceChannel(ctx.getMember());

        ctx.getEvent().deferReply().queue();


        if (memberChannel == null) {
            ctx.respond("You must be in a voice channel to use this command!");
            return;
        }

        PlayerManager playerManager = PlayerManager.getInstance();
        PlayerManager.AudioSession session = playerManager.allocateSessionForChannel(ctx.getGuild(), memberChannel);
        if (session == null) {
            ctx.respond(playerManager.getNoAvailableWorkersMessage());
            return;
        }

        OptionMapping urlOption = ctx.getOptions("url");
        String url = urlOption != null ? urlOption.getAsString() : null;

        if (url == null) {
            session.getMusicManager().audioPlayer.setPaused(false);
            playerManager.markSessionActive(session);
            if (session.getMusicManager().scheduler.queue.isEmpty()) {
                ctx.respond("The player has been unpaused!");
            } else {
                ctx.respond("You did not include any arguments!");
            }
            return;
        }


        String link = url.strip();
        if (link.matches("[A-Za-z0-9_-]{11}")) {
            link = "https://www.youtube.com/watch?v=" + link;
        } else if (!isUrl(link) && !link.startsWith("ytsearch:") && !link.startsWith("ytmsearch:")) {
            link = "ytsearch:" + link;
        }
        GuildConfig gc = GuildsUtils.findGuildByID(ctx.getGuild().getId());
        playerManager.getSessionVolume(session, gc.getVolume());
        playerManager.loadAndPlay(link, ctx, session);


    }

    @Override
    public String getName() {
        return "play";
    }

    @Override
    public String getHelp() {
        return "Plays a YouTube video in the voice channel you are in\nUsage: /play <youtube search string> OR !play <link>";
    }

    @Override
    public String category() {
        return "Audio";
    }

    @Override
    public List<OptionData> getOptions() {
        return List.of(new OptionData(OptionType.STRING, "url", "The url or search string", false));
    }

    private boolean isUrl(String link) {
        try {
            URI uri = new URI(link);
            return uri.getHost() != null
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
