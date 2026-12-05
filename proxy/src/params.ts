// Query parameters per route, from CoinGecko's pro-api.json (docs.coingecko.com/openapi-specs/pro-api.json).
export const ROUTE_PARAMS: Record<string, readonly string[]> = {
  '/ping': [],
  '/simple/price': [
    'vs_currencies', 'ids', 'names', 'symbols', 'include_tokens', 'include_market_cap', 'include_24hr_vol',
    'include_24hr_change', 'include_last_updated_at', 'precision',
  ],
  '/simple/token_price/:platform': [
    'contract_addresses', 'vs_currencies', 'include_market_cap', 'include_24hr_vol', 'include_24hr_change',
    'include_last_updated_at', 'precision',
  ],
  '/search': ['query'],
  '/search/trending': ['show_max'],
  '/coins/markets': [
    'vs_currency', 'ids', 'names', 'symbols', 'include_tokens', 'category', 'order', 'per_page', 'page', 'sparkline',
    'price_change_percentage', 'locale', 'precision', 'include_rehypothecated',
  ],
  '/coins/categories/list': [],
  '/coins/categories': ['order'],
  '/coins/:coin': [
    'localization', 'tickers', 'market_data', 'community_data', 'developer_data', 'sparkline',
    'include_categories_details', 'dex_pair_format',
  ],
  '/coins/:coin/market_chart': ['vs_currency', 'days', 'interval', 'precision'],
  '/coins/:coin/ohlc': ['vs_currency', 'days', 'interval', 'precision'],
  '/coins/:platform/contract/:address': [],
  '/coins/:platform/contract/:address/market_chart': ['vs_currency', 'days', 'interval', 'precision'],
  '/rwas/list': ['asset_type'],
  '/rwas/markets': [
    'asset_type', 'ids', 'names', 'symbols', 'issuer', 'include_non_tokenized', 'order', 'per_page', 'page',
    'sparkline', 'price_change_percentage', 'precision',
  ],
  '/rwas/issuers/list': [],
  '/rwas/issuers/:issuer': [],
  '/rwas/:rwa': ['sparkline', 'tokens', 'tokenized_market_data', 'perps_market_data'],
  '/rwas/:rwa/tickers': ['issuer_ids', 'exchange_ids', 'page', 'order', 'depth', 'dex_pair_format'],
  '/rwas/:rwa/market_chart': ['days', 'interval', 'precision'],
  '/onchain/search/pools': ['query', 'network', 'include', 'page'],
  '/onchain/simple/networks/:network/token_price/:addresses': [
    'include_market_cap', 'mcap_fdv_fallback', 'include_24hr_vol', 'include_24hr_price_change',
    'include_total_reserve_in_usd', 'include_inactive_source',
  ],
  '/onchain/tokens/info_recently_updated': ['include', 'network'],
  '/onchain/pools/megafilter': [
    'networks', 'dexes', 'quote_token_addresses', 'quote_token_preset', 'include', 'page', 'sort', 'fdv_usd_min',
    'fdv_usd_max', 'reserve_in_usd_min', 'reserve_in_usd_max', 'h24_volume_usd_min', 'h24_volume_usd_max',
    'pool_created_hour_min', 'pool_created_hour_max', 'tx_count_min', 'tx_count_max', 'tx_count_duration', 'buys_min',
    'buys_max', 'buys_duration', 'sells_min', 'sells_max', 'sells_duration', 'price_change_percentage_min',
    'price_change_percentage_max', 'price_change_percentage_duration', 'buy_tax_percentage_min',
    'buy_tax_percentage_max', 'sell_tax_percentage_min', 'sell_tax_percentage_max', 'holder_count_min',
    'holder_count_max', 'top_10_holders_percentage_min', 'top_10_holders_percentage_max', 'checks',
    'include_unknown_honeypot_tokens',
  ],
  '/onchain/networks/:network/pools': ['include', 'page', 'sort', 'include_gt_community_data'],
  '/onchain/networks/:network/new_pools': ['include', 'page', 'include_gt_community_data'],
  '/onchain/networks/:network/trending_pools': ['include', 'page', 'duration', 'include_gt_community_data'],
  '/onchain/networks/:network/pools/multi/:addresses': ['include', 'include_volume_breakdown', 'include_composition'],
  '/onchain/networks/:network/pools/:address': ['include', 'include_volume_breakdown', 'include_composition'],
  '/onchain/networks/:network/pools/:address/info': ['include'],
  '/onchain/networks/:network/pools/:address/ohlcv/:timeframe': [
    'aggregate', 'before_timestamp', 'limit', 'currency', 'token', 'include_empty_intervals',
  ],
  '/onchain/networks/:network/pools/:address/trades': [
    'trade_volume_in_usd_greater_than', 'token', 'trading_period', 'include_anomalous', 'cursor', 'per_page',
  ],
  '/onchain/networks/:network/pools/:address/trades/range': [
    'trade_volume_in_usd_greater_than', 'token', 'from', 'to', 'include_anomalous', 'cursor', 'per_page',
  ],
  '/onchain/networks/:network/pools/:address/liquidity_events': [
    'kind', 'volume_in_usd_greater_than', 'cursor', 'per_page',
  ],
  '/onchain/networks/:network/tokens/multi/:addresses': ['include', 'include_composition', 'include_inactive_source'],
  '/onchain/networks/:network/tokens/:address': ['include', 'include_composition', 'include_inactive_source'],
  '/onchain/networks/:network/tokens/:address/info': [],
  '/onchain/networks/:network/tokens/:address/pools': [
    'include', 'include_inactive_source', 'page', 'sort', 'include_gt_community_data',
  ],
  '/onchain/networks/:network/tokens/:address/ohlcv/:timeframe': [
    'aggregate', 'before_timestamp', 'limit', 'currency', 'include_empty_intervals', 'include_inactive_source',
  ],
  '/onchain/networks/:network/tokens/:address/trades': [
    'trade_volume_in_usd_greater_than', 'trading_period', 'include_anomalous', 'cursor', 'per_page',
  ],
  '/onchain/networks/:network/tokens/:address/trades/range': [
    'trade_volume_in_usd_greater_than', 'from', 'to', 'include_anomalous', 'cursor', 'per_page',
  ],
  '/onchain/networks/:network/tokens/:address/top_holders': ['holders', 'include_pnl_details'],
  '/onchain/networks/:network/tokens/:address/holders_chart': ['days'],
  '/onchain/networks/:network/tokens/:address/top_traders': ['traders', 'sort', 'include_address_label'],
  '/onchain/wallets/:wallet/balances': [
    'networks', 'sort', 'token_type', 'value_usd_min', 'reserve_in_usd_min', 'page', 'per_page',
  ],
  '/onchain/wallets/:wallet/pnl': ['networks', 'sort', 'page', 'per_page'],
  '/onchain/networks/:network/wallets/:wallet/transfers': ['token', 'from', 'to', 'direction', 'cursor', 'per_page'],
  '/onchain/networks/:network/wallets/:wallet/trades': [
    'token', 'from', 'to', 'include_anomalous', 'cursor', 'per_page',
  ],
};
