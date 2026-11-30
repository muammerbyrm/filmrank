package com.animeswipe.llm;

import com.animeswipe.exception.LlmServiceException;

/**
 * Büyük dil modeli (LLM) istemcileri için Strategy arayüzü.
 * Gerçek API istemcisi (Gemini/OpenAI) ve internetsiz demo/test için Mock istemci bu arayüzü uygular.
 */
public interface LlmClient {

    /**
     * Verilen prompt için modelden metin yanıtı üretir.
     *
     * @throws LlmServiceException ağ hatası, zaman aşımı veya geçersiz yanıt durumunda
     */
    String generate(String prompt) throws LlmServiceException;
}
