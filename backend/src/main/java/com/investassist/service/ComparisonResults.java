package com.investassist.service;

import com.investassist.model.Opportunity;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Immutable result types produced by {@link OpportunityComparisonService}.
 * All numbers are computed deterministically in Java before any text formatting or LLM explanation.
 */
public final class ComparisonResults {

    private ComparisonResults() {
    }

    public record UnitCostEstimate(
            Opportunity opportunity,
            int requestedUnits,
            long totalCostInr,
            boolean canFulfill,
            int shortfallUnits,
            BigDecimal minExpectedReturnInr,
            BigDecimal maxExpectedReturnInr,
            String returnBasisNote
    ) {
    }

    public record BudgetAffordability(
            Opportunity opportunity,
            long budgetInr,
            long unitsAffordableByPrice,
            long purchasableUnits,
            long totalCostInr,
            long remainingBudgetInr,
            boolean cappedByAvailability,
            boolean canAffordAtLeastOne
    ) {
    }

    public record PairwiseComparison(
            Opportunity first,
            Opportunity second,
            long unitPriceDiffInr,
            int lockInDiffMonths,
            int unitsLeftDiff,
            int firstReturnSpreadPct,
            int secondReturnSpreadPct,
            String riskComparison,
            String returnBasisNote
    ) {
    }

    public record OverviewComparison(
            List<Opportunity> opportunities,
            List<Opportunity> lowestUnitPrice,
            List<Opportunity> highestUnitPrice,
            List<Opportunity> shortestLockIn,
            List<Opportunity> longestLockIn,
            List<Opportunity> lowestRisk,
            List<Opportunity> highestRisk,
            List<Opportunity> highestMinReturn,
            List<Opportunity> highestMaxReturn,
            List<Opportunity> fewestUnitsLeft,
            List<Opportunity> mostUnitsLeft,
            Map<String, Long> totalRemainingValueById,
            String returnBasisNote
    ) {
    }
}
