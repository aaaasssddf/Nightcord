package io.github.aaaasssddf.nightcord.exception;

public class AccountNotFoundException extends RuntimeException {
    public AccountNotFoundException() {
        super("User not found");
    }
}
