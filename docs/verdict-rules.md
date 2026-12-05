# How Wary reaches a verdict

Each report runs up to 20 checks on live data: Coingecko's onchain API, and the token's mint account read
over Solana RPC. Every check shows its value, the field it came from and when it was read. A check
passes, warns, fails, or adds information that never changes the verdict.

No tool publishes all of its thresholds. GeckoTerminal says it does not publish its weights, and Jupiter
keeps its verification thresholds private. So each number below either cites a source or is marked
**judgment**.

## Combining the checks

| Verdict | When |
|---|---|
| High risk | Any check fails, or 3 or more warn (**judgment**) |
| Caution | 1 or 2 warnings, or the mint and freeze authorities could not be read |
| No red flags found | Everything else |
| Not enough data | No market data and no mint account |

Wary counts flags instead of adding up weights. Nobody publishes their weights, so any weighting would be
invented. RugCheck's additive score works out the same way: an active mint authority alone puts a token past
its danger line. Buying a token rated Caution or High risk needs an explicit acknowledgement. Selling never
does.

## Checks

| Check | Warn | Fail | Source |
|---|---|---|---|
| Mint authority (RPC) | | Set | RugCheck rates "Mint Authority still enabled" as danger [1]. Jupiter Shield only marks it info [3]. Wary follows RugCheck. |
| Freeze authority (RPC) | | Set | RugCheck: danger [1]. Jupiter Shield: warning [3] |
| Token-2022 extensions (RPC) | Pause authority; transfer-hook authority with no program; transfer fee up to 5%; fee authority; mint-close authority | Permanent delegate; non-transferable; accounts frozen by default; transfers paused; transfer-hook program; fee above 5% | Jupiter Shield marks a permanent delegate critical and transfer fees a warning [3]. The 5% line is **judgment**. |
| Honeypot flag | | `is_honeypot` is "yes" | Coingecko. Its honeypot data is "Not supported for Solana", so this rarely fires. |
| Copycat (unlisted tokens only) | Same ticker as a top-1,000 Coingecko coin that has no Solana mint | Same ticker as a top-1,000 coin whose Solana mint is different | Jupiter: a token named "USDC" with a different address "is a fake" [10]. The rank cut-off is **judgment**. |
| Exit liquidity (the side sellers receive) | Below $3,000 | Below $1,500 | RugCheck "Low Liquidity". Its score equals 3,000 minus the USD value in 69 of 69 samples (inferred) [1]. Solidus Labs calls pools under $1,000 "essentially worthless" [8]. |
| LP lock, main pool | Below 80% | Below 20% | RugCheck web app constants `LP_LOCK_WARN_PCT = 80` and `LP_LOCK_DANGER_PCT = 20` [1] |
| Liquidity pulled in 24h (PumpSwap and Meteora DAMM v2 pools) | 10% or more of the pool | 50% or more | **judgment** |
| Top 10 holders, pools excluded | Above 50% | Above 70% | RugCheck: "The top 10 users hold more than 50% / 70% token supply" [1]. Jupiter and Solana Tracker use 15% [4, 2], which would flag BONK at 40.8%. |
| Largest holder, pools excluded | 20% or more | 40% or more | Inferred from RugCheck's "Single holder ownership" levels in 77 live reports [1] |
| Developer holdings | Above 5% | 15% or more | Solana Tracker: above 5% is a warning [2]. Jupiter's token page: "15% or more" [4]. |
| Holder count | Below 100 | | **judgment** |
| Buyers vs sellers, 24h | 50+ buyers and sellers below 10% of that; or twice as much sold as bought (at least $1,000 traded) | 25+ buyers and at most 1 seller, on a pool at least 1 hour old | **judgment** |
| Price action | Down 50% in 24h on any pool with at least a tenth of the main pool's volume, or 80% below the week's high | Down 90% in 24h | Solana Tracker flags a 50% fall in 24h [2]. A 90% fall is the rug label in [7]. Using it as a one-day fail, and the volume cut-off, are **judgment**. |
| Age of the first pool | Under 24 hours | | Most rug pulls happen in the first 24 hours [7] |
| Volume vs liquidity | 24h volume 50 times liquidity or more, after day one | | Birdeye's wash-trading guide, which calls one signal alone weak [5] |
| Launchpad | Still on a bonding curve | | Solana Tracker: "Incomplete bonding curve" [2]. Published studies put pump.fun's graduation rate at 0.6% to 3.1% [11]. |
| Trading activity | No trades in 24h, or none for 7 days | | **judgment** |
| GeckoTerminal score | Below 50 | | Coingecko's bands: 70 to 100 healthy, 50 to 70 middle, below 50 low [6] |
| Listing | Information only | | Being listed on Coingecko or verified on GeckoTerminal is not an endorsement |

### Exceptions

- **Known issuers** (USDC, EURC, USDT, PYUSD, USDG, JitoSOL, mSOL, Wormhole WETH, wSOL and SKR by mint
  address; xStocks by Backed's mint, freeze and delegate keys; other tokenized stocks by their Coingecko
  category). For these, authority and extension findings are shown as information. Tickers are never
  trusted. The authorities were checked on-chain on 2026-12-05.
- **Holder lists** leave out pool vaults, bonding curves and the incinerator before anything is summed.
  Coingecko's own top-10 figure includes them, so when Wary has only that figure it can warn but not fail.
- **Coingecko-listed tokens trading for 30+ days** can only get a warning for concentration, because
  exchange wallets inflate it (**judgment**).
- **Tokens still on a launchpad curve** skip the liquidity, LP-lock, age and holder-count checks.
- **Concentrated-liquidity pools** (Orca, Raydium CLMM, Meteora DLMM) skip the LP-lock check. Their
  positions are NFTs, and BONK's Orca pool reports 0% locked.

## Swap price check

Before a swap, Wary values both sides of Jupiter's quote at Coingecko prices
(`simple/networks/solana/token_price`).

| Result | When |
|---|---|
| In line | You lose less than 2% of the value, or gain up to 5% |
| Information | You gain more than 5%: the price is probably moving fast |
| Warn | You lose 2% to 8%, or the price impact is 2% or more |
| Fail | You lose 8% or more, or the price impact is 10% or more |
| Unknown | Coingecko has no price for one side, and the price impact is under 2% |

These bands are **judgment**. Jupiter's `/order` fee is 0 to 10 bps, and 50 bps for tokens under a day
old [9]. So most of a larger gap is price impact or a stale price.

## Sources

1. RugCheck report API and web app, https://rugcheck.xyz (sampled 2026-12-05)
2. Solana Tracker, "Solana Token Risk Score: How It's Calculated", https://docs.solanatracker.io/data-api/risk
3. Jupiter Shield API, live responses for 559 tokens (2026-12-05)
4. Jupiter, "Token Pages on Jupiter", https://docs.jup.ag/user-docs/trade/spot/token-page
5. Birdeye, "Wash Trading Detector", https://data.birdeye.so/docs/use-cases/risk-and-integrity/wash-trading-detector
6. Coingecko, "What is the GT Score?", https://support.coingecko.com/articles/4338257779-what-is-the-gt-score-how-is-the-gt-score-calculated
7. "Early Rug Pull Detection on Solana", arXiv:2611.13342, https://arxiv.org/abs/2611.13342
8. Solidus Labs, Solana rug pulls report, https://www.soliduslabs.com/reports/solana-rug-pulls-pump-dumps-crypto-compliance
9. Jupiter Swap API fees, https://developers.jup.ag/docs/swap/order-and-execute
10. Jupiter, "Scams, rug pulls and fake tokens", https://docs.jup.ag/user-docs/guides/safety/scams-rug-pulls-and-fake-tokens
11. Coinpaprika, "What Does Token Graduation Mean?" (October 2026), https://coinpaprika.com/education/token-graduation-mean-numbers/
