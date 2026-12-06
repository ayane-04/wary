export const CONTACT_EMAIL = 'surajsingh040901@gmail.com';
export const LEGAL_UPDATED = '5 December 2026';

const STYLE = `
:root{color-scheme:light dark;--bg:#fff;--fg:#1b1d27;--muted:#5b6070;--line:#dfe2ea;--link:#4a3fc7}
@media (prefers-color-scheme:dark){:root{--bg:#12131f;--fg:#e8eaf2;--muted:#9a9fb5;--line:#2a2d40;--link:#a99dff}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--fg);font:16px/1.6 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
header,main,footer{max-width:42rem;margin:0 auto;padding-left:1.25rem;padding-right:1.25rem}
header{display:flex;align-items:center;gap:.75rem;padding-top:1.25rem;padding-bottom:1rem;border-bottom:1px solid var(--line)}
header img{border-radius:10px}
header strong{font-size:1.15rem}
nav{margin-left:auto;display:flex;gap:1rem;font-size:.9rem}
h1{font-size:1.75rem;line-height:1.2;margin:1.75rem 0 .25rem}
h2{font-size:1.1rem;margin:1.75rem 0 .4rem}
p,ul{margin:.6rem 0}
ul{padding-left:1.25rem}
li{margin:.45rem 0}
a{color:var(--link)}
.meta{color:var(--muted);margin:0 0 1.25rem}
footer{margin-top:2.5rem;padding-top:1rem;padding-bottom:2.5rem;border-top:1px solid var(--line);color:var(--muted);font-size:.9rem}
`.trim();

function page(title: string, description: string, body: string): string {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="description" content="${description}">
<title>${title} - Wary</title>
<style>${STYLE}</style>
</head>
<body>
<header>
<img src="/icon.png" width="40" height="40" alt="">
<strong>Wary</strong>
<nav><a href="/privacy">Privacy policy</a><a href="/terms">Terms of use</a></nav>
</header>
<main>
<h1>${title}</h1>
<p class="meta">Last updated: ${LEGAL_UPDATED}</p>
${body}
</main>
<footer>
<p>Contact: <a href="mailto:${CONTACT_EMAIL}">${CONTACT_EMAIL}</a></p>
</footer>
</body>
</html>
`;
}

const PRIVACY_BODY = `<p>Wary is a free Android app that checks a Solana token before you buy it. It has no accounts, no ads and no analytics of its own. This page describes what the app and its data proxy do with information. If you find a difference between this page and what the app does, write to the address at the bottom.</p>

<h2>What stays on your phone</h2>
<ul>
<li>Your watchlist, each token's alert rules and its last results.</li>
<li>Your last 20 checked tokens and your last 50 alerts.</li>
<li>The address of the wallet you signed in with, the result of the Seeker Genesis Token check, and the authorization your wallet app granted, so Wary can reconnect without asking again.</li>
<li>An image cache of the token logos you have viewed, and Google ML Kit's own per-installation identifier and queue of diagnostic events (see Camera below).</li>
</ul>
<p>Wary keeps no copy of this on a server. Uninstalling the app deletes it. Wary does not turn off Android's backup, so if backup is on, Android can copy this data, including the wallet authorization, to your Google account backup or to a new phone when you transfer, and restore it when you reinstall. You can switch backup off in your phone's settings.</p>

<h2>What leaves your phone</h2>
<p>These are the places Wary sends information, and why.</p>
<ul>
<li><strong>Wary's data proxy</strong> (a Cloudflare Worker): token and pool addresses, search text such as a ticker you typed or pasted, and the public address of a wallet when you scan or view it. The proxy passes these to the CoinGecko API to get prices, liquidity, holders, trades, token details and wallet balances. It adds Wary's API key, so the key is not inside the app. While alerts are on and your watchlist has tokens, the app makes these requests for your watched tokens about every 15 minutes in the background.</li>
<li><strong>Public Solana RPC nodes</strong> (api.mainnet-beta.solana.com, and solana.api.pocket.network if the first one fails): wallet and token addresses and, after a swap that your wallet sent itself, the transaction signature. They are used to read balances and token accounts, token settings such as mint and freeze authority (also in the background check of watched tokens), the Seeker Genesis Token check, and the status of a swap.</li>
<li><strong>Jupiter</strong> (api.jup.ag): the two token addresses and an amount when you ask for a quote. When you swap, also your public wallet address and, if your wallet signs without sending, the signed transaction, which Jupiter then submits. Otherwise your wallet sends the transaction itself.</li>
<li><strong>Token logo servers</strong>: Wary loads each token's logo from the image address CoinGecko supplies, usually a CoinGecko or GeckoTerminal image server. Whichever server it is sees your IP address and which logo you asked for.</li>
<li><strong>Google</strong>: the QR scanner library, Google ML Kit, may send diagnostic and usage data to Google. See Camera below.</li>
</ul>
<p>Each of these services also sees your IP address. Requests to the proxy, the RPC nodes and Jupiter carry a user-agent that names the app and its version, for example Wary/1.0.1 (Android). The services handle this under their own privacy policies, linked below.</p>

<h2>What Wary's proxy keeps</h2>
<p>The proxy writes no request logs (Cloudflare Workers logging is turned off) and has no user database. It sees your IP address, as any server does. To enforce fair-use limits it keeps a request counter for each IP address (an IPv6 address is normally cut to its first 56 bits): a per-minute counter in memory and a per-day counter in a Cloudflare Durable Object. Counters from earlier days are deleted when the next UTC day's counting begins, but the Durable Object's point-in-time recovery keeps earlier states for up to 30 days.</p>
<p>The proxy also caches CoinGecko's responses briefly, from 10 seconds to 15 minutes for the data the app asks for, so the same data is not fetched twice. It may serve an older copy for a few minutes when CoinGecko or the proxy's own limits cut off fresh data. The cache holds public market and blockchain data, and its keys are the request addresses and search text, which can include a token address, a wallet address or a ticker.</p>
<p>The proxy sends CoinGecko the request path and query and Wary's API key, with a fixed user-agent of its own. It does not forward your IP address, your request headers or any details of your device. Cloudflare hosts the proxy and handles the connection under its own privacy policy.</p>

<h2>Camera, clipboard and notifications</h2>
<ul>
<li><strong>Camera.</strong> Used only while the QR scanner screen is open, to read QR codes. Wary does not record, save or upload camera images. Decoding runs on your phone with Google ML Kit. Google's ML Kit documentation says the library may send diagnostic and usage data to Google (device model, OS version, app name and version, performance and error information, image format and size, and per-installation identifiers) and does not list camera images or scanned codes among that data. The library queues these events when the scanner is used and uploads them in the background later, so an upload can happen after the scanner is closed. Scanning a screenshot works the same way, on an image you pick with Android's photo picker.</li>
<li><strong>Clipboard.</strong> Wary reads it only for a check of the copied token: from the Check copied token tile, the widget or launcher shortcut, or the Paste &amp; check button. If the text contains a token address or link, only that is looked up. Short plain text (up to 30 letters, digits, spaces, dots, dashes or underscores) is treated as a ticker or name and sent as a search in full, and so is a $ticker found inside longer text. Other text is ignored. Text you share to Wary is handled the same way.</li>
<li><strong>Notifications.</strong> Alerts are created on your phone by the background check. Wary does not use a push service.</li>
<li>Wary does not ask for your location, contacts, microphone or files.</li>
</ul>

<h2>Your wallet</h2>
<p>Wary never sees your private keys or seed phrase. Connecting and signing happen in your wallet app through Mobile Wallet Adapter. Wary receives your public address, the signed sign-in message and any transaction you sign. When you connect, your wallet app may fetch Wary's icon and verification file from the proxy's address, which is how wallets check which app is asking.</p>

<h2>Your choices</h2>
<p>In the app you can disconnect your wallet, remove tokens from the watchlist and switch alerts off. In Android settings you can take back camera and notification access, turn backup off, or uninstall Wary. There is no account to delete, and Wary's servers hold no other personal data that could be exported or deleted. Blockchain data is public and cannot be removed by anyone.</p>

<h2>Links and children</h2>
<p>Links in the app (Solscan, GeckoTerminal, CoinGecko, Jupiter, Solana Mobile) open in your browser and are covered by those sites' policies. Wary is not directed at children and does not knowingly collect their data.</p>

<h2>Other privacy policies</h2>
<ul>
<li><a href="https://www.coingecko.com/en/privacy" rel="noopener noreferrer">CoinGecko</a> (which also runs GeckoTerminal)</li>
<li><a href="https://developers.jup.ag/docs/legal/privacy-policy" rel="noopener noreferrer">Jupiter</a></li>
<li><a href="https://pocket.network/privacy-policy/" rel="noopener noreferrer">Pocket Network</a></li>
<li><a href="https://www.cloudflare.com/privacypolicy/" rel="noopener noreferrer">Cloudflare</a></li>
<li><a href="https://developers.google.com/ml-kit/android-data-disclosure" rel="noopener noreferrer">Google ML Kit data disclosure</a></li>
</ul>

<h2>Changes</h2>
<p>When this policy changes, the date at the top changes. Using Wary after a change means you accept it. See also the <a href="/terms">terms of use</a>.</p>`;

const TERMS_BODY = `<p>These terms cover your use of the Wary Android app and its data proxy. By installing or using Wary you agree to them. If you do not agree, do not use Wary.</p>

<h2>1. What Wary is</h2>
<p>Wary is a free tool for adults. It reads public blockchain data and market data and summarizes it as a risk verdict for Solana tokens. It can also open a swap that Jupiter prepares and that you sign in your own wallet.</p>

<h2>2. Not advice</h2>
<p>Verdicts, flags and numbers are automated output from fixed rules applied to public data. They are not financial, investment, tax or legal advice, and Wary is not a broker, exchange or adviser. A token with no red flags can still lose all of its value or turn out to be a scam, and a flagged token can be legitimate. Decide for yourself, and do not risk money you cannot afford to lose.</p>

<h2>3. Data can be wrong</h2>
<p>Data comes from third parties (the CoinGecko API, Solana RPC nodes and Jupiter) and can be late, incomplete or wrong. Wary may show an old price or miss a risk. Wary is provided "as is", without warranties of any kind.</p>

<h2>4. Swaps</h2>
<p>Swaps are executed by Jupiter on Solana mainnet and signed by you in your own wallet. Blockchain transactions cannot be undone, and Wary cannot reverse, refund or recover one. Wary never holds your funds, keys or seed phrase. Solana network fees and any fee that Jupiter charges apply. Wary adds no fee of its own. Check what your wallet shows before you approve: that screen is the authority on what you are signing.</p>

<h2>5. Your responsibilities</h2>
<p>You are responsible for your wallet, your keys and your decisions. Use Wary only where the law allows, and follow the terms of the services it relies on, such as CoinGecko, Jupiter and your wallet app.</p>

<h2>6. Fair use</h2>
<p>The data proxy exists for the Wary app. Do not use it for other software, send automated or abusive traffic, or try to get around its limits. Such requests may be blocked.</p>

<h2>7. Availability</h2>
<p>Wary and its proxy are run by an independent developer. They can be slow, rate limited, changed or shut down at any time without notice. Features that depend on CoinGecko, Jupiter or public RPC nodes stop working when those services do.</p>

<h2>8. Liability</h2>
<p>To the extent the law allows, the developer is not liable for any loss or damage from using Wary, including trading losses, missed or wrong alerts, wrong data, and failed or delayed transactions. Nothing in these terms limits liability that cannot be limited by law.</p>

<h2>9. No affiliation</h2>
<p>Wary is not affiliated with, sponsored or endorsed by CoinGecko, GeckoTerminal, Jupiter, Solana Mobile or any wallet provider. Their names and logos belong to their owners. Data by CoinGecko API.</p>

<h2>10. Changes</h2>
<p>These terms may change. The date at the top shows the current version, and using Wary after a change means you accept it. See also the <a href="/privacy">privacy policy</a>.</p>`;

export const PAGES: ReadonlyMap<string, string> = new Map([
  ['/privacy', page('Privacy policy', 'What the Wary Android app and its data proxy do with information.', PRIVACY_BODY)],
  ['/terms', page('Terms of use', 'Terms for using the Wary Android app and its data proxy.', TERMS_BODY)],
]);
