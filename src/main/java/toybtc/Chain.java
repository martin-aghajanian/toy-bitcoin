package toybtc;

import java.util.*;

/** The blockchain, its UTXO set ("txid:index" -> output) and the mempool. Validates txs and blocks. */
public final class Chain {
    static final long REWARD = 5_000_000_000L; // 50 BTC in satoshis
    static final Block GENESIS = new Block("0".repeat(64), 1231006505000L, 0, List.of()); // 03 Jan 2009, same on all nodes

    List<Block> blocks = new ArrayList<>(List.of(GENESIS));
    Map<String, Tx.Out> utxo = new HashMap<>();
    final Map<String, Tx> mempool = new LinkedHashMap<>();
    /** UTXO set with the mempool txs already applied: what new txs and the wallet may spend. */
    Map<String, Tx.Out> poolUtxo = new HashMap<>();

    Block tip() { return blocks.get(blocks.size() - 1); }

    /** Validates a normal (non-coinbase) tx against a UTXO set. Returns an error message, or null if valid. */
    static String check(Tx tx, Map<String, Tx.Out> utxo) {
        if (tx.ins().isEmpty() || tx.outs().isEmpty()) return "tx needs inputs and outputs";
        byte[] txid = Sha256.unhex(tx.id());
        Set<String> used = new HashSet<>();
        long in = 0, out = 0;
        for (Tx.In i : tx.ins()) {
            String key = i.prev() + ":" + i.idx();
            Tx.Out o = utxo.get(key);
            if (o == null) return "input " + key + " is not unspent";
            if (!used.add(key)) return "duplicate input " + key;
            if (!Wallet.addressOf(i.pub()).equals(o.addr())) return "public key does not own " + key;
            if (!Ecdsa.verify(i.pub(), txid, i.sig())) return "bad signature on " + key;
            in = Math.addExact(in, o.amount());
        }
        for (Tx.Out o : tx.outs()) {
            if (o.amount() <= 0) return "amounts must be > 0";
            if (!o.addr().matches("[0-9a-f]{64}")) return "bad address " + o.addr();
            out = Math.addExact(out, o.amount());
        }
        return in == out ? null : "sum(inputs) " + in + " != sum(outputs) " + out;
    }

    static void apply(Tx tx, Map<String, Tx.Out> utxo) {
        tx.ins().forEach(i -> utxo.remove(i.prev() + ":" + i.idx()));
        String id = tx.id();
        for (int k = 0; k < tx.outs().size(); k++) utxo.put(id + ":" + k, tx.outs().get(k));
    }

    String addTx(Tx tx) {
        if (mempool.containsKey(tx.id())) return "already in mempool";
        String err = check(tx, poolUtxo);
        if (err == null) { mempool.put(tx.id(), tx); apply(tx, poolUtxo); }
        return err;
    }

    /** Validates a block that extends our tip and appends it. Returns an error message, or null if accepted. */
    String addBlock(Block b) {
        if (!b.prevHash().equals(tip().hash())) return "block does not extend our tip";
        if (!b.hash().startsWith(Block.ZEROS)) return "proof of work not met";
        if (b.txs().isEmpty()) return "missing coinbase";
        Tx cb = b.txs().get(0);
        if (!cb.ins().isEmpty() || cb.outs().size() != 1 || cb.outs().get(0).amount() != REWARD || cb.height() != blocks.size())
            return "bad coinbase";
        Map<String, Tx.Out> u = new HashMap<>(utxo);
        apply(cb, u);
        for (Tx tx : b.txs().subList(1, b.txs().size())) {
            String err = check(tx, u);
            if (err != null) return "invalid tx in block: " + err;
            apply(tx, u);
        }
        blocks.add(b);
        utxo = u;
        refreshMempool();
        return null;
    }

    /** Longest valid chain wins: validate `other` from genesis and adopt it if it is longer than ours. */
    boolean replace(List<Block> other) {
        if (other.size() <= blocks.size() || !other.get(0).equals(GENESIS)) return false;
        Chain c = new Chain();
        for (Block b : other.subList(1, other.size())) if (c.addBlock(b) != null) return false;
        blocks = c.blocks;
        utxo = c.utxo;
        refreshMempool();
        return true;
    }

    /** Re-checks mempool txs against the new UTXO set; mined or now-invalid txs are dropped. */
    private void refreshMempool() {
        List<Tx> old = new ArrayList<>(mempool.values());
        mempool.clear();
        poolUtxo = new HashMap<>(utxo);
        old.forEach(this::addTx);
    }

    long balance(String addr) { return utxo.values().stream().filter(o -> o.addr().equals(addr)).mapToLong(Tx.Out::amount).sum(); }
}
