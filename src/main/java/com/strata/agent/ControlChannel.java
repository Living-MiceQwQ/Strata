package com.strata.agent;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public interface ControlChannel {
    CompletableFuture<String> strata$control(UUID companion, String args);
    CompletableFuture<String> strata$run(UUID companion, int seconds, String jsonArgs,
                                         Supplier<CompletableFuture<String>> launch);
}
