package com.investassist.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.investassist.model.Opportunity;
import com.investassist.service.ComparisonResults.BudgetAffordability;
import com.investassist.service.ComparisonResults.OverviewComparison;
import com.investassist.service.ComparisonResults.PairwiseComparison;
import com.investassist.service.ComparisonResults.UnitCostEstimate;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OpportunityComparisonServiceTest {

    private OpportunityComparisonService service;
    private Opportunity opp101;
    private Opportunity opp102;
    private Opportunity opp103;
    private List<Opportunity> allOpportunities;

    @BeforeEach
    void setUp() {
        service = new OpportunityComparisonService();
        opp101 = new Opportunity(
                "OPP-101",
                "Bengaluru Cold Storage Fund",
                25000,
                40,
                9,
                11,
                "low",
                24,
                "Units can be sold back only after lock-in, subject to buyer availability."
        );
        opp102 = new Opportunity(
                "OPP-102",
                "Vintage Whisky Cask Pool",
                50000,
                3,
                12,
                16,
                "medium",
                60,
                "No early exit."
        );
        opp103 = new Opportunity(
                "OPP-103",
                "Indie Film Slate 2027",
                10000,
                500,
                0,
                30,
                "high",
                36,
                "Returns depend on box office and capital can be lost."
        );
        allOpportunities = List.of(opp101, opp102, opp103);
    }

    @Test
    void estimateUnitsCalculatesExactCostAndReturnRangeWhenAvailable() {
        UnitCostEstimate estimate = service.estimateUnits(opp101, 4);

        assertThat(estimate.totalCostInr()).isEqualTo(100_000L);
        assertThat(estimate.canFulfill()).isTrue();
        assertThat(estimate.shortfallUnits()).isEqualTo(0);
        assertThat(estimate.minExpectedReturnInr()).isEqualByComparingTo(new BigDecimal("9000.00"));
        assertThat(estimate.maxExpectedReturnInr()).isEqualByComparingTo(new BigDecimal("11000.00"));
        assertThat(estimate.returnBasisNote())
                .contains("does not specify whether expected return percentages are annual or total")
                .contains("not guaranteed");
    }

    @Test
    void estimateUnitsFlagsShortfallWhenRequestExceedsUnitsLeft() {
        UnitCostEstimate estimate = service.estimateUnits(opp102, 5);

        assertThat(estimate.totalCostInr()).isEqualTo(250_000L);
        assertThat(estimate.canFulfill()).isFalse();
        assertThat(estimate.shortfallUnits()).isEqualTo(2);
        assertThat(estimate.minExpectedReturnInr()).isEqualByComparingTo(new BigDecimal("30000.00"));
        assertThat(estimate.maxExpectedReturnInr()).isEqualByComparingTo(new BigDecimal("40000.00"));
    }

    @Test
    void estimateUnitsHandlesZeroMinReturnOnIndieFilmSlate() {
        UnitCostEstimate estimate = service.estimateUnits(opp103, 3);

        assertThat(estimate.totalCostInr()).isEqualTo(30_000L);
        assertThat(estimate.canFulfill()).isTrue();
        assertThat(estimate.minExpectedReturnInr()).isEqualByComparingTo(new BigDecimal("0.00"));
        assertThat(estimate.maxExpectedReturnInr()).isEqualByComparingTo(new BigDecimal("9000.00"));
    }

    @Test
    void estimateUnitsRejectsZeroOrNegativeUnits() {
        assertThatThrownBy(() -> service.estimateUnits(opp101, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.estimateUnits(opp101, -2))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void calculateBudgetAffordabilityCapsUnitsByRemainingAvailability() {
        // Rs 2,00,000 can buy 4 units of OPP-102 by price, but only 3 units remain.
        BudgetAffordability result = service.calculateBudgetAffordability(opp102, 200_000L);

        assertThat(result.unitsAffordableByPrice()).isEqualTo(4L);
        assertThat(result.purchasableUnits()).isEqualTo(3L);
        assertThat(result.totalCostInr()).isEqualTo(150_000L);
        assertThat(result.remainingBudgetInr()).isEqualTo(50_000L);
        assertThat(result.cappedByAvailability()).isTrue();
        assertThat(result.canAffordAtLeastOne()).isTrue();
    }

    @Test
    void calculateBudgetAffordabilityForAllHandlesSmallBudget() {
        List<BudgetAffordability> results = service.calculateBudgetAffordabilityForAll(allOpportunities, 15_000L);

        assertThat(results).hasSize(3);
        // OPP-101 (Rs 25,000): 0 units
        assertThat(results.get(0).purchasableUnits()).isEqualTo(0L);
        assertThat(results.get(0).canAffordAtLeastOne()).isFalse();
        assertThat(results.get(0).remainingBudgetInr()).isEqualTo(15_000L);
        // OPP-102 (Rs 50,000): 0 units
        assertThat(results.get(1).purchasableUnits()).isEqualTo(0L);
        assertThat(results.get(1).canAffordAtLeastOne()).isFalse();
        // OPP-103 (Rs 10,000): 1 unit, Rs 5,000 left
        assertThat(results.get(2).purchasableUnits()).isEqualTo(1L);
        assertThat(results.get(2).canAffordAtLeastOne()).isTrue();
        assertThat(results.get(2).totalCostInr()).isEqualTo(10_000L);
        assertThat(results.get(2).remainingBudgetInr()).isEqualTo(5_000L);
    }

    @Test
    void calculateBudgetAffordabilityRejectsNegativeBudget() {
        assertThatThrownBy(() -> service.calculateBudgetAffordability(opp101, -1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void comparePairComputesExactDifferencesWithoutAssumptions() {
        PairwiseComparison comparison = service.comparePair(opp101, opp102);

        assertThat(comparison.unitPriceDiffInr()).isEqualTo(-25_000L);
        assertThat(comparison.lockInDiffMonths()).isEqualTo(-36);
        assertThat(comparison.unitsLeftDiff()).isEqualTo(37);
        assertThat(comparison.firstReturnSpreadPct()).isEqualTo(2);
        assertThat(comparison.secondReturnSpreadPct()).isEqualTo(4);
        assertThat(comparison.riskComparison()).isEqualTo("lower");
        assertThat(comparison.returnBasisNote()).isEqualTo(OpportunityComparisonService.RETURN_BASIS_NOTE);
    }

    @Test
    void compareAllIdentifiesAllExtremesAndInventoryValuesAcrossSampleData() {
        OverviewComparison overview = service.compareAll(allOpportunities);

        assertThat(overview.lowestUnitPrice()).extracting(Opportunity::getId).containsExactly("OPP-103");
        assertThat(overview.highestUnitPrice()).extracting(Opportunity::getId).containsExactly("OPP-102");
        assertThat(overview.shortestLockIn()).extracting(Opportunity::getId).containsExactly("OPP-101");
        assertThat(overview.longestLockIn()).extracting(Opportunity::getId).containsExactly("OPP-102");
        assertThat(overview.lowestRisk()).extracting(Opportunity::getId).containsExactly("OPP-101");
        assertThat(overview.highestRisk()).extracting(Opportunity::getId).containsExactly("OPP-103");
        assertThat(overview.highestMinReturn()).extracting(Opportunity::getId).containsExactly("OPP-102");
        assertThat(overview.highestMaxReturn()).extracting(Opportunity::getId).containsExactly("OPP-103");
        assertThat(overview.fewestUnitsLeft()).extracting(Opportunity::getId).containsExactly("OPP-102");
        assertThat(overview.mostUnitsLeft()).extracting(Opportunity::getId).containsExactly("OPP-103");

        assertThat(overview.totalRemainingValueById())
                .containsEntry("OPP-101", 1_000_000L)
                .containsEntry("OPP-102", 150_000L)
                .containsEntry("OPP-103", 5_000_000L);
    }

    @Test
    void compareAllHandlesTiesGracefully() {
        Opportunity tieOpp = new Opportunity(
                "OPP-999",
                "Another Low Risk Fund",
                25000,
                10,
                9,
                11,
                "low",
                24,
                "Sample tie."
        );

        OverviewComparison overview = service.compareAll(List.of(opp101, tieOpp));

        assertThat(overview.lowestRisk()).extracting(Opportunity::getId).containsExactly("OPP-101", "OPP-999");
        assertThat(overview.shortestLockIn()).extracting(Opportunity::getId).containsExactly("OPP-101", "OPP-999");
    }

    @Test
    void filtersReturnExpectedMatches() {
        assertThat(service.filterByRisk(allOpportunities, "LOW"))
                .extracting(Opportunity::getId)
                .containsExactly("OPP-101");

        assertThat(service.filterByMaxLockInMonths(allOpportunities, 36))
                .extracting(Opportunity::getId)
                .containsExactly("OPP-101", "OPP-103");

        assertThat(service.filterByMaxUnitPrice(allOpportunities, 25_000L))
                .extracting(Opportunity::getId)
                .containsExactly("OPP-101", "OPP-103");
    }

    @Test
    void unknownRiskLevelThrowsIllegalArgumentException() {
        assertThatThrownBy(() -> service.riskRank("very_high"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
