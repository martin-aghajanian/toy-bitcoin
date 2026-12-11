# SUMMARY: Satoshi's Ledger (toy Bitcoin in Java)

## 1. File tree with line counts

```
proj/
├── pom.xml                                   40   (Java 17, JUnit 5 test-only, builds target/node.jar)
├── .gitignore                                 4
├── README.md
├── SUMMARY.md
└── src/
    ├── main/
    │   ├── java/toybtc/
    │   │   ├── Sha256.java                   66   hand-written SHA-256 + hex helpers
    │   │   ├── Ecdsa.java                    99   secp256k1 point math, keygen, sign, verify
    │   │   ├── Wallet.java                   34   keypair, address, coin selection + change, signing
    │   │   ├── Tx.java                       32   transaction record, txid, text wire format
    │   │   ├── Block.java                    37   block record, hash, single-thread mining, wire format
    │   │   ├── Chain.java                    95   UTXO set, mempool, tx/block validation, longest chain rule
    │   │   └── Node.java                    138   HTTP server, gossip, mining trigger, UI JSON, main()
    │   └── resources/
    │       └── index.html                   168   the UI (vanilla HTML/CSS/JS)
    └── test/java/toybtc/
        ├── CryptoTest.java                   28
        ├── ChainTest.java                    75
        └── NetworkTest.java                  62
```

- Main Java: **501 lines** (7 files)
- Test Java: **165 lines** (3 files)
- **Total Java: 666 lines**
- Runtime dependencies: **none**. JUnit 5.10.2 is used for tests only.

## 2. How each component works

**SHA-256 (`Sha256.java`).** This is the FIPS 180-4 algorithm written by hand. The message is padded: a `1` bit, then zeros, then the original length as a 64-bit number, so the total length is a multiple of 64 bytes. Each 64-byte chunk is expanded into 64 words. Then 64 rounds of rotations, XORs and additions with the fixed constants `K` scramble eight 32-bit state words. The final state is the 32-byte hash. `sha(String)` returns the hash as hex, and `hex`/`unhex` convert between bytes and hex text.

**ECDSA (`Ecdsa.java`).** This implements the secp256k1 curve `y² = x³ + 7 (mod p)` using only `java.math.BigInteger`.
- `add` and `dbl` are the textbook point addition and doubling formulas, using modular inverses.
- `mul` is double-and-add scalar multiplication.
- Private key: a random number mod n, from SHA-256 of `System.nanoTime()`, `currentTimeMillis()`, an identity hash and free memory. A comment says this is toy entropy.
- Public key: `priv × G`, encoded compressed as `02`/`03` (parity of y) plus x, which is 33 bytes or 66 hex characters.
- Signing: the nonce is deterministic, `k = SHA256(priv ‖ msgHash) mod n`, rehashed if it is 0. Then `r = (k·G).x mod n` and `s = k⁻¹(z + r·priv) mod n`. The signature is r‖s as 128 hex characters.
- Verifying: the public key is decompressed (y = sqrt via `(p+1)/4`, valid because p ≡ 3 mod 4). Then it checks `(z/s)·G + (r/s)·Q` has x ≡ r.

**Wallet (`Wallet.java`).** Each node has one keypair, generated at startup (no persistence). Address = hex(SHA-256(compressed public key)), 64 hex characters. To send, the wallet:
1. Walks the spendable UTXOs and takes its own until they cover the total of the requested outputs, so several inputs are used if needed.
2. Adds a change output back to itself for the difference.
3. Computes the txid and signs it once for every input.

**Transaction (`Tx.java`).** This is the UTXO model with no scripts.
- Input = (prevTxId, outputIndex, publicKey, signature).
- Output = (amount in satoshis as `long`, address).
- txid = SHA-256 of the text form of the tx with the signatures blanked out, so a signature can sign the txid. Every input signs the txid.
- Validation (`Chain.check`):
  - every input references an unspent output;
  - no input is used twice;
  - SHA-256(pubkey) equals the address on that output;
  - the signature verifies;
  - every amount is > 0 and every address is 64 hex characters;
  - sum(inputs) == sum(outputs) (no fees).
- The coinbase has no inputs and one 50 BTC (5,000,000,000 sats) output. Its `height` field holds the block height, so coinbase txids are unique. `height` is 0 for normal txs.
- Wire format (one line): `height|prev:idx:pub:sig,...|amount:addr,...`

**Block (`Block.java`).** A block is `prevHash, timestamp, nonce, txs`. Block hash = `SHA256(prevHash + timestamp + nonce + txid1 + txid2 + …)`. Proof of work means the hash starts with `DIFFICULTY = 5` zero hex characters. The genesis block is hard-coded in `Chain.GENESIS`: prevHash of 64 zeros, timestamp 3 Jan 2009, nonce 0, no txs. It is identical on all nodes and exempt from PoW. Wire format: a header line `prevHash|timestamp|nonce` followed by one line per tx. A whole chain is blocks separated by a blank line.

**Mining (`Block.mine`, `Node.mine`).** Clicking Mine builds a coinbase paying 50 BTC to the node's wallet and adds every mempool tx after it. Then a plain `for (nonce = 0; ; nonce++)` loop runs on the current (HTTP request) thread until the hash has 5 leading zeros. There are no threads, pools or parallel streams. The new block goes through the same validation as a received block and is then gossiped.

**Chain / consensus (`Chain.java`).** The chain holds:
- the block list;
- the UTXO set (`"txid:index" → output`);
- the mempool;
- `poolUtxo`: the UTXO set with mempool txs applied. New txs are checked against it, so two mempool txs can't spend the same coin.

`addBlock` accepts a block only if all of these hold:
- it extends the tip;
- it meets PoW;
- it starts with a correct coinbase (no inputs, one output of exactly 50 BTC, height = block index);
- every other tx is valid when applied in order to a copy of the UTXO set.

After that the UTXO set is replaced and the mempool is re-checked, so mined or now-invalid txs drop out. **Longest valid chain wins:** if a received block doesn't extend our tip, the node downloads the sender's full chain (`GET /chain`). It re-validates that chain from genesis in a fresh `Chain`, and adopts it only if it is valid and longer. Then the UTXOs are rebuilt and the mempool is re-filtered.

**Gossip (`Node.java`).** Peers are fixed on the command line (`java -jar node.jar 8001 8002,8003`). There are three gossip endpoints:
- `POST /gossip/tx`: body is one tx line;
- `POST /gossip/block?from=PORT`: body is a block, and `from` says whom to ask for the chain;
- `GET /chain`.

A tx or block from the UI or from a peer is validated. If it is new and valid, its id/hash is added to a `seen` set and it is POSTed to every peer. Anything already in `seen` is ignored, which stops infinite loops. Invalid items are not forwarded. Sends to peers are fire-and-forget (`HttpClient.sendAsync`), so a node never blocks waiting on a peer that is itself forwarding back to it.

**UI (`index.html` + `Node.state()`).** Each node serves one static page from its own port. The page is vanilla JS with no frameworks or CDN. It polls `GET /api/state` every 2 seconds: a hand-built JSON string with port, peers, address, balance, difficulty, mempool and full chain. It re-renders only when the JSON changed. The Send button posts `address sats` lines to `POST /api/send`. The UI takes BTC and converts it to sats in the browser. Mine posts to `POST /api/mine`. Theme: background `#0d0d0d`, Bitcoin orange `#F7931A`, monospace font, a ₿ logo, the title "Satoshi's Ledger" and the Times headline as a tagline.

## 3. Commands

```bash
# build (runs tests too, ~20 s); produces target/node.jar
mvn package
# build without tests
mvn package -DskipTests

# run tests only
mvn test

# start 3 nodes, one per terminal, from the project folder
java -jar target/node.jar 8001 8002,8003
java -jar target/node.jar 8002 8001,8003
java -jar target/node.jar 8003 8001,8002
```

Open in three browser tabs (side by side is best for the demo):
- http://localhost:8001
- http://localhost:8002
- http://localhost:8003

Stop each node with Ctrl+C. Nothing is saved: a restart gives a new wallet and an empty chain.

## 4. UI sections and buttons

- **Header**:
  - ₿ logo, title "Satoshi's Ledger", and the tagline "The Times 03/Jan/2009 Chancellor on brink of second bailout for banks" (decoration only).
  - On the right: **node PORT** and **peers** as clickable links that open each peer's UI in a new tab.
- **My Wallet**:
  - the full 64-hex address, labelled "Address = SHA-256(compressed public key)";
  - **Copy address** copies it to the clipboard and briefly shows "Copied ✓";
  - the confirmed balance in big orange BTC, with satoshis underneath. Balance counts only UTXOs in mined blocks.
- **Send**:
  - one or more rows of *recipient address* + *BTC amount*;
  - **×** removes a row (the last row cannot be removed);
  - **+ add output** adds another recipient row, which is how you make a multi-output tx;
  - **Send** builds, signs and gossips the tx. The message line underneath shows `ok <txid>` in green or `rejected: <reason>` / `error: …` in red, e.g. insufficient funds or a bad address;
  - after a successful send the form resets to one empty row.
- **Mine**:
  - **⛏ Mine block** mines coinbase + all mempool txs. While mining it shows "⛏ Mining…" and is disabled;
  - when done it shows `ok <blockhash> nonce=<n> time=<ms>ms`;
  - a note explains the PoW rule (5 zero hex characters, single CPU thread).
- **Mempool (n)**: each pending tx shows its txid, then **inputs (k)** on the left and **outputs (m)** on the right.
  - Each input shows the amount it spends, the sender's short address and the outpoint `txid…:index`.
  - Each output shows the amount → the recipient's short address.
  - Your own address gets a green **you** badge. Hovering a short address shows the full one.
- **Blockchain (height h)**: blocks newest-first. Each row shows **#height**, the **block hash** with its leading zeros highlighted in bold orange, the **nonce** and the **tx count**.
  - Clicking a block expands it to show prev hash, time and every tx in the same inputs/outputs layout. The coinbase shows "coinbase: 50 BTC newly mined".
  - The genesis block says "genesis block (hard-coded, no transactions)". Expanded blocks stay open across refreshes.

## 5. Tests (all pass, `mvn clean package` on JDK 21, macOS)

| Test | What it checks | Result | Time |
|---|---|---|---|
| CryptoTest.sha256KnownVectors | `""`, `"abc"`, the 56-char NIST string, 1,000,000 × `a`, all against hard-coded hex | PASS | 0.03 s |
| CryptoTest.publicKeyOfOneIsGenerator | 1·G gives the known compressed generator point | PASS | 0.002 s |
| CryptoTest.signAndVerify | valid sig verifies; tampered message fails; wrong public key fails | PASS | 0.12 s |
| ChainTest.validMultiInputTxAccepted | wallet makes a 2-input tx with change; it validates | PASS | 0.03 s |
| ChainTest.doubleSpendRejected | spending an already-spent output fails; the same input twice in one tx fails | PASS | 0.03 s |
| ChainTest.badSignatureRejected | signature over the wrong data fails | PASS | 0.02 s |
| ChainTest.spendingSomeoneElsesOutputRejected | Bob signing Alice's output fails ("does not own") | PASS | 0.007 s |
| ChainTest.outputsGreaterThanInputsRejected | 100 in, 101 out fails | PASS | 0.01 s |
| ChainTest.minedBlockMeetsPowAndTamperedBlockRejected | mined hash has 5 leading zeros; changed coinbase and changed nonce are rejected; original is accepted | PASS | 1.93 s |
| ChainTest.longerValidChainReplacesShorter | 1-block fork loses to a 2-block fork; balances follow the new chain | PASS | 6.18 s |
| NetworkTest.threeNodesAgreeAfterSendAndMine | 3 real nodes on ports 18001–18003; node 1 mines 2 blocks; sends 70 BTC + 5 BTC (2 inputs, 3 outputs); tx reaches all 3 mempools; node 1 mines; all 3 `/chain` are identical; balances 75/70/5 BTC | PASS | 7.98 s |

Totals: **11 tests, 0 failures, 0 errors**. Test phase ≈ 16.5 s, full `mvn clean package` 18.4 s. Times of mining tests vary run to run because PoW is random.

## 6. Proof-of-work difficulty

- Constant: `Block.DIFFICULTY = 5`, so the hash must start with `00000`. The expected number of tries is 16⁵ ≈ 1,048,576.
- Hand-written SHA-256 speed on one core: ≈ 600,000–680,000 hashes/s.
- **Measured: 30 consecutive blocks, average 1.88 s per block** (min 0.01 s, max 5.36 s). This was on the development machine (macOS, JDK 21). Seen in the live demo: 4.1 s, 0.96 s, 0.79 s.
- Why not 6: each extra hex zero is 16× harder, so 6 would average ~30 s per block. 5 is the value closest to the requested 2–10 s window. Slower laptops will be nearer to 2–4 s.

## 7. Demo script (3 tabs side by side: 8001 | 8002 | 8003)

1. **Start**: run the 3 commands from section 3 in 3 terminals and open the 3 URLs. Point out:
   - each node has a different address (its own ECDSA keypair);
   - each balance is 0 BTC;
   - each chain shows only block #0, the hard-coded genesis (same hash on all three);
   - the header shows the port and peers.
2. **Mining + block gossip**:
   - On **8001** click **⛏ Mine block**. After ~2 s it shows `ok 00000… nonce=… time=…ms`.
   - Block #1 appears on 8001, and within 2 s on **8002 and 8003** too: block gossip.
   - Point at the orange leading zeros. Balance on 8001 = **50 BTC**.
3. On **8001** click **Mine** again. Balance = **100 BTC**, held as two separate 50 BTC coins (two coinbase UTXOs).
4. **Copy addresses**: on 8002 click **Copy address** and paste into the first recipient row on 8001. Type `70`.
5. **Multi-output**: on 8001 click **+ add output**. Paste 8003's address (Copy address on 8003) and type `5`.
6. **Send + tx gossip**: click **Send** on 8001. It shows `ok <txid>`.
   - The tx appears in the **Mempool** on **all three** nodes: tx gossip.
   - Show **inputs (2)**: two 50 BTC coins, a multi-input tx.
   - Show **outputs (3)**: 70 → 8002, 5 → 8003, 25 → back to 8001 (change, "you" badge).
   - Note that balances haven't changed yet: the tx is unconfirmed.
7. **Mine on a different node**: on **8003** click **Mine**. This shows any node can mine and that the mempool tx was gossiped to it.
   - The block appears on all three with **2 txs** (coinbase + our tx). Mempools empty everywhere.
8. **Balances update everywhere**:
   - 8001 = **25 BTC** (100 − 75);
   - 8002 = **70 BTC**;
   - 8003 = **55 BTC** (5 received + 50 coinbase).
   - Expand the newest block on any node to show the inputs/outputs and the coinbase.
9. Optional, **validation**: on 8002 try to send `100` BTC. It shows a red `error: insufficient funds…`.
10. Optional, **longest chain**: stop 8003 (Ctrl+C), mine 1 block on 8001, restart 8003 (fresh, genesis only). Mine once on 8001 again. 8003 gets the block, sees it doesn't fit its tip, fetches 8001's chain, validates and adopts it. Note that 8003 has a new empty wallet after the restart.

Tip: while a node is mining, its own page pauses (the node handles one request at a time). It resumes when the block is found.

## 8. Decisions the professor might question

1. **`height` field on every Tx.** The spec requires coinbase txids to be unique "by including the block height". The height is stored in the tx and hashed into the txid. It is 0 for normal txs and checked to equal the block index for coinbases. It is *not* a version field.
2. **`?from=PORT` on block gossip.** The longest-chain rule says "fetch the full chain from the sender", and a node needs the sender's port to do that. It's the only extra field in the gossip protocol.
3. **Async sending in gossip (`HttpClient.sendAsync`).** Forwarding to peers is fire-and-forget. If node A waited for B while B waited for A, both could deadlock. This uses HttpClient's internal network I/O. **Mining itself is a plain loop on one thread**: no threads, executors or parallel streams anywhere in `src/main` (verifiable with `grep -rE "Thread|Executor|parallel" src/main`, which returns nothing).
4. **Single-threaded HTTP server (no executor).** All requests on a node run one at a time, so the chain needs no locks. The trade-off: while a node mines (~2 s), that node's UI and incoming gossip wait.
5. **Mempool spending of unconfirmed outputs.** Mempool txs are validated against "UTXO set + earlier mempool txs" (`poolUtxo`). This is needed to stop two mempool txs spending the same coin. As a side effect, a tx may spend an earlier unconfirmed tx's change. Miners include mempool txs in order, so blocks stay valid.
6. **Extra validation checks**: output addresses must be 64 hex characters, and `Math.addExact` guards against amount overflow. Both are one-liners that stop malformed or overflow txs.
7. **Genesis**: hard-coded and exempt from PoW (like Bitcoin's). Its timestamp is 3 Jan 2009 (1231006505000 ms). The Times headline is UI decoration only, not in the block.
8. **Signatures are identical across inputs** when all inputs belong to one wallet. That follows from the required deterministic nonce and "each input signs the txid". Each input is still verified independently.
9. **No block timestamp validation, no re-adding of txs from orphaned blocks** after a chain switch. Neither was in the spec. Per the spec, invalid mempool txs are just dropped.
10. **Balance shown = confirmed only** (UTXOs in blocks), the same as Bitcoin's confirmed balance.
11. **UI amounts in BTC, API in sats**: the browser converts with `Math.round(btc × 1e8)`, and all protocol amounts are `long` satoshis.
12. **Block hash concatenates fields without separators**, exactly as specified: `SHA256(prevHash + timestamp + nonce + txids)`.
13. **Difficulty 5 averages 1.88 s**, slightly under "2–10 s". 6 would be ~30 s, and the difficulty can only change in steps of 16×.
14. **Extra test vectors**: the 1,000,000-character "a" SHA-256 vector and the 1·G public-key check. Each is a few lines and proves the hand-written crypto against published values.
15. **No initial sync on startup**: a node only catches up when it receives a block that doesn't fit its tip. Peer discovery and sync were excluded.
16. **Wallet is regenerated on every start**, because persistence is excluded.
