package dev.coolbot.bot.services.coordination;

import com.sedmelluq.discord.lavaplayer.natives.opus.OpusDecoder;
import com.sedmelluq.discord.lavaplayer.natives.opus.OpusEncoder;
import net.dv8tion.jda.api.audio.AudioSendHandler;
import java.nio.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Two independent return speakers; native codecs are already provided by pinned LavaPlayer. */
public final class TalkbackMixer implements AudioSendHandler, AutoCloseable {
    private record Frame(byte[] data,long at,BooleanSupplier allowed){}
    private static final class Stream {
        final ArrayDeque<Frame> frames=new ArrayDeque<>();
        final OpusDecoder decoder=new OpusDecoder(48000,2);
        long last;
    }
    private final BooleanSupplier allowed;
    private final Map<String,Stream> streams=new LinkedHashMap<>();
    private final OpusEncoder encoder=new OpusEncoder(48000,2,5);
    private final ByteBuffer input=ByteBuffer.allocateDirect(4096);
    private final ShortBuffer decoded=ByteBuffer.allocateDirect(1920*2).order(ByteOrder.nativeOrder()).asShortBuffer();
    private final ShortBuffer pcm=ByteBuffer.allocateDirect(1920*2).order(ByteOrder.nativeOrder()).asShortBuffer();
    private final ByteBuffer encoded=ByteBuffer.allocateDirect(4096);
    private boolean closed;
    private int silenceFrames;
    private final String guild;
    public TalkbackMixer(BooleanSupplier allowed){this("",allowed);}
    public TalkbackMixer(String guild,BooleanSupplier allowed){this.guild=guild;this.allowed=allowed;}
    public synchronized void offer(String user,byte[] opus,BooleanSupplier admitted){
        if(closed||!allowed.getAsBoolean()||!admitted.getAsBoolean()||opus.length>4096)return;
        expire();Stream stream=streams.get(user);
        if(stream==null){if(streams.size()>=2){VoiceMetrics.increment(guild,"return_speakers_dropped");return;}stream=new Stream();streams.put(user,stream);}
        while(stream.frames.size()>=8)stream.frames.removeFirst();stream.frames.addLast(new Frame(opus.clone(),System.nanoTime(),admitted));stream.last=System.nanoTime();
    }
    private void expire(){var it=streams.values().iterator();long now=System.nanoTime();while(it.hasNext()){Stream s=it.next();while(!s.frames.isEmpty()&&(now-s.frames.getFirst().at()>200_000_000L||!s.frames.getFirst().allowed().getAsBoolean()))s.frames.removeFirst();if(now-s.last>250_000_000L){s.decoder.close();it.remove();}}}
    public synchronized boolean canProvide(){if(closed||!allowed.getAsBoolean()){clear();return false;}expire();return silenceFrames>0||streams.values().stream().anyMatch(s->!s.frames.isEmpty());}
    public synchronized ByteBuffer provide20MsAudio(){
        long began=System.nanoTime();
        if(!canProvide())return null;List<short[]> inputs=new ArrayList<>(2);List<BooleanSupplier> gates=new ArrayList<>(2);
        for(Stream stream:streams.values())if(!stream.frames.isEmpty()){
            Frame f=stream.frames.removeFirst();if(!f.allowed().getAsBoolean())continue;input.clear();input.put(f.data()).flip();
            // The decoder uses remaining() as its output capacity. The previous frame consumed it.
            decoded.clear();
            try {
                int samples = stream.decoder.decode(input, decoded);
                if (samples != 960) {
                    VoiceMetrics.increment(guild, "talkback_unsupported_frame_size");
                    continue;
                }
                short[] data = new short[1920];
                decoded.get(data);
                inputs.add(data);
                gates.add(f.allowed());
            } catch (IllegalStateException malformed) {
                VoiceMetrics.increment(guild, "talkback_decode_failures");
                stream.frames.clear();
            }
        }
        if(inputs.isEmpty()){if(silenceFrames==0)return null;silenceFrames--;return ByteBuffer.wrap(new byte[]{(byte)0xf8,(byte)0xff,(byte)0xfe});}
        boolean limited=false;for(int i=0;i<1920&&!limited;i++){int sample=0;for(short[] source:inputs)sample+=source[i];limited=Math.abs(sample)>30000;}
        if(limited)VoiceMetrics.increment(guild,"limited_mix_frames");
        short[] mix=mix(inputs);pcm.clear();pcm.put(mix).flip();
        try{encoder.encode(pcm,960,encoded);}catch(RuntimeException failure){VoiceMetrics.increment(guild,"native_codec_failures");clear();return null;}
        if(!allowed.getAsBoolean()||gates.stream().anyMatch(g->!g.getAsBoolean()))return null;
        byte[] result=new byte[encoded.remaining()];encoded.get(result);silenceFrames=5;long elapsed=(System.nanoTime()-began)/1000;VoiceMetrics.maximum(guild,"max_mixer_processing_us",elapsed);VoiceMetrics.add(guild,"mixer_processing_us",elapsed);VoiceMetrics.increment(guild,"mixed_frames");return ByteBuffer.wrap(result);
    }
    static short[] mix(List<short[]> sources){int[] sum=new int[1920];int peak=0;for(short[] s:sources)for(int i=0;i<sum.length;i++)sum[i]+=s[i];for(int n:sum)peak=Math.max(peak,Math.abs(n));double scale=peak>30000?30000.0/peak:1;short[] result=new short[1920];for(int i=0;i<sum.length;i++)result[i]=(short)Math.round(sum[i]*scale);return result;}
    public boolean isOpus(){return true;}
    public synchronized void clear(){silenceFrames=0;for(Stream s:streams.values())s.decoder.close();streams.clear();}
    public synchronized void close(){if(closed)return;closed=true;clear();encoder.close();}
}
