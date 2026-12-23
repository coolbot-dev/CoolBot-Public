package dev.coolbot.bot.services.coordination;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.*;

/** Bounded metric vocabulary, scoped by guild; no speech content or speaker identifiers. */
public final class VoiceMetrics {
    private VoiceMetrics(){}
    private static final Map<String,Map<String,LongAdder>> COUNTERS=new ConcurrentHashMap<>();
    private static final Map<String,Map<String,AtomicLong>> MAXIMA=new ConcurrentHashMap<>();
    public static void add(String guild,String metric,long value){COUNTERS.computeIfAbsent(guild,k->new ConcurrentHashMap<>()).computeIfAbsent(metric,k->new LongAdder()).add(value);}
    public static void increment(String guild,String metric){add(guild,metric,1);}
    public static void maximum(String guild,String metric,long value){MAXIMA.computeIfAbsent(guild,k->new ConcurrentHashMap<>()).computeIfAbsent(metric,k->new AtomicLong()).accumulateAndGet(value,Math::max);}
    public static Map<String,Long> snapshot(String guild){Map<String,Long> result=new TreeMap<>();COUNTERS.getOrDefault(guild,Map.of()).forEach((k,v)->result.put(k,v.sum()));MAXIMA.getOrDefault(guild,Map.of()).forEach((k,v)->result.put(k,v.get()));return result;}
}
