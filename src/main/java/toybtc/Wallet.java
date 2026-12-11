package toybtc;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One ECDSA keypair. Address = hex(SHA256(compressed public key)). */
public final class Wallet {
    final BigInteger priv = Ecdsa.newPrivateKey();
    final String pub = Ecdsa.publicKey(priv);
    final String address = addressOf(pub);

    static String addressOf(String pub) { return Sha256.hex(Sha256.hash(Sha256.unhex(pub))); }

    /** Picks our UTXOs until they cover the outputs (multiple inputs if needed), adds change, signs every input. */
    Tx createTx(Map<String, Tx.Out> utxo, List<Tx.Out> outs) {
        long need = outs.stream().mapToLong(Tx.Out::amount).sum(), have = 0;
        if (need <= 0) throw new IllegalArgumentException("nothing to send");
        List<Tx.In> ins = new ArrayList<>();
        for (var e : utxo.entrySet()) {
            if (have >= need) break;
            if (!e.getValue().addr().equals(address)) continue;
            String[] k = e.getKey().split(":");
            ins.add(new Tx.In(k[0], Integer.parseInt(k[1]), pub, ""));
            have += e.getValue().amount();
        }
        if (have < need) throw new IllegalArgumentException("insufficient funds: have " + have + " sats, need " + need);
        List<Tx.Out> all = new ArrayList<>(outs);
        if (have > need) all.add(new Tx.Out(have - need, address)); // change back to us
        byte[] txid = Sha256.unhex(new Tx(0, ins, all).id());
        return new Tx(0, ins.stream().map(i -> new Tx.In(i.prev(), i.idx(), pub, Ecdsa.sign(priv, txid))).toList(), all);
    }
}
