package com.animeswipe.exception;

/**
 * Yerel dosya, JSON veya veritabanı okuma/yazma hatalarında fırlatılır.
 */
public class DataAccessException extends RuntimeException {
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
