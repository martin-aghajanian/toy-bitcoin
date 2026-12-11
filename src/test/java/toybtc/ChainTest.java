package toybtc;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ChainTest {
    static final Wallet alice = new Wallet(), bob = new Wallet();
    static final String A = "aa".repeat(32) + ":0", B = "bb".repeat(32) + ":0";
    final Map<String, Tx.Out> utxo = new HashMap<>(Map.of(A, new Tx.Out(100, alice.address), B, new Tx.Out(50, alice.address)));

    /** Builds a tx spending the given "txid:idx" inputs, signed by w. */
    static Tx tx(Wallet w, List<String> inputs, Tx.Out... outs) {
        List<Tx.In> ins = inputs.stream().map(k -> k.split(":")).map(k -> new Tx.In(k[0], Integer.parseInt(k[1]), w.pub, "")).toList();
        byte[] id = Sha256.unhex(new Tx(0, ins, List.of(outs)).id());
        return new Tx(0, ins.stream().map(i -> new Tx.In(i.prev(), i.idx(), i.pub(), Ecdsa.sign(w.priv, id))).toList(), List.of(outs));
    }

    static Block mineOn(Chain c, Wallet w) {
        return Block.mine(c.tip().hash(), List.of(new Tx(c.blocks.size(), List.of(), List.of(new Tx.Out(Chain.REWARD, w.address)))));
    }

    @Test void validMultiInputTxAccepted() {
        Tx t = alice.createTx(utxo, List.of(new Tx.Out(120, bob.address)));
        assertEquals(2, t.ins().size());
        assertEquals(List.of(new Tx.Out(120, bob.address), new Tx.Out(30, alice.address)), t.outs()); // change
        assertNull(Chain.check(t, utxo));
    }

    @Test void doubleSpendRejected() {
        Tx t1 = tx(alice, List.of(A), new Tx.Out(100, bob.address)), t2 = tx(alice, List.of(A), new Tx.Out(100, alice.address));
        assertNull(Chain.check(t1, utxo));
        Chain.apply(t1, utxo);
        assertNotNull(Chain.check(t2, utxo));
        assertNotNull(Chain.check(tx(alice, List.of(B, B), new Tx.Out(100, bob.address)), utxo), "same input twice");
    }

    @Test void badSignatureRejected() {
        Tx t = tx(alice, List.of(A), new Tx.Out(100, bob.address));
        Tx.In i = t.ins().get(0);
        Tx forged = new Tx(0, List.of(new Tx.In(i.prev(), i.idx(), i.pub(), Ecdsa.sign(alice.priv, new byte[32]))), t.outs());
        assertTrue(Chain.check(forged, utxo).contains("signature"));
    }

    @Test void spendingSomeoneElsesOutputRejected() {
        assertTrue(Chain.check(tx(bob, List.of(A), new Tx.Out(100, bob.address)), utxo).contains("does not own"));
    }

    @Test void outputsGreaterThanInputsRejected() {
        assertNotNull(Chain.check(tx(alice, List.of(A), new Tx.Out(101, bob.address)), utxo));
    }

    @Test void minedBlockMeetsPowAndTamperedBlockRejected() {
        Chain c = new Chain();
        Block b = mineOn(c, alice);
        assertTrue(b.hash().startsWith("0".repeat(Block.DIFFICULTY)));
        Tx stolen = new Tx(1, List.of(), List.of(new Tx.Out(Chain.REWARD, bob.address)));
        assertNotNull(c.addBlock(new Block(b.prevHash(), b.timestamp(), b.nonce(), List.of(stolen))), "changed tx");
        assertNotNull(c.addBlock(new Block(b.prevHash(), b.timestamp(), b.nonce() + 1, b.txs())), "changed nonce");
        assertNull(c.addBlock(b));
        assertEquals(Chain.REWARD, c.balance(alice.address));
    }

    @Test void longerValidChainReplacesShorter() {
        Chain a = new Chain(), b = new Chain();
        assertNull(a.addBlock(mineOn(a, alice)));
        assertNull(b.addBlock(mineOn(b, bob)));
        assertNull(b.addBlock(mineOn(b, bob)));
        assertFalse(b.replace(a.blocks), "shorter chain must not win");
        assertTrue(a.replace(b.blocks));
        assertEquals(b.tip(), a.tip());
        assertEquals(0, a.balance(alice.address));
        assertEquals(2 * Chain.REWARD, a.balance(bob.address));
    }
}
