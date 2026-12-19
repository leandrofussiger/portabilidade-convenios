package com.portabilidade.plataforma.infrastructure.queue;

import java.time.Instant;

public interface PortabilityPollQueue {

    void enqueueImmediate(PollTaskMessage message);

    void scheduleDelayed(PollTaskMessage message, Instant runAt);

    void sendToDlq(PollTaskMessage message, String reason);
}
