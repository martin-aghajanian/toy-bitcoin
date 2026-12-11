package toybtc;

import java.math.BigInteger;

/** ECDSA over secp256k1 (y^2 = x^3 + 7 mod P), written with BigInteger only. A point is {x, y}; null = infinity. */
public final class Ecdsa {
    static final BigInteger P = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16);
    static final BigInteger N = new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16);
    static final BigInteger[] G = {
        new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
        new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)};
    private static final BigInteger THREE = BigInteger.valueOf(3), SEVEN = BigInteger.valueOf(7);

    static BigInteger[] add(BigInteger[] a, BigInteger[] b) {
        if (a == null) return b;
        if (b == null) return a;
        if (a[0].equals(b[0])) return a[1].equals(b[1]) ? dbl(a) : null; // a + (-a) = infinity
        BigInteger l = b[1].subtract(a[1]).multiply(b[0].subtract(a[0]).modInverse(P)).mod(P);
        return line(l, a, b);
    }

    static BigInteger[] dbl(BigInteger[] a) {
        if (a == null || a[1].signum() == 0) return null;
        BigInteger l = a[0].pow(2).multiply(THREE).multiply(a[1].shiftLeft(1).modInverse(P)).mod(P);
        return line(l, a, a);
    }

    private static BigInteger[] line(BigInteger l, BigInteger[] a, BigInteger[] b) {
        BigInteger x = l.pow(2).subtract(a[0]).subtract(b[0]).mod(P);
        return new BigInteger[]{x, l.multiply(a[0].subtract(x)).subtract(a[1]).mod(P)};
    }

    /** Double-and-add scalar multiplication k * p. */
    static BigInteger[] mul(BigInteger k, BigInteger[] p) {
        BigInteger[] r = null;
        for (int i = k.bitLength() - 1; i >= 0; i--) {
            r = dbl(r);
            if (k.testBit(i)) r = add(r, p);
        }
        return r;
    }

    /**
     * Toy entropy: SHA-256 over timers and memory/identity values. NOT secure randomness; we avoid
     * the JDK's SecureRandom only because the assignment forbids crypto libraries. Fine for a toy, never for real money.
     */
    public static BigInteger newPrivateKey() {
        while (true) {
            String seed = System.nanoTime() + "|" + System.currentTimeMillis() + "|" + System.identityHashCode(new Object())
                + "|" + Runtime.getRuntime().freeMemory() + "|" + System.nanoTime();
            BigInteger d = new BigInteger(1, Sha256.hash(seed.getBytes())).mod(N);
            if (d.signum() != 0) return d;
        }
    }

    /** Compressed public key: 02/03 (parity of y) + 32-byte x, as 66 hex chars. */
    public static String publicKey(BigInteger priv) {
        BigInteger[] q = mul(priv, G);
        return (q[1].testBit(0) ? "03" : "02") + hex32(q[0]);
    }

    static BigInteger[] decompress(String pub) {
        BigInteger x = new BigInteger(pub.substring(2), 16);
        BigInteger y2 = x.pow(3).add(SEVEN).mod(P);
        BigInteger y = y2.modPow(P.add(BigInteger.ONE).shiftRight(2), P); // sqrt, valid since P % 4 == 3
        if (!y.pow(2).mod(P).equals(y2)) throw new IllegalArgumentException("not on curve");
        if (y.testBit(0) != pub.startsWith("03")) y = P.subtract(y);
        return new BigInteger[]{x, y};
    }

    /** Signature = hex(r) + hex(s), 128 hex chars. Nonce k = SHA256(priv || hash) mod N (deterministic). */
    public static String sign(BigInteger priv, byte[] hash) {
        BigInteger z = new BigInteger(1, hash);
        byte[] seed = Sha256.unhex(hex32(priv) + Sha256.hex(hash));
        while (true) {
            seed = Sha256.hash(seed);
            BigInteger k = new BigInteger(1, seed).mod(N);
            if (k.signum() == 0) continue;
            BigInteger r = mul(k, G)[0].mod(N);
            BigInteger s = k.modInverse(N).multiply(z.add(r.multiply(priv))).mod(N);
            if (r.signum() != 0 && s.signum() != 0) return hex32(r) + hex32(s);
        }
    }

    public static boolean verify(String pub, byte[] hash, String sig) {
        try {
            BigInteger r = new BigInteger(sig.substring(0, 64), 16), s = new BigInteger(sig.substring(64), 16);
            if (sig.length() != 128 || r.signum() <= 0 || s.signum() <= 0 || r.compareTo(N) >= 0 || s.compareTo(N) >= 0)
                return false;
            BigInteger w = s.modInverse(N), z = new BigInteger(1, hash);
            BigInteger[] x = add(mul(z.multiply(w).mod(N), G), mul(r.multiply(w).mod(N), decompress(pub)));
            return x != null && x[0].mod(N).equals(r);
        } catch (RuntimeException e) {
            return false; // malformed key or signature
        }
    }

    static String hex32(BigInteger v) { return String.format("%064x", v); }
}
