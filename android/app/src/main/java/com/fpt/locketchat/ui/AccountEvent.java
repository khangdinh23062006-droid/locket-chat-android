package com.fpt.locketchat.ui;

/** Delivers a one-time UI action across configuration changes. */
public final class AccountEvent<T> {
    private final T value;
    private boolean handled;

    public AccountEvent(T value) { this.value = value; }

    public T consume() {
        if (handled) return null;
        handled = true;
        return value;
    }
}
