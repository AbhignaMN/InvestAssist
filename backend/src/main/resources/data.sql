INSERT INTO opportunities (
    id,
    name,
    unit_price_inr,
    units_left,
    expected_return_min_pct,
    expected_return_max_pct,
    risk_level,
    lock_in_months,
    notes
) VALUES
    (
        'OPP-101',
        'Bengaluru Cold Storage Fund',
        25000,
        40,
        9,
        11,
        'low',
        24,
        'Units can be sold back only after lock-in, subject to buyer availability.'
    ),
    (
        'OPP-102',
        'Vintage Whisky Cask Pool',
        50000,
        3,
        12,
        16,
        'medium',
        60,
        'No early exit.'
    ),
    (
        'OPP-103',
        'Indie Film Slate 2027',
        10000,
        500,
        0,
        30,
        'high',
        36,
        'Returns depend on box office and capital can be lost.'
    )
ON CONFLICT (id) DO NOTHING;
