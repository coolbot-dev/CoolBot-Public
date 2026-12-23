package dev.coolbot.bot.services.lifecycle;

import java.util.Optional;

public interface LifecycleTransitionEvaluator {
    String getId();
    Optional<LifecycleService.TransitionRequest> evaluate(LifecycleSignal signal, LifecycleService.SignalContext context);
}
