package dev.coolbot.bot.services.lifecycle;

public interface LifecycleSignalProvider {
    String getId();
    void onSignal(LifecycleSignal signal, LifecycleService.SignalContext context);
}
