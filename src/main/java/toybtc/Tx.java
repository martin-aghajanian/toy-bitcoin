package toybtc;

import java.util.Arrays;
import java.util.List;
import static java.util.stream.Collectors.joining;

/**
 * UTXO transaction: inputs and outputs only, no scripts.
 * height is used only by coinbase txs (block height, makes their txids unique); it is 0 otherwise.
 * Wire format (one line): height|prev:idx:pub:sig,...|amount:addr,...
 */
public record Tx(long height, List<In> ins, List<Out> outs) {
    public record In(String prev, int idx, String pub, String sig) {}
    public record Out(long amount, String addr) {}

    String encode(boolean withSigs) {
        return height + "|" + ins.stream().map(i -> i.prev + ":" + i.idx + ":" + i.pub + ":" + (withSigs ? i.sig : ""))
            .collect(joining(",")) + "|" + outs.stream().map(o -> o.amount + ":" + o.addr).collect(joining(","));
    }

    /** txid = SHA256 of inputs (without signatures) + outputs. Every input signs this id. */
    String id() { return Sha256.sha(encode(false)); }

    static Tx decode(String line) {
        String[] p = line.split("\\|", -1);
        List<In> ins = p[1].isEmpty() ? List.of() : Arrays.stream(p[1].split(",")).map(s -> s.split(":", -1))
            .map(a -> new In(a[0], Integer.parseInt(a[1]), a[2], a[3])).toList();
        List<Out> outs = p[2].isEmpty() ? List.of() : Arrays.stream(p[2].split(",")).map(s -> s.split(":"))
            .map(a -> new Out(Long.parseLong(a[0]), a[1])).toList();
        return new Tx(Long.parseLong(p[0]), ins, outs);
    }
}
