package com.nbagm.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Component
public class SeasonWriteGuard {
    private final ReentrantLock lock = new ReentrantLock();

    // Controllers hold this through the service's transaction commit or rollback.
    public <T> T run(Supplier<T> operation) {
        if (!lock.tryLock()) {
            throw new ResponseStatusException(HttpStatus.LOCKED, "다른 게임을 저장하는 중입니다. 완료된 뒤 다시 시도하세요.");
        }
        try {
            return operation.get();
        } finally {
            lock.unlock();
        }
    }
}
