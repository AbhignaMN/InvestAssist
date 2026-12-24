package com.investassist.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "opportunities")
public class Opportunity {

    @Id
    @Column(name = "id", length = 20, nullable = false)
    private String id;

    @Column(name = "name", length = 150, nullable = false)
    private String name;

    @Column(name = "unit_price_inr", nullable = false)
    private int unitPriceInr;

    @Column(name = "units_left", nullable = false)
    private int unitsLeft;

    @Column(name = "expected_return_min_pct", nullable = false)
    private int expectedReturnMinPct;

    @Column(name = "expected_return_max_pct", nullable = false)
    private int expectedReturnMaxPct;

    @Column(name = "risk_level", length = 20, nullable = false)
    private String riskLevel;

    @Column(name = "lock_in_months", nullable = false)
    private int lockInMonths;

    @Column(name = "notes", columnDefinition = "TEXT", nullable = false)
    private String notes;

    protected Opportunity() {
        // Required by JPA
    }

    public Opportunity(
            String id,
            String name,
            int unitPriceInr,
            int unitsLeft,
            int expectedReturnMinPct,
            int expectedReturnMaxPct,
            String riskLevel,
            int lockInMonths,
            String notes
    ) {
        this.id = id;
        this.name = name;
        this.unitPriceInr = unitPriceInr;
        this.unitsLeft = unitsLeft;
        this.expectedReturnMinPct = expectedReturnMinPct;
        this.expectedReturnMaxPct = expectedReturnMaxPct;
        this.riskLevel = riskLevel;
        this.lockInMonths = lockInMonths;
        this.notes = notes;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public int getUnitPriceInr() {
        return unitPriceInr;
    }

    public int getUnitsLeft() {
        return unitsLeft;
    }

    public int getExpectedReturnMinPct() {
        return expectedReturnMinPct;
    }

    public int getExpectedReturnMaxPct() {
        return expectedReturnMaxPct;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    public int getLockInMonths() {
        return lockInMonths;
    }

    public String getNotes() {
        return notes;
    }
}
