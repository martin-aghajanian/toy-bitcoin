package toybtc;

import org.junit.jupiter.api.Test;
import java.math.BigInteger;
import static org.junit.jupiter.api.Assertions.*;

class CryptoTest {
    @Test void sha256KnownVectors() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.sha(""));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.sha("abc"));
        assertEquals("248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.sha("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"));
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", Sha256.sha("a".repeat(1_000_000)));
    }

    @Test void publicKeyOfOneIsGenerator() {
        assertEquals("0279be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798", Ecdsa.publicKey(BigInteger.ONE));
    }

    @Test void signAndVerify() {
        BigInteger priv = Ecdsa.newPrivateKey(), other = Ecdsa.newPrivateKey();
        byte[] msg = Sha256.hash("send 1 BTC to Hal".getBytes());
        String sig = Ecdsa.sign(priv, msg);
        assertTrue(Ecdsa.verify(Ecdsa.publicKey(priv), msg, sig));
        assertFalse(Ecdsa.verify(Ecdsa.publicKey(priv), Sha256.hash("send 9 BTC to Hal".getBytes()), sig), "tampered message");
        assertFalse(Ecdsa.verify(Ecdsa.publicKey(other), msg, sig), "wrong key");
    }
}
