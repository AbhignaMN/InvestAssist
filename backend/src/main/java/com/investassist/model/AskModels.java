package com.investassist.model;

public final class AskModels {

    private AskModels() {
    }

    public record AskRequest(String question) {
    }

    public record AskResponse(
            String answer,
            String mode,
            boolean guardrailTriggered
    ) {
    }
}
