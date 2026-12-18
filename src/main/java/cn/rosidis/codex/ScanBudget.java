package cn.rosidis.codex;

import java.util.concurrent.atomic.AtomicInteger;

/** One allowance shared by all regions. Player entry does not consume it. */
final class ScanBudget {
    private final AtomicInteger tokens = new AtomicInteger();

    void refill(int limit) {
        tokens.set(limit);
    }

    boolean take() {
        for (int remaining = tokens.get(); remaining > 0; remaining = tokens.get())
            if (tokens.compareAndSet(remaining, remaining - 1)) return true;
        return false;
    }
}
