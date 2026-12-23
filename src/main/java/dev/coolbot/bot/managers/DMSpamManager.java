package dev.coolbot.bot.managers;

import dev.coolbot.bot.Bot;
import dev.coolbot.bot.db.dbutils.DMSpamUtils;
import dev.coolbot.bot.db.objects.DMSpam;

import java.util.ArrayList;
import java.util.List;

import static dev.coolbot.bot.utils.Log.logInfo;
import static java.lang.Thread.sleep;

public class DMSpamManager {

    List<DMSpamThread> threadList;

    public DMSpamManager() {
        this.threadList = new ArrayList<>();
    }

    public void startSpam(String GUID) {
        threadList.add(new DMSpamThread(DMSpamUtils.findDMSpamByGUID(GUID)));
    }

    static class DMSpamThread implements Runnable {
        private final String GUID;
        private final DMSpam dmSpam;
        Thread t;

        public DMSpamThread(DMSpam dmSpam) {
            this.GUID = dmSpam.getGUID();
            this.dmSpam = dmSpam;
            t = new Thread(this, GUID);
            t.start();
            logInfo("Creating new DMSpam Thread: " + GUID);
        }

        @Override
        public void run() {
            Bot.jda.openPrivateChannelById(dmSpam.getDiscordID()).queue(channel -> {
                for (int i = 0; i < dmSpam.getTotal(); i++) {
                    try {
                        sleep(1000);
                    } catch (InterruptedException e) {

                    }
                    channel.sendMessage(dmSpam.getMessage()).queue();
                }
                DMSpamUtils.removeDMSpamFromDBByGUID(GUID);
                logInfo("Destroying DMSpam Thread naturally: " + GUID);
                t.interrupt();
            });


        }
    }
}


