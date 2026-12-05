package app.wary.risk

// Sources and reasoning for every value: docs/verdict-rules.md.
object RiskRules {
    const val EXIT_LIQUIDITY_WARN_USD = 3_000.0
    const val EXIT_LIQUIDITY_FAIL_USD = 1_500.0

    const val LP_LOCK_WARN_PERCENT = 80.0
    const val LP_LOCK_FAIL_PERCENT = 20.0

    const val REMOVAL_WARN_SHARE = 0.1
    const val REMOVAL_FAIL_SHARE = 0.5

    const val TOP10_WARN_PERCENT = 50.0
    const val TOP10_FAIL_PERCENT = 70.0
    const val SINGLE_HOLDER_WARN_PERCENT = 20.0
    const val SINGLE_HOLDER_FAIL_PERCENT = 40.0
    const val MATURE_LISTED_DAYS = 30L
    const val MIN_HOLDERS = 100L

    const val DEV_WARN_PERCENT = 5.0
    const val DEV_FAIL_PERCENT = 15.0

    const val HONEYPOT_MIN_BUYERS = 25
    const val HONEYPOT_MAX_SELLERS = 1
    const val ONE_SIDED_MIN_BUYERS = 50
    const val ONE_SIDED_SELLER_RATIO = 0.1
    const val SELL_BUY_RATIO_WARN = 2.0
    const val SELL_PRESSURE_MIN_VOLUME_USD = 1_000.0
    const val VOLUME_TO_LIQUIDITY_WARN = 50.0
    const val STALE_TRADING_DAYS = 7L

    const val CRASH_24H_WARN_PERCENT = -50.0
    const val CRASH_24H_FAIL_PERCENT = -90.0
    const val CRASH_MIN_POOL_VOLUME_SHARE = 0.1
    const val DRAWDOWN_WARN = 0.8

    const val NEW_POOL_HOURS = 24L

    const val TRANSFER_FEE_FAIL_BPS = 500

    const val GT_SCORE_LOW = 50.0
    const val GT_SCORE_HEALTHY = 70.0

    const val WARNINGS_FOR_DANGER = 3
}
