package dev.coolbot.bot.services.coordination;

import net.dv8tion.jda.api.audio.AudioSendHandler;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** Independent output queue; never retains tactical audio beyond 200 ms. Decrypted Opus only. */
public final class RelayAudioQueue implements AudioSendHandler {
    private record Frame(byte[] data, long at, BooleanSupplier sourceAllowed) {}
    private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    private final BooleanSupplier allowed;
    private final LongSupplier clock;
    private int silenceFrames;
    private BooleanSupplier lastSource = () -> false;
    private long dropped;
    private final String guild;
    private long lastArrival,startAt,lastDequeued;
    private double variation;
    private long target=40_000_000L;
    public RelayAudioQueue(BooleanSupplier allowed) { this("",allowed,System::nanoTime); }
    public RelayAudioQueue(String guild,BooleanSupplier allowed){this(guild,allowed,System::nanoTime);}
    RelayAudioQueue(BooleanSupplier allowed,LongSupplier clock) { this("",allowed,clock); }
    private RelayAudioQueue(String guild,BooleanSupplier allowed,LongSupplier clock) { this.guild=guild;this.allowed = allowed;this.clock=clock; }
    public synchronized void offer(byte[] data) {
        offer(data, () -> true);
    }
    public synchronized void offer(byte[] data, BooleanSupplier sourceAllowed) {
        if (!safe(allowed)) { clear(); return; }
        long now=clock.getAsLong();
        if(lastArrival!=0&&now-lastArrival<200_000_000L){variation+=(Math.abs(now-lastArrival-20_000_000L)-variation)/16.0;target=Math.min(80_000_000L,Math.max(40_000_000L,40_000_000L+(long)(2*variation)));}
        if(frames.isEmpty()&&(lastArrival==0||now-lastArrival>200_000_000L))startAt=now+target;
        lastArrival=now;
        while (frames.size() >= 8) {frames.removeFirst();drop("queue_overflows");}
        frames.addLast(new Frame(data.clone(),now,sourceAllowed));
        silenceFrames=5;lastSource=sourceAllowed;
    }
    public synchronized void clear() { frames.clear();silenceFrames=0;lastSource=()->false;startAt=0;lastArrival=0; }
    public synchronized boolean canProvide() {
        if (!safe(allowed)) { clear(); return false; }
        while (!frames.isEmpty() && (clock.getAsLong() - frames.getFirst().at() > 200_000_000L || !safe(frames.getFirst().sourceAllowed()))) {frames.removeFirst();drop("stale_or_revoked_frames");}
        if(!frames.isEmpty()&&clock.getAsLong()<startAt)return false;
        return !frames.isEmpty() || (silenceFrames>0&&safe(lastSource));
    }
    public synchronized ByteBuffer provide20MsAudio() { if(!canProvide())return null;if(!frames.isEmpty()){Frame frame=frames.removeFirst();lastDequeued=clock.getAsLong();if(!guild.isEmpty()){VoiceMetrics.increment(guild,"delivered_frames");VoiceMetrics.maximum(guild,"max_queue_age_us",(lastDequeued-frame.at())/1000);}return ByteBuffer.wrap(frame.data());}silenceFrames--;return ByteBuffer.wrap(new byte[]{(byte)0xf8,(byte)0xff,(byte)0xfe}); }
    public boolean isOpus() { return true; }
    public synchronized long droppedFrames(){return dropped;}
    public synchronized java.util.Map<String,Object> diagnostics(){return java.util.Map.of("queuedFrames",frames.size(),"droppedFrames",dropped,"jitterTargetMs",target/1_000_000,"oldestFrameAgeMs",frames.isEmpty()?0:Math.max(0,(clock.getAsLong()-frames.getFirst().at())/1_000_000));}
    private void drop(String reason){dropped++;if(!guild.isEmpty())VoiceMetrics.increment(guild,reason);}
    private static boolean safe(BooleanSupplier predicate){try{return predicate.getAsBoolean();}catch(RuntimeException unavailable){return false;}}
}
