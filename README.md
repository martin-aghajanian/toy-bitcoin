# Satoshi's Ledger: a toy Bitcoin in Java

A small Bitcoin-like cryptocurrency for a university blockchain class. It runs as several nodes on one machine.
Each node has a wallet, a blockchain, a mempool and a web UI. The nodes gossip transactions and blocks to each other over HTTP.
SHA-256 and ECDSA (secp256k1) are written by hand. There are zero runtime dependencies (JUnit 5 is used for tests only).

## Features (and nothing else)

- **Transactions**: UTXO model with multiple inputs and multiple outputs and no scripts. Every input is signed with ECDSA.
- **Wallets**: one secp256k1 keypair per node. Address = hex(SHA-256(compressed public key)). The wallet picks coins automatically and sends change back to itself.
- **Blocks**: prevHash, timestamp, nonce and transactions. The first transaction is a 50 BTC coinbase. The genesis block is hard-coded.
- **Mining**: CPU proof of work on a single core and a single thread. The block hash must start with 5 zero hex characters.
- **Gossip protocol**: a new valid transaction or block is forwarded to every peer, and items already seen are ignored. The longest valid chain wins.
- **UI**: shows the wallet and balance, a send form with several outputs, a Mine button, the mempool and the blockchain explorer.
- **Tests**: JUnit 5 unit tests plus a 3-node integration test.

## Build

Requires Java 17+ and Maven.

```bash
mvn package          # builds target/node.jar (also runs the tests; add -DskipTests to skip them)
```

## Run 3 nodes (3 terminals)

```bash
java -jar target/node.jar 8001 8002,8003
java -jar target/node.jar 8002 8001,8003
java -jar target/node.jar 8003 8001,8002
```

The first argument is the node's port. The second is a comma-separated list of peer ports.
Open http://localhost:8001, http://localhost:8002 and http://localhost:8003.

Each node makes a fresh wallet when it starts, and there is no persistence. A restarted node therefore starts from genesis with a new key.
It catches up to the network the next time it receives a block.

## Tests

```bash
mvn test
```

## HTTP endpoints

| Endpoint | Purpose |
|---|---|
| `POST /gossip/tx` | peer sends a tx (one text line) |
| `POST /gossip/block?from=PORT` | peer sends a block (header line + tx lines) |
| `GET /chain` | the full chain as text (blocks separated by a blank line) |
| `GET /` , `GET /api/state`, `POST /api/send`, `POST /api/mine` | the UI page and its JSON/actions |

## Deliberately NOT included

Scripts, segwit, Merkle trees, Base58/bech32 addresses, RIPEMD-160, difficulty adjustment, halving, transaction fees,
peer discovery, persistence/database, SPV, HD wallets/mnemonics, RPC, timelocks, version fields.
Also no cryptographic libraries: SHA-256 and ECDSA are implemented in `Sha256.java` and `Ecdsa.java`.
The private key randomness comes from timers and is **not** secure. This is a toy.
