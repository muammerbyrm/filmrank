package com.animeswipe.exception;

/**
 * Gösterilecek yeni anime kartı kalmadığında veya veri havuzu boş olduğunda fırlatılır.
 */
public class EmptyFeedException extends RuntimeException {
    public EmptyFeedException(String message) {
        super(message);
    }
}
