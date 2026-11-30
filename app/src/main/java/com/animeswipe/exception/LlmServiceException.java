package com.animeswipe.exception;

/**
 * LLM istemcisi çağrısında ağ hatası, zaman aşımı veya geçersiz yanıt oluştuğunda fırlatılır.
 */
public class LlmServiceException extends RuntimeException {
    public LlmServiceException(String message) {
        super(message);
    }

    public LlmServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
