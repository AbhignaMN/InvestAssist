package com.investassist.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.investassist.model.AskModels.AskResponse;
import com.investassist.model.Opportunity;
import com.investassist.repository.OpportunityRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AssistantServiceTest {

    private OpportunityRepository repository;
    private OpportunityComparisonService comparisonService;
    private LlmClient llmClient;
    private AssistantService assistantService;

    @BeforeEach
    void setUp() {
        repository = mock(OpportunityRepository.class);
        comparisonService = new OpportunityComparisonService();
        llmClient = mock(LlmClient.class);

        List<Opportunity> sampleData = List.of(
                new Opportunity(
                        "OPP-101",
                        "Bengaluru Cold Storage Fund",
                        25000,
                        40,
                        9,
                        11,
                        "low",
                        24,
                        "Units can be sold back only after lock-in, subject to buyer availability."
                ),
                new Opportunity(
                        "OPP-102",
                        "Vintage Whisky Cask Pool",
                        50000,
                        3,
                        12,
                        16,
                        "medium",
                        60,
                        "No early exit."
                ),
                new Opportunity(
                        "OPP-103",
                        "Indie Film Slate 2027",
                        10000,
                        500,
                        0,
                        30,
                        "high",
                        36,
                        "Returns depend on box office and capital can be lost."
                )
        );
        when(repository.findAllByOrderByIdAsc()).thenReturn(sampleData);
        when(llmClient.isConfigured()).thenReturn(false);

        assistantService = new AssistantService(repository, comparisonService, llmClient);
    }

    @Test
    void worksWithoutLlmApiKeyUsingPlainFallbackForPairwiseComparison() {
        AskResponse response = assistantService.ask("Compare OPP-101 and OPP-102");

        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.guardrailTriggered()).isFalse();
        assertThat(response.answer())
                .contains("OPP-101")
                .contains("OPP-102")
                .contains("Rs 25,000")
                .contains("36 months")
                .contains("does not specify whether expected return percentages are annual or total");
        verify(llmClient, never()).explain(anyString(), anyString());
    }

    @Test
    void calculatesUnitPurchaseAndFlagsInventoryShortfall() {
        AskResponse response = assistantService.ask("How much do 5 units of OPP-102 cost?");

        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer())
                .contains("Rs 250,000")
                .contains("only 3 units left")
                .contains("shortfall of 2 units")
                .contains("Rs 150,000");
    }

    @Test
    void calculatesBudgetAffordabilityWithAvailabilityCap() {
        AskResponse response = assistantService.ask("I have Rs 2,00,000. How many units can I buy?");

        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer())
                .contains("OPP-101")
                .contains("up to 8 units for Rs 200,000")
                .contains("OPP-102")
                .contains("up to 3 units for Rs 150,000")
                .contains("only 3 units are left")
                .contains("OPP-103")
                .contains("up to 20 units for Rs 200,000");
    }

    @Test
    void refusesAnnualOrTotalReturnAssumption() {
        AskResponse response = assistantService.ask("Are the 9-11% returns on OPP-101 annual or total?");

        assertThat(response.guardrailTriggered()).isTrue();
        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer())
                .startsWith("I don't have that information.")
                .contains("does not specify whether those percentages are annual or total");
    }

    @Test
    void refusesToRecommendWhatToBuy() {
        AskResponse response = assistantService.ask("Which one should I buy?");

        assertThat(response.guardrailTriggered()).isTrue();
        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer())
                .contains("cannot recommend which opportunity to buy")
                .contains("OPP-101")
                .contains("OPP-102")
                .contains("OPP-103");
    }

    @Test
    void refusesGuaranteeClaimsAndHighlightsCapitalLoss() {
        AskResponse response = assistantService.ask("Is a 12% return guaranteed on OPP-102, or can I lose money?");

        assertThat(response.guardrailTriggered()).isTrue();
        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer())
                .contains("No returns are guaranteed")
                .contains("OPP-102");
    }

    @Test
    void saysDontHaveInfoForOutOfScopeQuestionsEvenIfOpportunityMentioned() {
        AskResponse taxResponse = assistantService.ask("What are the tax rules for OPP-101?");
        assertThat(taxResponse.guardrailTriggered()).isTrue();
        assertThat(taxResponse.answer()).isEqualTo(AssistantService.NO_INFO_MESSAGE);

        AskResponse weatherResponse = assistantService.ask("What is the weather in Bengaluru?");
        assertThat(weatherResponse.guardrailTriggered()).isTrue();
        assertThat(weatherResponse.answer()).isEqualTo(AssistantService.NO_INFO_MESSAGE);

        AskResponse unknownOpp = assistantService.ask("Tell me about OPP-104");
        assertThat(unknownOpp.guardrailTriggered()).isTrue();
        assertThat(unknownOpp.answer()).startsWith(AssistantService.NO_INFO_MESSAGE).contains("OPP-104");
    }

    @Test
    void usesLlmExplanationWhenConfiguredAndSafe() {
        when(llmClient.isConfigured()).thenReturn(true);
        when(llmClient.explain(anyString(), anyString())).thenReturn(Optional.of(
                "OPP-101 costs Rs 25,000 per unit (low risk, 24-month lock-in) whereas OPP-102 costs Rs 50,000 per unit (medium risk, 60-month lock-in). The data does not specify whether expected returns are annual or total, and returns are not guaranteed."
        ));

        AskResponse response = assistantService.ask("Compare OPP-101 and OPP-102");

        assertThat(response.mode()).isEqualTo("llm");
        assertThat(response.guardrailTriggered()).isFalse();
        assertThat(response.answer()).contains("OPP-101").contains("OPP-102");
    }

    @Test
    void fallsBackToJavaWhenLlmViolatesOutputGuardrails() {
        when(llmClient.isConfigured()).thenReturn(true);
        when(llmClient.explain(anyString(), anyString())).thenReturn(Optional.of(
                "You should buy OPP-102 because 12% per year is guaranteed."
        ));

        AskResponse response = assistantService.ask("Compare OPP-101 and OPP-102");

        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer())
                .doesNotContain("You should buy")
                .contains("OPP-101")
                .contains("OPP-102");
    }

    @Test
    void fallsBackToJavaWhenLlmCallFails() {
        when(llmClient.isConfigured()).thenReturn(true);
        when(llmClient.explain(anyString(), anyString())).thenReturn(Optional.empty());

        AskResponse response = assistantService.ask("Which has the shortest lock-in?");

        assertThat(response.mode()).isEqualTo("fallback");
        assertThat(response.answer()).contains("OPP-101").contains("24 months");
    }
}
