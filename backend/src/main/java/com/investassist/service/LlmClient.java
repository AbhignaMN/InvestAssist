package com.investassist.service;

import java.util.Optional;

/**
 * Abstraction over the optional LLM explanation provider.
 * The LLM never performs math or invents facts; it only rephrases Java-computed facts.
 */
public interface LlmClient {

    boolean isConfigured();

    Optional<String> explain(String userQuestion, String verifiedFacts);
}
