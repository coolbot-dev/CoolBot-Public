package dev.coolbot.bot.utils;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DBUtils;
import dev.coolbot.bot.db.objects.VCTimelineChannel;
import net.dv8tion.jda.api.entities.Guild;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.List;

public class TimelineCleanupRunnable implements Runnable{

    @Override
    public void run() {
        try {
            for (Guild guild : Bot.jda.getGuilds()) {
                List<VCTimelineChannel> timelines = DBUtils.findTimelinesByGuild(guild.getId());
                for (VCTimelineChannel timeline : timelines) {
                    timeline.purgeOldEvents().updateSelf();

                    LocalDateTime parsedTime = ZonedDateTime.parse(timeline.getLastEventTime()).toLocalDateTime();
                    LocalDateTime cutoffTime = ZonedDateTime.now().toLocalDateTime().minusDays(7);
                    if(parsedTime.isBefore(cutoffTime)){
                        DBUtils.deleteObject("timeline", timeline.getSnowflakeID());
                        Log.format(LogLevel.INFO, "Deleted timeline %s due to having no recent (7d) events", timeline.getSnowflakeID());
                        
                        // Track cleanup metrics
                        try {
                            dev.coolbot.bot.managers.MetricsManager.incrementCounter("cleanup.timelines", 
                                java.util.Map.of("timeline_id", timeline.getSnowflakeID()));
                        } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception e){
            Log.error("Exception encountered in Timeline Cleanup runnable");
            Log.logStackTrace(e);
        }

        long deleted = DBUtils.cleanupMessages();
        if(deleted > 0){
            Log.format(LogLevel.INFO, "Message cleanup run, deleted %s messages", deleted);
            
            // Track cleanup metrics
            try {
                dev.coolbot.bot.managers.MetricsManager.incrementCounter("cleanup.messages", 
                    java.util.Map.of("messages_deleted", String.valueOf(deleted)));
            } catch (Exception ignored) {}
        }



    }
}
