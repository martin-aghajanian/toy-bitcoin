package toybtc;

import java.util.Arrays;
import java.util.List;
import static java.util.stream.Collectors.joining;

/** Block = prevHash, timestamp, nonce, txs (first is the coinbase). Wire format: header line, then one line per tx. */
public record Block(String prevHash, long timestamp, long nonce, List<Tx> txs) {
    /** Proof of work: the hash must start with this many zero hex characters. */
    static final int DIFFICULTY = 5;
    static final String ZEROS = "0".repeat(DIFFICULTY);

    String hash() { return Sha256.sha(prevHash + timestamp + nonce + txs.stream().map(Tx::id).collect(joining())); }

    /** Single-threaded CPU mining: try nonce = 0, 1, 2, ... on the current thread until the PoW is met. */
    static Block mine(String prevHash, List<Tx> txs) {
        long ts = System.currentTimeMillis();
        String txids = txs.stream().map(Tx::id).collect(joining());
        for (long nonce = 0; ; nonce++)
            if (Sha256.sha(prevHash + ts + nonce + txids).startsWith(ZEROS)) return new Block(prevHash, ts, nonce, txs);
    }

    String encode() {
        return prevHash + "|" + timestamp + "|" + nonce + txs.stream().map(t -> "\n" + t.encode(true)).collect(joining());
    }

    static Block decode(String s) {
        String[] lines = s.split("\n"), h = lines[0].split("\\|");
        List<Tx> txs = Arrays.stream(lines, 1, lines.length).map(Tx::decode).toList();
        return new Block(h[0], Long.parseLong(h[1]), Long.parseLong(h[2]), txs);
    }

    /** A whole chain is blocks separated by a blank line. */
    static String encodeChain(List<Block> blocks) { return blocks.stream().map(Block::encode).collect(joining("\n\n")); }

    static List<Block> decodeChain(String s) { return Arrays.stream(s.split("\n\n")).map(Block::decode).toList(); }
}
