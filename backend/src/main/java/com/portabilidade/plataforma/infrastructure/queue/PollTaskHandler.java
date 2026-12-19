package com.portabilidade.plataforma.infrastructure.queue;

public interface PollTaskHandler {

    void handlePollTask(PollTaskMessage message);
}
