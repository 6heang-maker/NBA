package com.nbagm.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SeasonWriteGuardTest {
    private final SeasonWriteGuard writes = new SeasonWriteGuard();

    @Test
    void rejectsAnotherWriteWhileASeasonIsSaving() throws Exception {
        var started = new CompletableFuture<Void>();
        var finish = new CompletableFuture<String>();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var running = executor.submit(() -> writes.run(() -> {
                started.complete(null);
                return finish.join();
            }));
            try {
                started.get(5, TimeUnit.SECONDS);
                assertThatThrownBy(() -> writes.run(() -> {
                    throw new AssertionError("Overlapping write reached the service");
                })).isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.LOCKED));
            } finally {
                finish.complete("season saved");
            }
            assertThat(running.get(5, TimeUnit.SECONDS)).isEqualTo("season saved");
        }
        assertThat(writes.run(() -> "new save created")).isEqualTo("new save created");
    }

    @Test
    void releasesTheGuardEvenWhenSavingThrows() throws Exception {
        assertThatThrownBy(() -> writes.run(() -> {
            throw new IllegalStateException("Transaction failed");
        })).isInstanceOf(IllegalStateException.class);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var nextWrite = executor.submit(() -> writes.run(() -> "retry saved"));
            assertThat(nextWrite.get(5, TimeUnit.SECONDS)).isEqualTo("retry saved");
        }
    }
}
