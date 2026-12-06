package app.wary.risk

import app.wary.core.Format
import app.wary.core.SolanaAddress
import app.wary.data.cg.Holder
import app.wary.data.cg.LiquidityKind
import app.wary.data.cg.TradeKind
import app.wary.data.cg.YesNo
import app.wary.solana.MintAccount
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.max

class RiskEngine {
    fun evaluate(s: TokenSnapshot, now: Instant): Verdict {
        val ctx = Context(s, now)
        val checks = listOfNotNull(
            mintAuthority(ctx),
            freezeAuthority(ctx),
            tokenExtensions(ctx),
            honeypot(ctx),
            impersonation(ctx),
            exitLiquidity(ctx),
            lpLock(ctx),
            liquidityRemovals(ctx),
            holderConcentration(ctx),
            largestHolder(ctx),
            developerHolding(ctx),
            holderCount(ctx),
            tradePattern(ctx),
            priceCrash(ctx),
            poolAge(ctx),
            washTrading(ctx),
            launchpad(ctx),
            tradingActivity(ctx),
            gtScore(ctx),
            listing(ctx),
        )
        return combine(s, checks)
    }

    private class Context(val s: TokenSnapshot, val now: Instant) {
        val issuer: KnownIssuers.Issuer? = KnownIssuers.of(s.mint)
            ?: KnownIssuers.xStock(s.symbol, s.mintAccount)
            ?: KnownIssuers.tokenizedStock(s.symbol, s.info?.gtCategoryIds.orEmpty())
        val launchpad = s.launchpad
        val onCurve: Boolean = s.onLaunchpadCurve
        val pools = s.market?.topPools.orEmpty()
        val oldestPool: Instant? = pools.mapNotNull { it.createdAt }.minOrNull()
        val ageDays: Long? = oldestPool?.let { Duration.between(it, now).toDays() }
        val listed: Boolean = (s.info?.coingeckoCoinId ?: s.market?.coingeckoCoinId) != null
        val matureListed: Boolean = listed && (ageDays ?: 0) >= RiskRules.MATURE_LISTED_DAYS

        val excludedHolderAddresses: Set<String> = buildSet {
            pools.forEach { add(it.address) }
            launchpad?.migratedPoolAddress?.let(::add)
            s.liquidityEventsPool?.let(::add)
            s.mainPoolDetail?.address?.let(::add)
            add(BURN_ADDRESS)
        }

        fun isPoolOrBurn(h: Holder): Boolean {
            if (h.address in excludedHolderAddresses) return true
            val label = h.label?.lowercase() ?: return false
            return POOL_LABEL_HINTS.any { it in label }
        }
    }

    private fun combine(s: TokenSnapshot, checks: List<CheckResult>): Verdict {
        val fails = checks.filter { it.status == CheckStatus.FAIL }
        val warns = checks.filter { it.status == CheckStatus.WARN }
        val passes = checks.count { it.status == CheckStatus.PASS }
        val noMarketData = s.info == null && s.market == null
        val authoritiesUnknown = checks.filter { it.id == "mint-authority" || it.id == "freeze-authority" }
            .let { a -> a.isEmpty() || a.all { it.status == CheckStatus.UNKNOWN } }
        val level = when {
            fails.isNotEmpty() -> VerdictLevel.DANGER
            warns.size >= RiskRules.WARNINGS_FOR_DANGER -> VerdictLevel.DANGER
            noMarketData && s.mintAccount == null -> VerdictLevel.UNKNOWN
            warns.isNotEmpty() -> VerdictLevel.CAUTION
            noMarketData -> VerdictLevel.UNKNOWN
            authoritiesUnknown -> VerdictLevel.CAUTION
            else -> VerdictLevel.CLEAR
        }
        val title = when (level) {
            VerdictLevel.DANGER -> "High risk"
            VerdictLevel.CAUTION -> "Caution"
            VerdictLevel.CLEAR -> "No red flags found"
            VerdictLevel.UNKNOWN -> "Not enough data"
        }
        fun plural(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
        val headline = when {
            level == VerdictLevel.DANGER && fails.isEmpty() -> plural(warns.size, "warning") + " together"
            level == VerdictLevel.DANGER -> plural(fails.size, "red flag") + if (warns.isNotEmpty()) ", " + plural(warns.size, "warning") else ""
            level == VerdictLevel.CAUTION && warns.isEmpty() -> "Couldn't verify who controls the token"
            level == VerdictLevel.CAUTION -> plural(warns.size, "warning") + ", no red flags"
            level == VerdictLevel.CLEAR -> "All ${plural(passes, "check")} with data passed"
            noMarketData -> "Coingecko has no market data for this token yet"
            else -> "Key data is missing"
        }
        val reasons = (fails + warns).map { it.summary }.take(3)
        return Verdict(level, title, headline, reasons, checks)
    }

    private fun mintAuthority(c: Context): CheckResult {
        val s = c.s
        val chain = s.mintAccount
        val cgFlag = s.info?.mintAuthority ?: YesNo.UNKNOWN
        val active: Boolean? = when {
            chain != null -> chain.mintAuthority != null
            cgFlag == YesNo.YES -> true
            cgFlag == YesNo.NO -> false
            // Coingecko returns null for some tokens that do have an authority (PYUSD): null means unknown.
            else -> null
        }
        val evidence = buildList {
            chain?.let { add(rpcEvidence("Mint authority", it.mintAuthority ?: "None (revoked)", "mint.mint_authority", s.fetchedAt)) }
            if (cgFlag != YesNo.UNKNOWN) add(cg("Mint authority", cgFlag.name.lowercase(), INFO, "mint_authority", s.fetchedAt))
        }
        val issuer = c.issuer
        return when {
            active == null -> CheckResult("mint-authority", "Mint authority", CheckStatus.UNKNOWN, "Couldn't read whether new tokens can be minted.", evidence)
            active && issuer != null -> CheckResult(
                "mint-authority", "Mint authority", CheckStatus.INFO,
                "${issuer.issuer.replaceFirstChar { it.uppercase() }} can mint new ${issuer.symbol}, as expected for a ${issuer.kind}.", evidence,
            )
            active -> CheckResult(
                "mint-authority", "Mint authority", CheckStatus.FAIL,
                "The creator can still mint unlimited new tokens and dump them on holders.", evidence,
                explainer = "Coingecko: “a mintable contract poses a risk if the owner abuses the function to mint a large supply of tokens and sell them into the liquidity pool.” RugCheck rates an active mint authority as danger on its own.",
            )
            else -> CheckResult("mint-authority", "Mint authority", CheckStatus.PASS, "Supply is fixed: the mint authority is revoked.", evidence)
        }
    }

    private fun freezeAuthority(c: Context): CheckResult {
        val s = c.s
        val chain = s.mintAccount
        val cgFlag = s.info?.freezeAuthority ?: YesNo.UNKNOWN
        val active: Boolean? = when {
            chain != null -> chain.freezeAuthority != null
            cgFlag == YesNo.YES -> true
            cgFlag == YesNo.NO -> false
            else -> null
        }
        val evidence = buildList {
            chain?.let { add(rpcEvidence("Freeze authority", it.freezeAuthority ?: "None (revoked)", "mint.freeze_authority", s.fetchedAt)) }
            if (cgFlag != YesNo.UNKNOWN) add(cg("Freeze authority", cgFlag.name.lowercase(), INFO, "freeze_authority", s.fetchedAt))
        }
        val issuer = c.issuer
        return when {
            active == null -> CheckResult("freeze-authority", "Freeze authority", CheckStatus.UNKNOWN, "Couldn't read whether accounts can be frozen.", evidence)
            active && issuer != null -> CheckResult(
                "freeze-authority", "Freeze authority", CheckStatus.INFO,
                "${issuer.issuer.replaceFirstChar { it.uppercase() }} can freeze ${issuer.symbol} accounts, standard for a ${issuer.kind}.", evidence,
            )
            active -> CheckResult(
                "freeze-authority", "Freeze authority", CheckStatus.FAIL,
                "The creator can freeze your tokens so you can't sell them.", evidence,
                explainer = "Coingecko: freezing “grants the owner the power to prevent users from moving or selling their tokens, which is often used in malicious scenarios to lock funds indefinitely.”",
            )
            else -> CheckResult("freeze-authority", "Freeze authority", CheckStatus.PASS, "No one can freeze holders' tokens.", evidence)
        }
    }

    private fun tokenExtensions(c: Context): CheckResult? {
        val s = c.s
        val m = s.mintAccount ?: return null
        val issuer = c.issuer
        if (!m.isToken2022) {
            return CheckResult(
                "token-extensions", "Token program", CheckStatus.PASS,
                "Standard SPL token: transfer fees, transfer hooks and a permanent delegate are impossible.",
                listOf(rpcEvidence("Owner program", "SPL Token", "account.owner", s.fetchedAt)),
            )
        }
        val fails = mutableListOf<String>()
        val warns = mutableListOf<String>()
        val evidence = mutableListOf(rpcEvidence("Owner program", "Token-2022", "account.owner", s.fetchedAt))
        m.permanentDelegate?.let {
            fails += "a permanent delegate can take or burn tokens from any wallet"
            evidence += rpcEvidence("Permanent delegate", it, "PermanentDelegate.delegate", s.fetchedAt)
        }
        if (m.nonTransferable) {
            fails += "the token can't be transferred or sold"
            evidence += rpcEvidence("Non-transferable", "Yes", "NonTransferable", s.fetchedAt)
        }
        if (m.defaultAccountStateFrozen) {
            fails += "new token accounts start frozen"
            evidence += rpcEvidence("Default account state", "Frozen", "DefaultAccountState.state", s.fetchedAt)
        }
        if (m.paused) {
            fails += "transfers are paused right now"
            evidence += rpcEvidence("Paused", "Yes", "PausableConfig.paused", s.fetchedAt)
        } else if (m.pausableAuthority != null) {
            warns += "the issuer can pause all transfers"
            evidence += rpcEvidence("Pause authority", m.pausableAuthority, "PausableConfig.authority", s.fetchedAt)
        }
        if (m.transferHookProgram != null) {
            fails += "custom code runs on every transfer and could block sells"
            evidence += rpcEvidence("Transfer hook program", m.transferHookProgram, "TransferHook.program_id", s.fetchedAt)
        } else if (m.transferHookAuthority != null) {
            warns += "a transfer hook can be switched on later"
            evidence += rpcEvidence("Transfer hook authority", m.transferHookAuthority, "TransferHook.authority", s.fetchedAt)
        }
        if (MintAccount.ExtensionType.TransferFeeConfig in m.extensions) {
            val feeBps = max(m.transferFeeBps ?: 0, m.olderTransferFeeBps ?: 0)
            when {
                feeBps > RiskRules.TRANSFER_FEE_FAIL_BPS -> fails += "${Format.percent(feeBps / 100.0, 2)} is taken on every transfer"
                feeBps > 0 -> warns += "${Format.percent(feeBps / 100.0, 2)} is taken on every transfer"
                m.transferFeeConfigAuthority != null -> warns += "the owner can add a transfer fee later"
            }
            evidence += rpcEvidence("Transfer fee", "$feeBps bps", "TransferFeeConfig.newer_transfer_fee.transfer_fee_basis_points", s.fetchedAt)
        }
        m.mintCloseAuthority?.let {
            warns += "the token's mint account can be closed"
            evidence += rpcEvidence("Mint close authority", it, "MintCloseAuthority.close_authority", s.fetchedAt)
        }
        val status = when {
            issuer != null && (fails.isNotEmpty() || warns.isNotEmpty()) -> CheckStatus.INFO
            fails.isNotEmpty() -> CheckStatus.FAIL
            warns.isNotEmpty() -> CheckStatus.WARN
            else -> CheckStatus.PASS
        }
        val summary = when {
            fails.isEmpty() && warns.isEmpty() -> "Token-2022 token without risky extensions (no fee, hook, delegate or frozen default)."
            issuer != null -> "Compliance controls held by ${issuer.issuer}: " + (fails + warns).joinToString("; ") + "."
            else -> (fails + warns).joinToString("; ").replaceFirstChar { it.uppercase() } + "."
        }
        return CheckResult(
            "token-extensions", "Token-2022 extensions", status, summary, evidence,
            explainer = "Token-2022 lets a creator attach powers to a token. Jupiter Shield treats a permanent delegate as critical; Orca warns such extensions “pose more risks than benefits”. Token-2022 itself is normal: pump.fun creates every new coin with it.",
        )
    }

    private fun honeypot(c: Context): CheckResult? {
        val s = c.s
        val flag = s.info?.isHoneypot ?: return null
        if (flag != YesNo.YES) return null
        return CheckResult(
            "honeypot", "Honeypot", CheckStatus.FAIL, "Flagged as a honeypot: buying works, selling doesn't.",
            listOf(cg("Honeypot", "yes", INFO, "is_honeypot", s.fetchedAt)),
        )
    }

    private fun impersonation(c: Context): CheckResult? {
        val s = c.s
        val look = s.lookalike ?: return null
        val rank = look.marketCapRank?.let { " (#$it on Coingecko)" } ?: ""
        val ev = listOfNotNull(
            cg("Listed coin with this ticker", "${look.name}$rank", "/search", "coins[].symbol", s.fetchedAt),
            look.solanaMint?.let { cg("Its real Solana mint", SolanaAddress.short(it, 6, 6), "/coins/{id}", "platforms.solana", s.fetchedAt) },
            cg("This token listed on Coingecko", "No", INFO, "coingecko_coin_id", s.fetchedAt),
        )
        return if (look.solanaMint != null) {
            CheckResult(
                "impersonation", "Copycat check", CheckStatus.FAIL,
                "Uses the ticker \$${look.symbol.uppercase()} of ${look.name}$rank, but it's a different token: a likely copycat.", ev,
                explainer = "The real ${look.name} on Solana is ${look.solanaMint}. Copycats reuse famous tickers so buyers grab the wrong token.",
            )
        } else {
            CheckResult(
                "impersonation", "Copycat check", CheckStatus.WARN,
                "Shares the ticker \$${look.symbol.uppercase()} with ${look.name}$rank, which is a different coin.", ev,
            )
        }
    }

    private fun exitLiquidity(c: Context): CheckResult? {
        val s = c.s
        val market = s.market ?: return null
        if (c.onCurve) return null
        // RugCheck's "Low Liquidity" measures the side sellers receive; reserve_in_usd counts both sides.
        val perSide = c.pools.mapNotNull { it.exitLiquidityUsd(s.mint) }
        val estimated = perSide.isEmpty()
        // total_reserve_in_usd is already one side, and a constant-product pool holds equal value on the other.
        val exit = if (!estimated) perSide.sum() else market.totalReserveUsd
        val tokenSide = market.totalReserveUsd
        if (exit == null) return CheckResult("exit-liquidity", "Liquidity", CheckStatus.UNKNOWN, "No liquidity figure available.")
        val ev = buildList {
            add(
                cg(
                    if (estimated) "Exit liquidity (est. equal to the token's side)" else "Exit liquidity (other side of pools)",
                    Format.usdCompact(exit), TOKEN,
                    if (estimated) "total_reserve_in_usd" else "included[pool].quote_token_liquidity_usd",
                    s.fetchedAt,
                ),
            )
            if (!estimated) tokenSide?.let { add(cg("This token's side of its pools", Format.usdCompact(it), TOKEN, "total_reserve_in_usd", s.fetchedAt)) }
        }
        val exitText = Format.usdCompact(exit)
        return when {
            exit < RiskRules.EXIT_LIQUIDITY_FAIL_USD -> CheckResult(
                "exit-liquidity", "Liquidity", CheckStatus.FAIL,
                "Only $exitText is available to sell into: you may not be able to get your money out.", ev,
                explainer = "This counts the other side of each pool (what sellers receive), as RugCheck's “Low Liquidity” does. Coingecko: with very low liquidity “even small trades can cause significant price fluctuations”.",
            )
            exit < RiskRules.EXIT_LIQUIDITY_WARN_USD -> CheckResult(
                "exit-liquidity", "Liquidity", CheckStatus.WARN,
                "Thin market: only $exitText available to sell into. Even small sells move the price a lot.", ev,
            )
            else -> CheckResult(
                "exit-liquidity", "Liquidity", CheckStatus.PASS,
                "$exitText available to sell into.", ev,
            )
        }
    }

    private fun lpLock(c: Context): CheckResult? {
        val s = c.s
        if (c.onCurve || c.issuer != null) return null
        val pool = s.mainPoolDetail ?: return null
        val locked = pool.lockedLiquidityPercent ?: return null
        // CLMM positions are NFTs, so an LP-lock figure doesn't apply (BONK's Orca pool reports 0%).
        if (pool.dexId in CONCENTRATED_LIQUIDITY_DEXES) return null
        val ev = listOf(cg("Locked or burned LP (${pool.name ?: "main pool"})", Format.percent(locked, 1), POOL, "locked_liquidity_percentage", s.fetchedAt))
        return when {
            locked < RiskRules.LP_LOCK_FAIL_PERCENT -> CheckResult(
                "lp-lock", "Liquidity lock", CheckStatus.FAIL,
                "Only ${Format.percent(locked, 0)} of the main pool's liquidity is locked: the creator can pull it at any time.", ev,
                explainer = "Coingecko: “Without a lock, the contract owner can perform a rug pull by withdrawing all paired assets at any moment.” RugCheck flags danger below 20% locked.",
            )
            locked < RiskRules.LP_LOCK_WARN_PERCENT -> CheckResult(
                "lp-lock", "Liquidity lock", CheckStatus.WARN,
                "${Format.percent(locked, 0)} of the main pool's liquidity is locked; the rest can be withdrawn.", ev,
            )
            else -> CheckResult("lp-lock", "Liquidity lock", CheckStatus.PASS, "${Format.percent(locked, 0)} of the main pool's liquidity is locked or burned.", ev)
        }
    }

    private fun liquidityRemovals(c: Context): CheckResult? {
        val s = c.s
        val events = s.liquidityEvents ?: return null
        val pool = c.pools.firstOrNull { it.address == s.liquidityEventsPool } ?: return null
        val since = c.now.minus(Duration.ofHours(24))
        val removed = events.filter { it.kind == LiquidityKind.REMOVE && it.timestamp.isAfter(since) }
        val removedUsd = removed.sumOf { it.volumeUsd ?: 0.0 }
        val current = pool.reserveUsd ?: 0.0
        val share = if (removedUsd > 0) removedUsd / (removedUsd + current) else 0.0
        val ev = buildList {
            add(cg("Removed from ${pool.name ?: "pool"} (24h)", Format.usdCompact(removedUsd), LIQ, "data[kind=remove].volume_in_usd", s.fetchedAt))
            add(cg("That pool's liquidity now", Format.usdCompact(current), TOKEN, "included[pool].reserve_in_usd", s.fetchedAt))
            removed.maxByOrNull { it.timestamp }?.let { add(cg("Latest removal", Format.ago(it.timestamp, c.now), LIQ, "data[].block_timestamp", it.timestamp)) }
        }
        return when {
            share >= RiskRules.REMOVAL_FAIL_SHARE -> CheckResult(
                "liquidity-removed", "Liquidity pulled", CheckStatus.FAIL,
                "${Format.usdCompact(removedUsd)} of liquidity was pulled from its pool in the last 24h (${Format.percent(share * 100, 0)} of it). This is how rug pulls happen.", ev,
            )
            share >= RiskRules.REMOVAL_WARN_SHARE -> CheckResult(
                "liquidity-removed", "Liquidity pulled", CheckStatus.WARN,
                "${Format.usdCompact(removedUsd)} of liquidity was removed from its pool in the last 24h.", ev,
            )
            else -> CheckResult("liquidity-removed", "Liquidity pulled", CheckStatus.PASS, "No significant liquidity removed in the last 24h.", ev)
        }
    }

    private fun holderConcentration(c: Context): CheckResult? {
        val s = c.s
        val holders = s.topHolders?.holders
        if (holders != null && holders.isNotEmpty()) {
            val people = holders.filterNot(c::isPoolOrBurn).sortedBy { it.rank }
            if (people.isEmpty()) return null
            val top10 = people.take(10).sumOf { it.percent ?: 0.0 }
            val excluded = holders.size - people.size
            val asOf = s.topHolders.updatedAt ?: s.fetchedAt
            val ev = listOf(
                cg("Top 10 wallets (pools, curves, burn excluded)", Format.percent(top10), HOLDERS, "holders[].percentage", asOf),
                cg("Excluded as pools/burn", "$excluded of ${holders.size}", HOLDERS, "holders[].address, label", asOf),
            )
            return concentrationResult(c, top10, ev, fromHolderList = true)
        }
        // Coingecko's top_10 includes pool and bonding-curve vaults, so on its own it may only warn.
        if (c.onCurve) return null
        val top10 = s.info?.top10Percent ?: return null
        val ev = listOf(cg("Top 10 holders (may include pools)", Format.percent(top10), INFO, "holders.distribution_percentage.top_10", s.info.holdersUpdatedAt ?: s.fetchedAt))
        return concentrationResult(c, top10, ev, fromHolderList = false)
    }

    private fun concentrationResult(c: Context, top10: Double, ev: List<Evidence>, fromHolderList: Boolean): CheckResult {
        val issuer = c.issuer
        val canFail = fromHolderList && !c.matureListed
        return when {
            issuer != null && top10 > RiskRules.TOP10_WARN_PERCENT -> CheckResult(
                "holder-concentration", "Holder concentration", CheckStatus.INFO,
                "Top 10 wallets hold ${Format.percent(top10)}; for ${issuer.symbol} these are mostly exchanges, custodians and protocols.", ev,
            )
            top10 > RiskRules.TOP10_FAIL_PERCENT && canFail -> CheckResult(
                "holder-concentration", "Holder concentration", CheckStatus.FAIL,
                "The top 10 wallets hold ${Format.percent(top10)} of the supply: a few sellers can crash the price.", ev,
                explainer = "RugCheck flags danger when the top 10 holders own more than 70%. Pools, bonding curves and burn addresses are excluded first, since they aren't people who can sell.",
            )
            top10 > RiskRules.TOP10_WARN_PERCENT -> CheckResult(
                "holder-concentration", "Holder concentration", CheckStatus.WARN,
                "The top 10 wallets hold ${Format.percent(top10)} of the supply" + if (!fromHolderList) " (Coingecko's figure may include pools)." else ".", ev,
            )
            else -> CheckResult("holder-concentration", "Holder concentration", CheckStatus.PASS, "Ownership is spread out: the top 10 wallets hold ${Format.percent(top10)}.", ev)
        }
    }

    private fun largestHolder(c: Context): CheckResult? {
        val s = c.s
        if (c.issuer != null) return null
        val holders = s.topHolders?.holders ?: return null
        val top = holders.filterNot(c::isPoolOrBurn).maxByOrNull { it.percent ?: 0.0 } ?: return null
        val pct = top.percent ?: return null
        val who = top.label ?: "One wallet (${SolanaAddress.short(top.address)})"
        val ev = listOf(cg("Largest holder${top.label?.let { " ($it)" } ?: ""}", Format.percent(pct, 2), HOLDERS, "holders[].percentage", s.topHolders.updatedAt ?: s.fetchedAt))
        return when {
            pct >= RiskRules.SINGLE_HOLDER_FAIL_PERCENT && !c.matureListed -> CheckResult(
                "largest-holder", "Largest holder", CheckStatus.FAIL,
                "$who holds ${Format.percent(pct)} of the supply and could crash the price alone.", ev,
            )
            pct >= RiskRules.SINGLE_HOLDER_WARN_PERCENT -> CheckResult(
                "largest-holder", "Largest holder", CheckStatus.WARN,
                "$who holds ${Format.percent(pct)} of the supply.", ev,
            )
            else -> CheckResult("largest-holder", "Largest holder", CheckStatus.PASS, "No single wallet holds more than ${Format.percent(pct)} (pools excluded).", ev)
        }
    }

    private fun developerHolding(c: Context): CheckResult? {
        val s = c.s
        val pct = s.info?.developerHoldingPercent ?: return null
        val ev = listOf(cg("Developer wallet holds", Format.percent(pct, 2), INFO, "developer_holding_percentage", s.fetchedAt))
        return when {
            pct >= RiskRules.DEV_FAIL_PERCENT -> CheckResult(
                "developer-holding", "Developer holdings", CheckStatus.FAIL,
                "The creator's wallet still holds ${Format.percent(pct)} of the supply: one sell could crash it.", ev,
                explainer = "Coingecko: “a disproportionately high share of tokens held by developers increases the risk of a sudden exit by the team.” Jupiter's safety card fails at 15%.",
            )
            pct > RiskRules.DEV_WARN_PERCENT -> CheckResult(
                "developer-holding", "Developer holdings", CheckStatus.WARN,
                "The creator's wallet holds ${Format.percent(pct)} of the supply.", ev,
            )
            else -> CheckResult("developer-holding", "Developer holdings", CheckStatus.PASS, "The creator's wallet holds ${Format.percent(pct, 2)} of the supply.", ev)
        }
    }

    private fun holderCount(c: Context): CheckResult? {
        val s = c.s
        if (c.onCurve) return null
        val count = s.info?.holdersCount ?: return null
        val ev = listOf(cg("Holders", Format.count(count), INFO, "holders.count", s.info.holdersUpdatedAt ?: s.fetchedAt))
        return if (count < RiskRules.MIN_HOLDERS) {
            CheckResult("holder-count", "Holders", CheckStatus.WARN, "Only ${Format.count(count)} wallets hold this token.", ev)
        } else {
            CheckResult("holder-count", "Holders", CheckStatus.PASS, "${Format.count(count)} wallets hold this token.", ev)
        }
    }

    private fun tradePattern(c: Context): CheckResult? {
        val s = c.s
        val pool = s.topPool
        val txns = pool?.transactions?.get("h24")
        val buyers = txns?.buyers ?: txns?.buys
        val sellers = txns?.sellers ?: txns?.sells
        val poolAgeHours = pool?.createdAt?.let { Duration.between(it, c.now).toHours() } ?: 0
        val poolEv = if (pool != null && txns != null) {
            listOf(cg("Buyers / sellers 24h (${pool.name ?: "main pool"})", "${buyers ?: "?"} / ${sellers ?: "?"}", TOKEN, "included[pool].transactions.h24", s.fetchedAt))
        } else emptyList()

        if (buyers != null && sellers != null) {
            if (buyers >= RiskRules.HONEYPOT_MIN_BUYERS && sellers <= RiskRules.HONEYPOT_MAX_SELLERS && poolAgeHours >= 1) {
                return CheckResult(
                    "trade-pattern", "Buyers vs sellers", CheckStatus.FAIL,
                    "$buyers wallets bought in 24h but only $sellers sold: selling may be blocked (honeypot pattern).", poolEv,
                )
            }
            if (buyers >= RiskRules.ONE_SIDED_MIN_BUYERS && sellers.toDouble() / buyers < RiskRules.ONE_SIDED_SELLER_RATIO) {
                return CheckResult(
                    "trade-pattern", "Buyers vs sellers", CheckStatus.WARN,
                    "Many buyers, almost no sellers ($buyers vs $sellers in 24h). Make sure you can sell.", poolEv,
                )
            }
        }

        // The latest 300 trades of a busy token span only minutes, so prefer the main pool's 24h split.
        val detail = s.mainPoolDetail
        val buy24 = detail?.buyVolumeUsd?.get("h24")
        val sell24 = detail?.sellVolumeUsd?.get("h24")
        var buyUsd: Double
        var sellUsd: Double
        val ev: List<Evidence>
        val window: String
        if (buy24 != null && sell24 != null) {
            buyUsd = buy24
            sellUsd = sell24
            window = "24h, ${detail.name ?: "main pool"}"
            ev = poolEv + listOf(
                cg("Sold in 24h", Format.usdCompact(sellUsd), POOL, "sell_volume_usd.h24", s.fetchedAt),
                cg("Bought in 24h", Format.usdCompact(buyUsd), POOL, "buy_volume_usd.h24", s.fetchedAt),
            )
        } else {
            val trades = s.trades
            val span = trades?.takeIf { it.isNotEmpty() }?.let { Duration.between(it.minOf { t -> t.timestamp }, s.fetchedAt) }
            if (trades.isNullOrEmpty() || span == null || span.toHours() < MIN_TRADE_WINDOW_HOURS) {
                return if (poolEv.isNotEmpty()) CheckResult("trade-pattern", "Buyers vs sellers", CheckStatus.PASS, "Buyers and sellers both active in the last 24h.", poolEv) else null
            }
            buyUsd = trades.filter { it.kind == TradeKind.BUY }.sumOf { it.volumeUsd }
            sellUsd = trades.filter { it.kind == TradeKind.SELL }.sumOf { it.volumeUsd }
            window = "last ${Format.age(span)}"
            ev = poolEv + listOf(
                cg("Sold (${trades.count { it.kind == TradeKind.SELL }} trades)", Format.usdCompact(sellUsd), TRADES, "data[kind=sell].volume_in_usd", s.fetchedAt),
                cg("Bought (${trades.count { it.kind == TradeKind.BUY }} trades)", Format.usdCompact(buyUsd), TRADES, "data[kind=buy].volume_in_usd", s.fetchedAt),
            )
        }
        val total = buyUsd + sellUsd
        if (total < RiskRules.SELL_PRESSURE_MIN_VOLUME_USD) {
            return CheckResult("trade-pattern", "Buyers vs sellers", CheckStatus.INFO, "Very little trading: ${Format.usdCompact(total)} traded ($window).", ev)
        }
        val ratio = if (buyUsd > 0) sellUsd / buyUsd else Double.POSITIVE_INFINITY
        if (c.issuer != null) {
            return CheckResult(
                "trade-pattern", "Buyers vs sellers", CheckStatus.INFO,
                "${Format.usdCompact(buyUsd)} bought, ${Format.usdCompact(sellUsd)} sold ($window).", ev,
            )
        }
        return if (ratio >= RiskRules.SELL_BUY_RATIO_WARN) {
            CheckResult(
                "trade-pattern", "Buyers vs sellers", CheckStatus.WARN,
                "Heavy selling: ${Format.usdCompact(sellUsd)} sold vs ${Format.usdCompact(buyUsd)} bought ($window).", ev,
            )
        } else {
            CheckResult(
                "trade-pattern", "Buyers vs sellers", CheckStatus.PASS,
                "Two-way market: ${Format.usdCompact(buyUsd)} bought, ${Format.usdCompact(sellUsd)} sold ($window).", ev,
            )
        }
    }

    private fun priceCrash(c: Context): CheckResult? {
        val s = c.s
        // Worst active pool, not the busiest: one pool can crash while another still trades higher. Each pool
        // measures from its own first price, so pools with under a tenth of the main pool's volume are left out:
        // a side pool opened at a stale price "falls" as soon as it is arbitraged.
        val main = s.topPool
        val minVolume = (main?.volumeUsd?.get("h24") ?: 0.0) * RiskRules.CRASH_MIN_POOL_VOLUME_SHARE
        val worst = c.pools
            .filter { (it.volumeUsd["h24"] ?: 0.0).let { v -> v > 0 && v >= minVolume } && it.priceChange["h24"] != null }
            .minByOrNull { it.priceChange["h24"]!! }
        val change24 = worst?.priceChange?.get("h24")
        val mainChange = main?.priceChange?.get("h24")
        val where = when {
            worst == null || main == null || worst.address == main.address -> ""
            mainChange != null -> " in one of its pools (main pool ${Format.percentSigned(mainChange)})"
            else -> " in one of its pools"
        }
        val candles = s.candles.orEmpty()
        val high = candles.maxOfOrNull { it.high }
        val last = candles.lastOrNull()?.close ?: s.priceUsd
        val drawdown = if (high != null && last != null && high > 0) 1 - last / high else null
        if (change24 == null && drawdown == null) return null
        val span = candles.firstOrNull()?.let { Format.age(Duration.between(it.time, s.fetchedAt)) }
        val ev = buildList {
            if (worst != null && change24 != null) {
                add(cg("Price change 24h (${worst.name ?: "pool"})", Format.percentSigned(change24), TOKEN, "included[pool].price_change_percentage.h24", s.fetchedAt))
            }
            if (drawdown != null && span != null) add(cg("Below its high of the last $span", Format.percent(drawdown * 100, 0), OHLCV, "ohlcv_list[].high", s.fetchedAt))
        }
        return when {
            change24 != null && change24 <= RiskRules.CRASH_24H_FAIL_PERCENT -> CheckResult(
                "price-crash", "Price action", CheckStatus.FAIL, "The price collapsed ${Format.percent(-change24, 0)} in 24 hours$where.", ev,
            )
            change24 != null && change24 <= RiskRules.CRASH_24H_WARN_PERCENT -> CheckResult(
                "price-crash", "Price action", CheckStatus.WARN, "The price fell ${Format.percent(-change24, 0)} in 24 hours$where.", ev,
            )
            drawdown != null && drawdown >= RiskRules.DRAWDOWN_WARN && span != null -> CheckResult(
                "price-crash", "Price action", CheckStatus.WARN, "Down ${Format.percent(drawdown * 100, 0)} from its high of the last $span.", ev,
            )
            else -> CheckResult(
                "price-crash", "Price action", CheckStatus.PASS,
                "No crash: " + (change24?.let { "${Format.percentSigned(it)} in 24h" } ?: "within ${Format.percent((drawdown ?: 0.0) * 100, 0)} of its recent high") + ".", ev,
            )
        }
    }

    private fun poolAge(c: Context): CheckResult? {
        if (c.onCurve) return null
        val created = c.oldestPool ?: return null
        val age = Duration.between(created, c.now)
        val ev = listOf(cg("Oldest pool created", Format.ago(created, c.now), TOKEN, "included[pool].pool_created_at", created))
        return if (age.toHours() < RiskRules.NEW_POOL_HOURS) {
            CheckResult(
                "pool-age", "Age", CheckStatus.WARN,
                "Brand new: its first pool opened ${Format.age(age)} ago. Most rug pulls happen on day one.", ev,
            )
        } else {
            CheckResult("pool-age", "Age", CheckStatus.PASS, "Trading for ${Format.age(age)}.", ev)
        }
    }

    private fun washTrading(c: Context): CheckResult? {
        val s = c.s
        val market = s.market ?: return null
        val volume = market.volume24hUsd ?: return null
        val liquidity = market.totalReserveUsd ?: return null
        if (liquidity <= 0 || (c.ageDays ?: 0) < 1 || c.issuer != null) return null
        val ratio = volume / liquidity
        if (ratio < RiskRules.VOLUME_TO_LIQUIDITY_WARN) return null
        return CheckResult(
            "wash-trading", "Volume", CheckStatus.WARN,
            "24h volume is ${String.format(Locale.US, "%.0f", ratio)}× its liquidity: the trading may be artificial.",
            listOf(
                cg("Volume 24h", Format.usdCompact(volume), TOKEN, "volume_usd.h24", s.fetchedAt),
                cg("This token's side of its pools", Format.usdCompact(liquidity), TOKEN, "total_reserve_in_usd", s.fetchedAt),
            ),
            explainer = "Birdeye: volume far above liquidity (around 50×) is a wash-trading signal, weak on its own.",
        )
    }

    private fun launchpad(c: Context): CheckResult? {
        val s = c.s
        val lp = c.launchpad ?: return null
        val ev = listOfNotNull(
            lp.graduationPercent?.let { cg("Bonding curve progress", Format.percent(it, 0), INFO, "launchpad_details.graduation_percentage", s.fetchedAt) },
            lp.completed?.let { cg("Graduated", if (it) "Yes" else "No", INFO, "launchpad_details.completed", lp.completedAt ?: s.fetchedAt) },
        )
        return when {
            c.onCurve -> CheckResult(
                "launchpad", "Launchpad", CheckStatus.WARN,
                "Still on a launchpad bonding curve" +
                    (lp.graduationPercent?.let { " (${Format.percent(it, 0)} of the way to graduation)" } ?: "") +
                    ". Most never reach a real pool.",
                ev,
                explainer = "Published studies put the share of pump.fun coins that ever graduate to a DEX pool at 0.6% to 3.1% (Coinpaprika's review, October 2026).",
            )
            lp.completed == true -> CheckResult("launchpad", "Launchpad", CheckStatus.INFO, "Graduated from its launchpad to an open DEX pool.", ev)
            else -> null
        }
    }

    private fun tradingActivity(c: Context): CheckResult? {
        val s = c.s
        val trades = s.trades
        if (trades != null && trades.isEmpty() && s.market != null) {
            return CheckResult(
                "activity", "Trading activity", CheckStatus.WARN,
                "No trades in the last 24 hours: the market looks dead, and you may not find a buyer.",
                listOf(cg("Trades in last 24h", "0", TRADES, "data[]", s.fetchedAt)),
            )
        }
        val last = s.market?.lastTradeAt ?: return null
        val idle = Duration.between(last, c.now)
        if (idle.toDays() < RiskRules.STALE_TRADING_DAYS) return null
        return CheckResult(
            "activity", "Trading activity", CheckStatus.WARN, "No trades for ${Format.age(idle)}: the market looks dead.",
            listOf(cg("Last trade", Format.ago(last, c.now), TOKEN, "last_trade_timestamp", last)),
        )
    }

    private fun gtScore(c: Context): CheckResult? {
        val s = c.s
        val score = s.info?.gtScore ?: return null
        val ev = listOf(cg("GT score", String.format(Locale.US, "%.0f / 100", score), INFO, "gt_score", s.fetchedAt))
        val text = String.format(Locale.US, "%.0f", score)
        return when {
            c.issuer != null -> CheckResult("gt-score", "GeckoTerminal score", CheckStatus.INFO, "GeckoTerminal health score $text/100.", ev)
            score < RiskRules.GT_SCORE_LOW -> CheckResult(
                "gt-score", "GeckoTerminal score", CheckStatus.WARN,
                "GeckoTerminal's health score is low ($text/100): thin trading, rug-risk signals, or both.", ev,
                explainer = "Coingecko's bands: 70-100 healthy, 50-70 middle ground, 0-50 low. A low score is “a signal to look deeper, not an automatic rejection.”",
            )
            score < RiskRules.GT_SCORE_HEALTHY -> CheckResult("gt-score", "GeckoTerminal score", CheckStatus.INFO, "GeckoTerminal health score $text/100: middle ground.", ev)
            else -> CheckResult("gt-score", "GeckoTerminal score", CheckStatus.PASS, "GeckoTerminal rates its health $text/100.", ev)
        }
    }

    private fun listing(c: Context): CheckResult? {
        val s = c.s
        val id = s.info?.coingeckoCoinId ?: s.market?.coingeckoCoinId
        val verified = s.info?.gtVerified == true
        if (id == null && !verified) return null
        val ev = listOfNotNull(
            id?.let { cg("Coingecko coin id", it, INFO, "coingecko_coin_id", s.fetchedAt) },
            if (verified) cg("GeckoTerminal verified", "Yes", INFO, "gt_verified", s.fetchedAt) else null,
        )
        val parts = listOfNotNull(if (id != null) "listed on Coingecko" else null, if (verified) "token info verified on GeckoTerminal" else null)
        return CheckResult(
            "listing", "Listing", CheckStatus.INFO,
            parts.joinToString(" and ").replaceFirstChar { it.uppercase() } + ". Listing is not an endorsement.", ev,
        )
    }

    private fun cg(label: String, value: String, endpoint: String, field: String, asOf: Instant?) =
        Evidence(label, value, "Coingecko API", endpoint, field, asOf)

    private fun rpcEvidence(label: String, value: String, field: String, asOf: Instant?) =
        Evidence(label, value, "Solana RPC", "getMultipleAccounts (mint account)", field, asOf)

    companion object {
        const val INFO = "/onchain/networks/solana/tokens/{mint}/info"
        const val TOKEN = "/onchain/networks/solana/tokens/{mint}"
        const val POOL = "/onchain/networks/solana/pools/{pool}"
        const val HOLDERS = "/onchain/networks/solana/tokens/{mint}/top_holders"
        const val TRADES = "/onchain/networks/solana/tokens/{mint}/trades"
        const val OHLCV = "/onchain/networks/solana/tokens/{mint}/ohlcv/hour"
        const val LIQ = "/onchain/networks/solana/pools/{pool}/liquidity_events"

        const val MIN_TRADE_WINDOW_HOURS = 6L

        const val BURN_ADDRESS = "1nc1nerator11111111111111111111111111111111"

        val CONCENTRATED_LIQUIDITY_DEXES = setOf("raydium-clmm", "orca", "meteora", "meteora-dlmm", "byreal")

        val POOL_LABEL_HINTS = listOf(
            "pool", "amm", "raydium", "orca", "whirlpool", "meteora", "dlmm", "pump", "bonding", "curve",
            "liquidity", "vault", "burn", "incinerator", "locker", "phoenix", "openbook", "lifinity",
        )
    }
}
