package dev.coolbot.bot.services.coordination;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/** Per-session media state, independent of HTTP, persistence and the Discord transport. */
public final class VoiceMediaRuntime {
    private final String guild;
    private final Map<String,Arbiter> arbiters=new ConcurrentHashMap<>();
    public VoiceMediaRuntime(String guild){this.guild=guild;}
    public RelayAudioQueue output(BooleanSupplier gate){return new RelayAudioQueue(guild,gate);}
    public TalkbackMixer returnMixer(BooleanSupplier gate){return new TalkbackMixer(guild,gate);}
    public Arbiter arbiter(String endpoint){return arbiters.computeIfAbsent(endpoint,k->new Arbiter());}
    public void remove(String endpoint){arbiters.remove(endpoint);}
    public void clear(){arbiters.clear();}
    public static class Arbiter {
        private String speaker;private int rank;private long last;
        public synchronized boolean admit(String id,int priority,long now){if(speaker==null||speaker.equals(id)||now-last>100_000_000L||priority>rank){speaker=id;rank=priority;last=now;return true;}return false;}
        public synchronized boolean current(String id){return Objects.equals(speaker,id);}
    }
}
