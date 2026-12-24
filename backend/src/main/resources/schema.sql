CREATE TABLE IF NOT EXISTS opportunities (
    id VARCHAR(20) PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    unit_price_inr INTEGER NOT NULL CHECK (unit_price_inr > 0),
    units_left INTEGER NOT NULL CHECK (units_left >= 0),
    expected_return_min_pct INTEGER NOT NULL CHECK (expected_return_min_pct >= 0),
    expected_return_max_pct INTEGER NOT NULL CHECK (expected_return_max_pct >= expected_return_min_pct),
    risk_level VARCHAR(20) NOT NULL CHECK (risk_level IN ('low', 'medium', 'high')),
    lock_in_months INTEGER NOT NULL CHECK (lock_in_months >= 0),
    notes TEXT NOT NULL
);
