package fr.xephi.authme.security.crypts;

import java.util.concurrent.Semaphore;

/** Limits simultaneous Argon2 operations to keep password hashing from exhausting server memory. */
final class Argon2OperationLimiter {

    private static final Argon2OperationLimiter SHARED = new Argon2OperationLimiter(2);

    static Permit acquireShared() {
        return SHARED.acquire();
    }

    private final Semaphore semaphore;

    Argon2OperationLimiter(int maxConcurrentOperations) {
        if (maxConcurrentOperations < 1) {
            throw new IllegalArgumentException("At least one Argon2 operation must be allowed");
        }
        this.semaphore = new Semaphore(maxConcurrentOperations, true);
    }

    Permit acquire() {
        semaphore.acquireUninterruptibly();
        return semaphore::release;
    }

    @FunctionalInterface
    interface Permit extends AutoCloseable {
        @Override
        void close();
    }
}
