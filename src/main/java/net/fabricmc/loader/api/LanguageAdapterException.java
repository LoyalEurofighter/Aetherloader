package net.fabricmc.loader.api;

public class LanguageAdapterException extends Exception {
    public LanguageAdapterException(String message) {
        super(message);
    }

    public LanguageAdapterException(String message, Throwable cause) {
        super(message, cause);
    }
}
