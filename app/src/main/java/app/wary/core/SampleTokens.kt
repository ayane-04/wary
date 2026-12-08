package app.wary.core

import app.wary.seeker.Skr

object SampleTokens {
    const val BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"

    // The token in the demo video: its liquidity was pulled on 6 Dec 2026, so it shows what Wary reports after a rug.
    const val QRL = "3nQXLMi89qMiJSwFWfQiBpLAAEnuQHvdzQceLNyEc5an"

    class Sample(val symbol: String, val mint: String)

    val ALL = listOf(Sample("BONK", BONK), Sample("SKR", Skr.MINT), Sample("QRL", QRL))
}
